package io.github.dkruempe.kb.progress;

import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.ObjectMapper;
import io.github.dkruempe.kb.config.KbProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tracks the progress of a running ingest job so that the dashboard and the
 * optional batch-mode progress server can show phase, throughput and a rough
 * ETA without parsing logs.
 *
 * <p>The tracker is safe to read from an HTTP thread while the batch thread
 * updates it. Snapshots are also written to a small JSON file under
 * {@code KB_HOME} so a later {@code serve} process can show the last run.</p>
 */
@Component
public class IngestProgressTracker {

    public enum Status {
        IDLE,
        RUNNING,
        COMPLETED,
        FAILED
    }

    public enum Phase {
        DISCOVER,
        INGEST,
        INDEX,
        REBUILD
    }

    public record Snapshot(
            Status status,
            String phase,
            String unit,
            long processed,
            long total,
            double ratePerSecond,
            long elapsedSeconds,
            Long etaSeconds,
            String message,
            Instant startedAt,
            Instant updatedAt,
            Long jobId,
            String source,
            boolean fullRescan) {

        /**
         * Serialized for the React dashboard. Without the annotation Jackson
         * omits the derived value and the browser renders an indeterminate
         * progress bar that keeps moving after the run has finished.
         */
        @JsonProperty("percent")
        public int percent() {
            if (total <= 0) {
                return 0;
            }
            long bounded = Math.max(0, Math.min(processed, total));
            return (int) Math.round(bounded * 100.0 / total);
        }

        @JsonProperty("running")
        public boolean running() {
            return status == Status.RUNNING;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(IngestProgressTracker.class);

    private static final int RATE_WINDOW_SECONDS = 60;
    private static final int MIN_RATE_SAMPLES = 2;
    private static final Duration MIN_SAMPLE_GAP = Duration.ofMillis(250);
    private static final Duration PERSIST_INTERVAL = Duration.ofSeconds(1);

    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    private final Path file;
    private final Clock clock;

    private final Deque<Sample> samples = new ArrayDeque<>();

    private Status status = Status.IDLE;
    private String phase = "idle";
    private String unit = "items";
    private long processed;
    private long total;
    private String message = "";
    private Instant startedAt;
    private Instant updatedAt;
    private Long jobId;
    private String source;
    private boolean fullRescan;
    private Instant lastPersistAt = Instant.EPOCH;

    @Autowired
    public IngestProgressTracker(KbProperties properties) {
        this(progressFile(properties), Clock.systemUTC(), true);
    }

    IngestProgressTracker(Path file, Clock clock) {
        this(file, clock, false);
    }

    private IngestProgressTracker(Path file, Clock clock, boolean load) {
        this.file = file;
        this.clock = clock;
        if (load) {
            loadLast();
        }
    }

    private static Path progressFile(KbProperties properties) {
        String home = properties == null || properties.getHome() == null
                ? "./data" : properties.getHome();
        return Path.of(home).toAbsolutePath().normalize().resolve("ingest-progress.json");
    }

    public synchronized void begin(Long jobId, String source, boolean fullRescan,
            Phase phase, String unit, long total, String message) {
        this.status = Status.RUNNING;
        this.phase = phase.name();
        this.unit = unit == null || unit.isBlank() ? "items" : unit;
        this.processed = 0;
        this.total = Math.max(0, total);
        this.message = safe(message);
        this.startedAt = clock.instant();
        this.updatedAt = this.startedAt;
        this.jobId = jobId;
        this.source = source;
        this.fullRescan = fullRescan;
        this.samples.clear();
        addSample(this.startedAt);
        persist(true);
    }

    public synchronized void phase(Phase phase, String unit, long total, String message) {
        if (status != Status.RUNNING) {
            return;
        }
        this.phase = phase.name();
        this.unit = unit == null || unit.isBlank() ? "items" : unit;
        this.processed = 0;
        this.total = Math.max(0, total);
        this.message = safe(message);
        this.updatedAt = clock.instant();
        this.samples.clear();
        addSample(this.updatedAt);
        persist(true);
    }

    public synchronized void advance(long units) {
        if (status != Status.RUNNING || units == 0) {
            return;
        }
        processed = Math.max(0, processed + units);
        updatedAt = clock.instant();
        addSample(updatedAt);
        persist(false);
    }

    public synchronized void total(long total) {
        if (status != Status.RUNNING) {
            return;
        }
        this.total = Math.max(0, total);
        updatedAt = clock.instant();
        persist(true);
    }

    public synchronized void message(String message) {
        if (status != Status.RUNNING) {
            return;
        }
        this.message = safe(message);
        updatedAt = clock.instant();
        persist(false);
    }

    public synchronized void complete(String message) {
        finish(Status.COMPLETED, message);
    }

    public synchronized void fail(String message) {
        finish(Status.FAILED, message);
    }

    private synchronized void finish(Status target, String message) {
        status = target;
        this.message = safe(message);
        updatedAt = clock.instant();
        persist(true);
    }

    public synchronized boolean isRunning() {
        return status == Status.RUNNING;
    }

    public synchronized Snapshot snapshot() {
        Instant now = clock.instant();
        double rate = ratePerSecond();
        Long eta = null;
        if (status == Status.RUNNING && total > 0 && rate > 0.01) {
            long remaining = Math.max(0, total - processed);
            eta = Math.max(0, Math.round(remaining / rate));
        }
        Instant end = status == Status.RUNNING || updatedAt == null ? now : updatedAt;
        long elapsed = startedAt == null ? 0
                : Math.max(0, Duration.between(startedAt, end).toSeconds());
        return new Snapshot(status, phase, unit, processed, total, rate, elapsed, eta,
                message, startedAt, updatedAt, jobId, source, fullRescan);
    }

    private double ratePerSecond() {
        if (samples.size() < MIN_RATE_SAMPLES) {
            return 0;
        }
        Sample first = samples.peekFirst();
        Sample last = samples.peekLast();
        if (first == null || last == null) {
            return 0;
        }
        double seconds = Duration.between(first.at(), last.at()).toMillis() / 1000.0;
        if (seconds <= 0.01) {
            return 0;
        }
        return Math.max(0, (last.processed() - first.processed()) / seconds);
    }

    private void addSample(Instant at) {
        Sample last = samples.peekLast();
        if (last != null && Duration.between(last.at(), at).compareTo(MIN_SAMPLE_GAP) < 0) {
            samples.removeLast();
        }
        samples.addLast(new Sample(at, processed));
        Instant cutoff = at.minusSeconds(RATE_WINDOW_SECONDS);
        while (samples.size() > 2 && samples.peekFirst().at().isBefore(cutoff)) {
            samples.removeFirst();
        }
    }

    private void persist(boolean force) {
        Instant now = clock.instant();
        if (!force && Duration.between(lastPersistAt, now).compareTo(PERSIST_INTERVAL) < 0) {
            return;
        }
        lastPersistAt = now;
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            mapper.writeValue(tmp.toFile(), snapshot());
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            log.debug("Cannot persist ingest progress: {}", e.getMessage());
        }
    }

    private void loadLast() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            Snapshot loaded = mapper.readValue(file.toFile(), Snapshot.class);
            status = loaded.status() == Status.RUNNING ? Status.FAILED : loaded.status();
            phase = loaded.phase();
            unit = loaded.unit();
            processed = loaded.processed();
            total = loaded.total();
            message = loaded.status() == Status.RUNNING
                    ? "Previous ingest did not finish cleanly."
                    : loaded.message();
            startedAt = loaded.startedAt();
            updatedAt = loaded.updatedAt();
            jobId = loaded.jobId();
            source = loaded.source();
            fullRescan = loaded.fullRescan();
        } catch (RuntimeException e) {
            log.debug("Cannot read previous ingest progress: {}", e.getMessage());
            status = Status.IDLE;
        }
    }

    private static String safe(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replaceAll("\\p{Cntrl}", " ").strip();
        return cleaned.length() <= 300 ? cleaned : cleaned.substring(0, 300);
    }

    private record Sample(Instant at, long processed) {
    }

    /** Human-readable duration for renderers and the minimal batch server. */
    public static String formatDuration(Long seconds) {
        if (seconds == null) {
            return "-";
        }
        long value = Math.max(0, seconds);
        long hours = value / 3600;
        long minutes = (value % 3600) / 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%dh %02dm", hours, minutes);
        }
        if (minutes > 0) {
            return String.format(Locale.ROOT, "%d min", minutes);
        }
        return "< 1 min";
    }
}
