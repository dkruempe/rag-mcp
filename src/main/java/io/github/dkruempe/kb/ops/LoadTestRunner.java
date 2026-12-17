package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.search.SearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Read-only capacity probe ({@code --kb.mode=load-test}): runs the real
 * {@link SearchService} from several threads and reports throughput and
 * latency percentiles. It never writes to the index or the database
 * ({@code SearchService.search(request, null, false, false)} suppresses the
 * {@code query_log} write and live metrics), and the only output is
 * {@code $KB_HOME/eval/load-test.md}.
 *
 * <p>Measured first, optimised later: the per-call split between query
 * embedding and the remaining stages exists to locate a bottleneck, not to
 * change it. The explicit pre-embed timing step runs only for vector, hybrid
 * and deep modes; keyword never embeds and auto is left un-pre-embedded
 * because it may resolve to keyword.</p>
 */
@Service
public class LoadTestRunner {

    private static final Logger log = LoggerFactory.getLogger(LoadTestRunner.class);

    /** Mirrors the MCP tool defaults so the numbers describe agent traffic. */
    private static final int TOP_K = 8;
    private static final int SNIPPET_TOKENS = 300;
    private static final int WARMUP_QUERIES = 5;
    private static final int MAX_ERROR_SAMPLES = 5;

    /** Fixed English technical questions, deliberately product-diverse. */
    static final List<String> DEFAULT_QUERIES = List.of(
            "How does DB2 handle deadlocks between two transactions?",
            "What is the difference between pseudo-conversational and conversational CICS transactions?",
            "How do I define a VSAM KSDS cluster with IDCAMS?",
            "What does SQLCODE -911 mean and how do I resolve it?",
            "How do I configure a Spring Batch job to restart after a failure?",
            "How do I use EXEC CICS LINK to call another program?",
            "What is the purpose of the COBOL WORKING-STORAGE SECTION?",
            "How do I tune DB2 buffer pools for a z/OS subsystem?");

    /** Warmup questions outside the load list so they do not prefill its cache. */
    private static final List<String> WARMUP = List.of(
            "What is DB2?",
            "How does CICS process a transaction?",
            "Which divisions does a COBOL program have?",
            "How does Spring Batch chunk processing work?",
            "What VSAM file types exist?");

    private final SearchService searchService;
    private final EmbeddingService embeddings;
    private final io.github.dkruempe.kb.search.QueryExpander expander;
    private final KbProperties properties;

    public LoadTestRunner(SearchService searchService, EmbeddingService embeddings,
            io.github.dkruempe.kb.search.QueryExpander expander, KbProperties properties) {
        this.searchService = searchService;
        this.embeddings = embeddings;
        this.expander = expander;
        this.properties = properties;
    }

    public LoadTestReport runAndWrite() throws IOException {
        LoadTestReport report = run();
        Path directory = Path.of(properties.getHome(), "eval").toAbsolutePath().normalize();
        Files.createDirectories(directory);
        Path file = directory.resolve("load-test.md");
        Files.writeString(file, report.renderMarkdown());
        log.info("Load test report written to {}", file);
        return report;
    }

    public LoadTestReport run() throws IOException {
        KbProperties.Load load = properties.getLoad();
        int clients = Math.max(1, load.getClients());
        int searches = Math.max(1, load.getQueries());
        String mode = normalizeMode(load.getMode());
        String product = blankToNull(load.getProduct());
        String queryFile = blankToNull(load.getQueryFile());
        List<String> queries = loadQueries(queryFile);
        boolean embeddingAvailable = embeddings.available();

        long warmupStart = System.nanoTime();
        for (String query : WARMUP) {
            searchService.search(request(query, mode, product), null, false, false);
        }
        long warmupNanos = System.nanoTime() - warmupStart;
        log.info("Load test warmup: {} queries in {} ms", WARMUP.size(), warmupNanos / 1_000_000);

        ConcurrentLinkedQueue<LoadTestReport.Sample> samples = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
        AtomicInteger errorCount = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(clients, task -> {
            Thread thread = new Thread(task, "kb-load");
            thread.setDaemon(true);
            return thread;
        });
        CountDownLatch ready = new CountDownLatch(clients);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int client = 0; client < clients; client++) {
                int first = client;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int index = first; index < searches; index += clients) {
                        call(queries.get(index % queries.size()), mode, product,
                                embeddingAvailable, samples, errors, errorCount);
                    }
                    return null;
                }));
            }
            if (!ready.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Load test client threads did not start");
            }
            long startNanos = System.nanoTime();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
            long elapsedNanos = System.nanoTime() - startNanos;
            // Count only the queries actually issued, not the whole file.
            int distinctQueries = (int) java.util.stream.IntStream.range(0, searches)
                    .mapToObj(index -> queries.get(index % queries.size()))
                    .distinct().count();
            return new LoadTestReport(Instant.now(), clients, searches, distinctQueries, mode,
                    product, queryFile, WARMUP.size(), warmupNanos / 1_000_000, elapsedNanos,
                    errorCount.get(), List.copyOf(limit(errors)), embeddingAvailable,
                    List.copyOf(samples));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Load test interrupted", e);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException("Load test client failed: " + cause.getMessage(), cause);
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * One measured call. For vector/hybrid/deep the query vector is requested
     * first so its share is visible; {@code SearchService} then finds it in
     * the 256-entry query cache instead of running inference again. Keyword
     * never embeds and auto skips the explicit pre-embed step because it may
     * resolve to keyword. Every call suppresses the query log and live
     * metrics.
     */
    private void call(String query, String mode, String product, boolean embeddingAvailable,
            ConcurrentLinkedQueue<LoadTestReport.Sample> samples,
            ConcurrentLinkedQueue<String> errors, AtomicInteger errorCount) {
        long callStart = System.nanoTime();
        long embeddingNanos = 0L;
        try {
            if (embeddingAvailable && preEmbedFor(mode)) {
                // SearchService embeds the expanded query; embed the same string
                // or the cache misses and inference runs twice.
                embeddings.queryVector(expander.expand(query, product));
                embeddingNanos = System.nanoTime() - callStart;
            }
            searchService.search(request(query, mode, product), null, false, false);
            samples.add(new LoadTestReport.Sample(System.nanoTime() - callStart, embeddingNanos));
        } catch (RuntimeException e) {
            errorCount.incrementAndGet();
            if (errors.size() < MAX_ERROR_SAMPLES) {
                errors.add(query + ": " + e.getMessage());
            }
        }
    }

    /**
     * Only modes whose retrieval always uses a query vector get the explicit
     * pre-embed timing step. {@code auto} is conservative: it may resolve to
     * keyword, so its embedding is not measured separately.
     */
    private static boolean preEmbedFor(String mode) {
        return "vector".equals(mode) || "hybrid".equals(mode) || SearchService.isDeep(mode);
    }

    private static SearchRequest request(String query, String mode, String product) {
        return new SearchRequest(query, TOP_K, mode, product, null, null, SNIPPET_TOKENS,
                0, null, true);
    }

    private List<String> loadQueries(String queryFile) throws IOException {
        if (queryFile == null) {
            return DEFAULT_QUERIES;
        }
        Path path = Path.of(queryFile).toAbsolutePath().normalize();
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8).stream()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .toList();
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("No queries in " + path);
        }
        return lines;
    }

    private static String normalizeMode(String mode) {
        String normalized = mode == null || mode.isBlank()
                ? "hybrid"
                : mode.strip().toLowerCase(Locale.ROOT);
        if (!List.of("keyword", "vector", "hybrid", "deep", SearchService.MODE_AUTO)
                .contains(normalized)) {
            throw new IllegalArgumentException("Unknown load-test mode '" + mode
                    + "'; use keyword, vector, hybrid, deep or auto");
        }
        return normalized;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static List<String> limit(ConcurrentLinkedQueue<String> errors) {
        return errors.stream().limit(MAX_ERROR_SAMPLES).toList();
    }
}
