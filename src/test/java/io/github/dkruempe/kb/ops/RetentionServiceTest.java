package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import io.github.dkruempe.kb.admin.AdminJob;
import io.github.dkruempe.kb.admin.AdminJobRepository;
import io.github.dkruempe.kb.admin.AdminJobStatus;
import io.github.dkruempe.kb.admin.AdminJobType;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RetentionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");

    @TempDir
    Path home;

    private KbProperties properties;
    private QueryLogRepository queryLog;
    private DocumentRepository documents;
    private AdminJobRepository adminJobs;
    private RetentionService service;

    @BeforeEach
    void setUp() throws Exception {
        properties = new KbProperties();
        properties.setHome(home.toString());
        properties.getRetention().setQueryLogDays(90);
        properties.getRetention().setRawDays(180);
        properties.getRetention().setGraceDays(7);
        properties.getRetention().setMaxDeleteFraction(0.5);
        properties.getRetention().setRequireBackup(true);
        queryLog = mock(QueryLogRepository.class);
        documents = mock(DocumentRepository.class);
        adminJobs = mock(AdminJobRepository.class);
        service = new RetentionService(properties, queryLog, documents, adminJobs);
        service.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        writeBackup();
        when(queryLog.count()).thenReturn(100L);
        when(queryLog.countOlderThan(any())).thenReturn(10L);
        when(queryLog.deleteOlderThan(any())).thenReturn(10L);
        when(adminJobs.findRecent(any(Integer.class))).thenReturn(List.of());
    }

    @Test
    void dryRunComputesThePlanWithoutDeletingReferencedOrFreshFiles() throws Exception {
        Path old = rawFile("aa/old", Duration.ofDays(200));
        Path referenced = rawFile("bb/referenced", Duration.ofDays(200));
        Path fresh = rawFile("cc/fresh", Duration.ofDays(10));
        when(documents.referencedRawPaths()).thenReturn(Set.of("bb/referenced"));

        RetentionService.Plan plan = service.plan();

        assertThat(plan.queryLogRows()).isEqualTo(100);
        assertThat(plan.queryLogCandidates()).isEqualTo(10);
        assertThat(plan.queryLogNotDue()).isEqualTo(90);
        assertThat(plan.rawFiles()).isEqualTo(3);
        assertThat(plan.rawCandidates()).isEqualTo(1);
        assertThat(plan.rawNotDue()).isEqualTo(1);
        assertThat(plan.rawProtectedFiles()).isEqualTo(1);
        assertThat(plan.rawReferenced()).isEqualTo(1);
        assertThat(plan.rawReferencedMissing()).isZero();
        assertThat(plan.rawSkipped()).isZero();
        assertThat(plan.rawSample()).containsExactly("aa/old");
        assertThat(plan.blocked()).isFalse();
        assertThat(old).exists();
        assertThat(referenced).exists();
        assertThat(fresh).exists();
    }

    @Test
    void applyDeletesOnlyThePlanAndIsIdempotent() throws Exception {
        rawFile("aa/old", Duration.ofDays(200));
        when(documents.referencedRawPaths()).thenReturn(Set.of());
        // One of one raw file exceeds the fraction guard; force is the
        // documented override for a reviewed run.
        RetentionService.Result first = service.apply(true);
        assertThat(first.applied()).isTrue();
        assertThat(first.deletedQueryLogRows()).isEqualTo(10);
        assertThat(first.deletedRawFiles()).isEqualTo(1);
        assertThat(service.auditFile()).exists();
        assertThat(Files.readAllLines(service.auditFile())).hasSize(1);

        when(queryLog.countOlderThan(any())).thenReturn(0L);
        RetentionService.Result second = service.apply(true);
        assertThat(second.deletedRawFiles()).isZero();
        assertThat(Files.readAllLines(service.auditFile())).hasSize(2);
    }

    @Test
    void theFractionGuardBlocksAnUnreviewedBulkDelete() throws Exception {
        rawFile("aa/one", Duration.ofDays(200));
        rawFile("bb/two", Duration.ofDays(200));
        when(documents.referencedRawPaths()).thenReturn(Set.of());

        RetentionService.Plan plan = service.plan();

        assertThat(plan.blocked()).isTrue();
        assertThat(plan.reasons()).anyMatch(reason -> reason.startsWith("raw guard"));
        RetentionService.Result result = service.apply(false);
        assertThat(result.blocked()).isTrue();
        assertThat(result.deletedRawFiles()).isZero();
    }

    @Test
    void anActiveJobBlocksEvenAForcedRun() throws Exception {
        rawFile("aa/old", Duration.ofDays(200));
        when(documents.referencedRawPaths()).thenReturn(Set.of());
        when(adminJobs.findRecent(any(Integer.class)))
                .thenReturn(List.of(job(AdminJobStatus.RUNNING, NOW.minusSeconds(60))));

        RetentionService.Result result = service.apply(true);

        assertThat(result.blocked()).isTrue();
        assertThat(result.applied()).isFalse();
        assertThat(result.reasons())
                .contains("an admin/ingest job is running or queued");
    }

    @Test
    void aStaleRunningJobDoesNotBlockForever() throws Exception {
        rawFile("aa/old", Duration.ofDays(200));
        when(documents.referencedRawPaths()).thenReturn(Set.of());
        when(adminJobs.findRecent(any(Integer.class)))
                .thenReturn(List.of(job(AdminJobStatus.RUNNING, NOW.minus(Duration.ofHours(30)))));

        assertThat(service.plan().activeJob()).isFalse();
    }

    @Test
    void aDestructiveRunRequiresAUsableBackup() throws Exception {
        Files.deleteIfExists(home.resolve("backup/bundle/manifest.json"));
        when(documents.referencedRawPaths()).thenReturn(Set.of());

        RetentionService.Plan plan = service.plan();

        assertThat(plan.backup().available()).isFalse();
        assertThat(plan.blocked()).isTrue();
        assertThat(plan.reasons()).anyMatch(reason -> reason.startsWith("no usable backup"));
    }

    @Test
    void anUnreadableOrWrongFormatManifestIsNotAUsableBackup() throws Exception {
        Path bundle = home.resolve("backup/bundle");
        Files.writeString(bundle.resolve("manifest.json"), "{not json");
        when(documents.referencedRawPaths()).thenReturn(Set.of());

        RetentionService.Plan invalidJson = service.plan();
        assertThat(invalidJson.backup().available()).isFalse();
        assertThat(invalidJson.backup().unreadable()).isEqualTo(1);
        assertThat(invalidJson.blocked()).isTrue();

        Files.writeString(bundle.resolve("manifest.json"),
                "{\"format\":\"kb-backup/v1\",\"createdAt\":\"" + NOW + "\"}");
        RetentionService.Plan wrongFormat = service.plan();
        assertThat(wrongFormat.backup().available()).isFalse();
        assertThat(wrongFormat.backup().unreadable()).isEqualTo(1);
    }

    @Test
    void referencedPathsWithoutFilesAreReportedSeparately() throws Exception {
        when(documents.referencedRawPaths()).thenReturn(Set.of("aa/missing", "bb/missing2"));

        RetentionService.Plan plan = service.plan();

        assertThat(plan.rawFiles()).isZero();
        assertThat(plan.rawReferenced()).isEqualTo(2);
        assertThat(plan.rawReferencedMissing()).isEqualTo(2);
        assertThat(plan.rawProtectedFiles()).isZero();
    }

    @Test
    void theBackupAgeIsReadFromTheManifest() {
        RetentionService.Plan plan = service.plan();

        assertThat(plan.backup().available()).isTrue();
        assertThat(plan.backup().createdAt()).isEqualTo(NOW.minus(Duration.ofDays(1)));
        assertThat(plan.backup().ageDays()).isEqualTo(1);
        assertThat(plan.backup().stale()).isFalse();
    }

    private void writeBackup() throws Exception {
        Path bundle = home.resolve("backup/bundle");
        Files.createDirectories(bundle);
        Files.writeString(bundle.resolve("manifest.json"),
                "{\"format\":\"kb-full-backup/v1\",\"createdAt\":\""
                        + NOW.minus(Duration.ofDays(1)) + "\"}");
    }

    private Path rawFile(String relative, Duration age) throws Exception {
        Path file = home.resolve("raw").resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "content");
        Files.setLastModifiedTime(file, FileTime.from(NOW.minus(age)));
        return file;
    }

    private static AdminJob job(AdminJobStatus status, Instant startedAt) {
        return new AdminJob("job-1", AdminJobType.INGEST, status, "{}", "running", "test",
                startedAt, startedAt, null, null, 0, 0, "docs", 0.0, null, null);
    }
}
