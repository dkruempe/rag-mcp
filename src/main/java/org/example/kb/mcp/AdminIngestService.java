package org.example.kb.mcp;

import java.util.concurrent.atomic.AtomicLong;

import org.example.kb.config.KbProperties;
import org.example.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;

/**
 * Guarded admin entry point for {@code kb_ingest}. The bean only exists when
 * {@code kb.admin.enabled=true} in a servlet (serve) context; this class checks the
 * property again before every launch. Launches use an asynchronous launcher, so
 * {@link JobLauncher#run} returns as soon as the execution row exists and the job
 * continues on a virtual thread.
 *
 * <p>Only one ingest run may be active at a time: every call creates a fresh
 * {@code run.id}, so Spring Batch would otherwise accept parallel executions. The
 * check against {@link JobExplorer} plus the {@code synchronized} entry point keep
 * callers from stacking runs.</p>
 */
public class AdminIngestService {

    /** Transport-context key populated by the HTTP transport. */
    public static final String TRANSPORT_REMOTE_ADDRESS = "remoteAddress";

    static final String AUDIT_LOGGER = "kb.admin.audit";

    private static final Logger audit = LoggerFactory.getLogger(AUDIT_LOGGER);
    private static final Logger log = LoggerFactory.getLogger(AdminIngestService.class);
    private static final int MAX_AUDIT_VALUE = 128;
    private static final int MAX_SOURCE_LENGTH = 200;

    private final JobLauncher jobLauncher;
    private final Job ingestJob;
    private final JobExplorer jobExplorer;
    private final SourceRepository sources;
    private final KbProperties properties;
    private final AtomicLong runIds = new AtomicLong();

    public AdminIngestService(JobLauncher jobLauncher, Job ingestJob, JobExplorer jobExplorer,
            SourceRepository sources, KbProperties properties) {
        this.jobLauncher = jobLauncher;
        this.ingestJob = ingestJob;
        this.jobExplorer = jobExplorer;
        this.sources = sources;
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties.getAdmin().isEnabled();
    }

    /**
     * Starts the ingest job asynchronously and returns its execution id.
     *
     * @param source source name, blank/null for all enabled sources
     * @param fullRescan force refetching even when hashes match
     * @param remoteAddress client address for the audit log, may be null
     */
    public synchronized IngestLaunch launch(String source, boolean fullRescan, String remoteAddress) {
        if (!isEnabled()) {
            throw new AdminIngestException("admin disabled: kb_ingest is not available");
        }
        String normalizedSource = source;
        try {
            normalizedSource = normalizeSource(source);
            if (!jobExplorer.findRunningJobExecutions(ingestJob.getName()).isEmpty()) {
                throw new AdminIngestException(
                        "An ingest job is already running; wait for it to finish.");
            }
            if (normalizedSource != null && sources.findByName(normalizedSource).isEmpty()) {
                throw new AdminIngestException("Unknown source: " + normalizedSource);
            }
            JobParameters parameters = new JobParametersBuilder()
                    .addLong("run.id", nextRunId())
                    .addString("source", normalizedSource == null ? "" : normalizedSource)
                    .addString("fullRescan", Boolean.toString(fullRescan))
                    .toJobParameters();
            JobExecution execution = jobLauncher.run(ingestJob, parameters);
            if (execution == null || execution.getId() == null) {
                throw new AdminIngestException("Ingest job could not be started; see server logs.");
            }
            long executionId = execution.getId();
            audit.info("action=kb_ingest result=STARTED source=\"{}\" full_rescan={} "
                    + "execution_id={} remote=\"{}\"", auditValue(normalizedSource), fullRescan,
                    executionId, auditValue(remoteAddress));
            return new IngestLaunch(executionId, "STARTED", normalizedSource);
        } catch (AdminIngestException e) {
            audit.warn("action=kb_ingest result=FAILED source=\"{}\" full_rescan={} error={} remote=\"{}\"",
                    auditValue(normalizedSource), fullRescan, e.getClass().getSimpleName(),
                    auditValue(remoteAddress));
            throw e;
        } catch (Exception e) {
            audit.warn("action=kb_ingest result=FAILED source=\"{}\" full_rescan={} error={} remote=\"{}\"",
                    auditValue(normalizedSource), fullRescan, e.getClass().getSimpleName(),
                    auditValue(remoteAddress));
            // Deliberately no exception message: it can contain paths or credentials.
            log.debug("kb_ingest launch failed (type={})", e.getClass().getName());
            throw new AdminIngestException("Ingest job could not be started; see server logs.", e);
        }
    }

    private static String normalizeSource(String source) {
        if (source == null) {
            return null;
        }
        String trimmed = source.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_SOURCE_LENGTH) {
            throw new AdminIngestException("source must be at most " + MAX_SOURCE_LENGTH + " characters");
        }
        if (trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new AdminIngestException("source must not contain control characters");
        }
        return trimmed;
    }

    /** Monotonic, unique batch run id; also safe for two launches in the same millisecond. */
    private long nextRunId() {
        return runIds.updateAndGet(previous -> Math.max(previous + 1, System.currentTimeMillis()));
    }

    private static String auditValue(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        String cleaned = value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "_");
        if (cleaned.length() > MAX_AUDIT_VALUE) {
            cleaned = cleaned.substring(0, MAX_AUDIT_VALUE);
        }
        return cleaned.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public record IngestLaunch(long executionId, String status, String source) {
    }
}
