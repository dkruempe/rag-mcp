package io.github.dkruempe.kb.progress;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class IngestProgressTrackerTest {

    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();

    @Test
    void serializesDerivedProgressFieldsForTheDashboard(@TempDir Path home) {
        IngestProgressTracker tracker = new IngestProgressTracker(
                home.resolve("ingest-progress.json"), Clock.systemUTC());
        tracker.begin(7L, "source", false, IngestProgressTracker.Phase.INGEST,
                "documents", 4, "Parsing");
        tracker.advance(1);

        String json = mapper.writeValueAsString(tracker.snapshot());

        assertThat(json)
                .contains("\"percent\":25")
                .contains("\"running\":true");
    }

    @Test
    void reportsRateAndEtaForTheCurrentPhase(@TempDir Path home) {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-25T10:00:00Z"));
        IngestProgressTracker tracker = new IngestProgressTracker(
                home.resolve("ingest-progress.json"), clock);

        tracker.begin(42L, "ibm-db2", true, IngestProgressTracker.Phase.INGEST,
                "documents", 100, "Parsing");
        clock.advance(Duration.ofSeconds(10));
        tracker.advance(10);

        IngestProgressTracker.Snapshot snapshot = tracker.snapshot();
        assertThat(snapshot.status()).isEqualTo(IngestProgressTracker.Status.RUNNING);
        assertThat(snapshot.percent()).isEqualTo(10);
        assertThat(snapshot.ratePerSecond()).isEqualTo(1.0);
        assertThat(snapshot.etaSeconds()).isEqualTo(90);
        assertThat(snapshot.elapsedSeconds()).isEqualTo(10);
        assertThat(snapshot.source()).isEqualTo("ibm-db2");
        assertThat(snapshot.fullRescan()).isTrue();
    }

    @Test
    void stopsTheClockWhenTheRunFinishes(@TempDir Path home) {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-25T10:00:00Z"));
        IngestProgressTracker tracker = new IngestProgressTracker(
                home.resolve("ingest-progress.json"), clock);

        tracker.begin(7L, "ibm-db2", false, IngestProgressTracker.Phase.INGEST,
                "documents", 10, "Parsing");
        clock.advance(Duration.ofSeconds(10));
        tracker.complete("done");
        clock.advance(Duration.ofHours(5));

        assertThat(tracker.snapshot().status()).isEqualTo(IngestProgressTracker.Status.COMPLETED);
        assertThat(tracker.snapshot().elapsedSeconds()).isEqualTo(10);
    }

    @Test
    void resetsCountersWhenThePhaseChanges(@TempDir Path home) {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-25T10:00:00Z"));
        IngestProgressTracker tracker = new IngestProgressTracker(
                home.resolve("ingest-progress.json"), clock);

        tracker.begin(null, null, false, IngestProgressTracker.Phase.INGEST,
                "documents", 10, "Parsing");
        tracker.advance(10);
        tracker.phase(IngestProgressTracker.Phase.INDEX, "chunks", 2_000, "Indexing");
        clock.advance(Duration.ofSeconds(5));
        tracker.advance(500);

        IngestProgressTracker.Snapshot snapshot = tracker.snapshot();
        assertThat(snapshot.phase()).isEqualTo("INDEX");
        assertThat(snapshot.unit()).isEqualTo("chunks");
        assertThat(snapshot.processed()).isEqualTo(500);
        assertThat(snapshot.total()).isEqualTo(2_000);
        assertThat(snapshot.percent()).isEqualTo(25);
        assertThat(snapshot.ratePerSecond()).isEqualTo(100.0);
    }

    @Test
    void persistsTheLastSnapshotAndMarksAnUnfinishedRunAsFailed(@TempDir Path home) throws Exception {
        Path file = home.resolve("ingest-progress.json");
        MutableClock clock = new MutableClock(Instant.parse("2026-10-25T10:00:00Z"));
        IngestProgressTracker tracker = new IngestProgressTracker(file, clock);

        tracker.begin(7L, "ibm-cics", false, IngestProgressTracker.Phase.INDEX,
                "chunks", 1_000, "Indexing");
        tracker.advance(400);
        tracker.complete("Ingest completed");

        assertThat(Files.isRegularFile(file)).isTrue();

        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        IngestProgressTracker reloaded = new IngestProgressTracker(properties);
        IngestProgressTracker.Snapshot snapshot = reloaded.snapshot();
        assertThat(snapshot.status()).isEqualTo(IngestProgressTracker.Status.COMPLETED);
        assertThat(snapshot.processed()).isEqualTo(400);
        assertThat(snapshot.total()).isEqualTo(1_000);
    }

    @Test
    void formatsDurationsForTheDashboard() {
        assertThat(IngestProgressTracker.formatDuration(null)).isEqualTo("-");
        assertThat(IngestProgressTracker.formatDuration(30L)).isEqualTo("< 1 min");
        assertThat(IngestProgressTracker.formatDuration(120L)).isEqualTo("2 min");
        assertThat(IngestProgressTracker.formatDuration(3_720L)).isEqualTo("1h 02m");
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
