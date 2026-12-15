package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import io.github.dkruempe.kb.admin.AdminJob;
import io.github.dkruempe.kb.admin.AdminJobRepository;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Safe retention for {@code query_log} rows and unreferenced raw blobs.
 *
 * <p>Safety model, in order of precedence:</p>
 * <ol>
 *   <li><b>Dry run by default.</b> {@code kb.retention.apply=false} computes the
 *       plan and deletes nothing.</li>
 *   <li><b>References win.</b> A raw blob referenced by any document (any
 *       status) is never a candidate, because a FAILED/PENDING document may be
 *       retried.</li>
 *   <li><b>Grace period.</b> Both cutoffs add {@code grace-days}, so a clock
 *       skew or a just-expired policy cannot delete fresh data.</li>
 *   <li><b>Data-loss guard.</b> A run that would remove more than
 *       {@code max-delete-fraction} of a table or of the raw file set is
 *       blocked; only an explicit force run may override it.</li>
 *   <li><b>Backup guard.</b> A destructive run requires a usable manifest
 *       backup; the backup directory itself is never touched.</li>
 *   <li><b>Active-job guard.</b> A running or queued admin job blocks every
 *       delete and cannot be forced.</li>
 *   <li><b>Audit and idempotence.</b> Every apply appends a JSON line to
 *       {@code $KB_HOME/logs/retention-audit.jsonl}; a second run reports zero
 *       deletions because the predicates are exact cutoffs.</li>
 * </ol>
 */
@Service
public class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);
    private static final Duration STALE_JOB_AFTER = Duration.ofHours(6);
    private static final int SAMPLE_LIMIT = 20;
    private static final int MAX_WALK_FILES = 2_000_000;

    private final KbProperties properties;
    private final QueryLogRepository queryLog;
    private final DocumentRepository documents;
    private final AdminJobRepository adminJobs;
    private volatile Clock clock = Clock.systemUTC();

    public RetentionService(KbProperties properties, QueryLogRepository queryLog,
            DocumentRepository documents, AdminJobRepository adminJobs) {
        this.properties = properties;
        this.queryLog = queryLog;
        this.documents = documents;
        this.adminJobs = adminJobs;
    }

    /** Test hook: deterministic cutoffs without waiting. */
    void useClock(Clock clock) {
        this.clock = clock;
    }

    /**
     * Complete dry-run breakdown: every checked record/file is classified as
     * deletable, protected, not due or skipped, so a zero-candidate run is
     * explainable without reading code or logs.
     *
     * @param queryLogNotDue       rows younger than the cutoff (retained)
     * @param rawProtectedFiles    regular raw files protected by a document reference
     * @param rawNotDue            unreferenced raw files younger than the cutoff
     * @param rawReferencedMissing referenced raw paths that have no file in the
     *                             inspected raw tree (for example a copy without raw/)
     * @param rawSkipped           non-regular entries (symlinks, special files) skipped
     * @param rawWalkTruncated     true when the raw walk stopped at the safety limit
     * @param blocked              true when a destructive run would be refused
     * @param reasons              why it would be refused; empty when clear
     * @param rawSample            up to 20 candidate relative paths, for review
     */
    public record Plan(Instant now, Instant queryLogCutoff, Instant rawCutoff,
            long queryLogRows, long queryLogCandidates, long rawFiles, long rawReferenced,
            long rawCandidates, long rawCandidateBytes, List<String> rawSample,
            BackupStatus.Status backup, boolean activeJob, boolean blocked, List<String> reasons,
            long queryLogNotDue, long rawProtectedFiles, long rawNotDue,
            long rawReferencedMissing, long rawSkipped, boolean rawWalkTruncated) {

        public Plan {
            rawSample = rawSample == null ? List.of() : List.copyOf(rawSample);
            reasons = reasons == null ? List.of() : List.copyOf(reasons);
        }
    }

    private record RawScan(List<Path> files, List<Path> candidates, long candidateBytes,
            long protectedFiles, long notDue, long skipped, boolean truncated) {
    }

    public record Result(boolean applied, boolean blocked, long deletedQueryLogRows,
            long deletedRawFiles, long freedBytes, List<String> reasons, String auditFile) {

        public Result {
            reasons = reasons == null ? List.of() : List.copyOf(reasons);
        }
    }

    /** Computes the plan without changing anything. */
    public Plan plan() {
        KbProperties.Retention policy = properties.getRetention();
        Instant now = clock.instant();
        Instant queryCutoff = now.minus(Duration.ofDays(
                (long) policy.getQueryLogDays() + policy.getGraceDays()));
        Instant rawCutoff = now.minus(Duration.ofDays(
                (long) policy.getRawDays() + policy.getGraceDays()));
        long queryRows = queryLog.count();
        long queryCandidates = queryLog.countOlderThan(queryCutoff);
        long queryNotDue = Math.max(0L, queryRows - queryCandidates);
        Path rawRoot = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("raw");
        Set<String> referenced = documents.referencedRawPaths();
        RawScan scan = scanRaw(rawRoot, referenced, rawCutoff);
        BackupStatus.Status backup = BackupStatus.inspect(properties.getHome(),
                properties.getBackupRoot(), clock);
        boolean activeJob = hasActiveJob(now);
        List<String> reasons = new ArrayList<>();
        if (activeJob) {
            reasons.add("an admin/ingest job is running or queued");
        }
        if (policy.isRequireBackup() && !backup.available()) {
            reasons.add("no usable backup bundle: " + backup.problem());
        }
        addFractionReason(reasons, "query_log", queryCandidates, queryRows, policy);
        addFractionReason(reasons, "raw", scan.candidates().size(), scan.files().size(), policy);
        List<String> sample = new ArrayList<>();
        for (Path candidate : scan.candidates().stream().limit(SAMPLE_LIMIT).toList()) {
            sample.add(relative(rawRoot, candidate));
        }
        long referencedMissing = Math.max(0L, referenced.size() - scan.protectedFiles());
        return new Plan(now, queryCutoff, rawCutoff, queryRows, queryCandidates,
                scan.files().size(), referenced.size(), scan.candidates().size(),
                scan.candidateBytes(), List.copyOf(sample), backup, activeJob,
                !reasons.isEmpty(), List.copyOf(reasons), queryNotDue, scan.protectedFiles(),
                scan.notDue(), referencedMissing, scan.skipped(), scan.truncated());
    }

    /**
     * Applies the plan. {@code force} overrides the fraction and backup guards
     * only; an active job always blocks.
     */
    public synchronized Result apply(boolean force) {
        Plan plan = plan();
        if (plan.activeJob()) {
            return new Result(false, true, 0, 0, 0, plan.reasons(), auditFile().toString());
        }
        if (plan.blocked() && !force) {
            return new Result(false, true, 0, 0, 0, plan.reasons(), auditFile().toString());
        }
        long deletedRows = queryLog.deleteOlderThan(plan.queryLogCutoff());
        long deletedFiles = 0;
        long freedBytes = 0;
        Path rawRoot = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("raw");
        Set<String> referenced = documents.referencedRawPaths();
        RawScan scan = scanRaw(rawRoot, referenced, plan.rawCutoff());
        for (Path file : scan.candidates()) {
            String relative = relative(rawRoot, file);
            if (referenced.contains(relative) || !modified(file).isBefore(plan.rawCutoff())) {
                continue;
            }
            long size = size(file);
            try {
                if (Files.deleteIfExists(file)) {
                    deletedFiles++;
                    freedBytes += size;
                }
            } catch (IOException e) {
                log.warn("Retention could not delete {}: {}", relative, e.getMessage());
            }
        }
        String audit = auditFile().toString();
        writeAudit(plan, force, deletedRows, deletedFiles, freedBytes);
        log.info("Retention applied: {} query_log rows, {} raw files, {} bytes freed (force={})",
                deletedRows, deletedFiles, freedBytes, force);
        return new Result(true, false, deletedRows, deletedFiles, freedBytes,
                plan.reasons(), audit);
    }

    Path auditFile() {
        return Path.of(properties.getHome()).toAbsolutePath().normalize()
                .resolve("logs/retention-audit.jsonl");
    }

    private void addFractionReason(List<String> reasons, String name, long candidates,
            long total, KbProperties.Retention policy) {
        if (candidates <= 0 || total <= 0) {
            return;
        }
        double fraction = (double) candidates / total;
        if (fraction > policy.getMaxDeleteFraction()) {
            reasons.add(String.format(java.util.Locale.ROOT,
                    "%s guard: %d of %d (%.0f%%) exceed max-delete-fraction %.2f",
                    name, candidates, total, fraction * 100, policy.getMaxDeleteFraction()));
        }
    }

    private boolean hasActiveJob(Instant now) {
        for (AdminJob job : adminJobs.findRecent(50)) {
            if (!job.status().running()) {
                continue;
            }
            Instant started = job.startedAt() != null ? job.startedAt() : job.createdAt();
            if (started == null || started.isAfter(now.minus(STALE_JOB_AFTER))) {
                return true;
            }
            log.warn("Ignoring stale {} job {} started at {}", job.status(), job.id(), started);
        }
        return false;
    }

    private static RawScan scanRaw(Path rawRoot, Set<String> referenced, Instant cutoff) {
        if (!Files.isDirectory(rawRoot)) {
            return new RawScan(List.of(), List.of(), 0L, 0L, 0L, 0L, false);
        }
        List<Path> files = new ArrayList<>();
        long skipped = 0L;
        boolean truncated = false;
        try (Stream<Path> walk = Files.walk(rawRoot, 4)) {
            Iterator<Path> iterator = walk.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (files.size() + skipped >= MAX_WALK_FILES) {
                    truncated = true;
                    break;
                }
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    files.add(path);
                } else {
                    skipped++;
                }
            }
        } catch (IOException | UncheckedIOException e) {
            log.warn("Retention cannot list {}: {}", rawRoot, e.getMessage());
        }
        files.sort(Comparator.comparing(path -> relative(rawRoot, path)));
        List<Path> candidates = new ArrayList<>();
        long candidateBytes = 0;
        long protectedFiles = 0;
        long notDue = 0;
        for (Path file : files) {
            String relative = relative(rawRoot, file);
            if (referenced.contains(relative)) {
                protectedFiles++;
            } else if (modified(file).isBefore(cutoff)) {
                candidates.add(file);
                candidateBytes += size(file);
            } else {
                notDue++;
            }
        }
        return new RawScan(files, candidates, candidateBytes, protectedFiles, notDue, skipped,
                truncated);
    }

    private static String relative(Path rawRoot, Path file) {
        return rawRoot.relativize(file).toString().replace('\\', '/');
    }

    private static Instant modified(Path file) {
        try {
            FileTime time = Files.getLastModifiedTime(file);
            return time.toInstant();
        } catch (IOException e) {
            return Instant.EPOCH;
        }
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0L;
        }
    }

    private void writeAudit(Plan plan, boolean force, long rows, long files, long bytes) {
        StringBuilder line = new StringBuilder(256);
        line.append('{')
                .append("\"at\":\"").append(clock.instant()).append("\",")
                .append("\"home\":\"").append(escape(properties.getHome())).append("\",")
                .append("\"force\":").append(force).append(',')
                .append("\"query_log_cutoff\":\"").append(plan.queryLogCutoff()).append("\",")
                .append("\"raw_cutoff\":\"").append(plan.rawCutoff()).append("\",")
                .append("\"deleted_query_log_rows\":").append(rows).append(',')
                .append("\"deleted_raw_files\":").append(files).append(',')
                .append("\"freed_bytes\":").append(bytes)
                .append("}\n");
        Path audit = auditFile();
        try {
            Files.createDirectories(audit.getParent());
            Files.writeString(audit, line.toString(),
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("Retention audit write failed: {}", e.getMessage());
        }
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
