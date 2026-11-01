package org.example.kb.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.eval.PassageSplitter.Passage;
import org.example.kb.rerank.CrossEncoderModel;
import org.example.kb.search.SearchService;
import org.example.kb.store.ChunkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Offline passage-level rerank harness. For a fixed query list it takes the
 * un-reranked hybrid top-{@code kb.passage.candidates} (default 5), splits every
 * chunk with {@link PassageSplitter}, optionally keeps the lexically best
 * {@code kb.passage.max-passages-per-chunk} passages per chunk, scores only
 * those with the production cross-encoder, keeps the best passage per chunk and
 * ranks the chunks by that score.
 *
 * <p>This is measurement only: it does not touch {@code SearchService},
 * {@code SearchHit}, the MCP schema or any ranking. The CSV keeps the
 * un-reranked top-1 as baseline columns so support@1 can be annotated against
 * today's behaviour; the markdown reports latency per stage and how often the
 * top-1 chunk changes. It refuses to run without a model instead of inventing
 * numbers.
 */
@Service
public class PassageRerankEvaluator {

    private static final Logger log = LoggerFactory.getLogger(PassageRerankEvaluator.class);

    /** Passages written per query. */
    public static final int OUTPUT_PASSAGES = 5;
    private static final int SNIPPET_TOKENS = 300;

    /** Query words that carry no lexical prefilter signal. */
    private static final Set<String> LEXICAL_STOPWORDS = Set.of(
            "a", "an", "the", "of", "to", "and", "or", "in", "for", "with", "by",
            "on", "at", "from", "as", "is", "are", "be", "was", "were", "do",
            "does", "did", "how", "what", "when", "where", "which", "who", "why",
            "can", "could", "should", "would", "i", "we", "you", "it", "this",
            "that", "these", "those", "there", "their", "its", "use", "used",
            "using", "into", "via", "if", "then", "than", "so", "not", "no");

    private final ChunkRepository chunks;
    private final SearchService searchService;
    private final CrossEncoderModel model;
    private final KbProperties properties;

    public PassageRerankEvaluator(ChunkRepository chunks, SearchService searchService,
            CrossEncoderModel model, KbProperties properties) {
        this.chunks = chunks;
        this.searchService = searchService;
        this.model = model;
        this.properties = properties;
    }

    /** False when the model files are missing or reranking is disabled. */
    public boolean modelAvailable() {
        return model.available();
    }

    /**
     * Runs the harness and writes {@code passage-rerank.csv}/{@code .md} to
     * {@code kb.eval.output-dir} (default {@code $KB_HOME/eval}).
     *
     * @throws IllegalStateException when the cross-encoder is unavailable
     */
    public Report runAndWrite(Path queryFile) throws IOException {
        Report report = run(queryFile);
        Path outputDir = outputDir();
        Files.createDirectories(outputDir);
        Files.writeString(outputDir.resolve("passage-rerank.csv"), renderCsv(report.rows()));
        Files.writeString(outputDir.resolve("passage-rerank.md"), renderMarkdown(report));
        log.info("Passage rerank report written to {}", outputDir.resolve("passage-rerank.md"));
        return report;
    }

    /**
     * Scores the retained passages of every candidate chunk of every query. A
     * model batch covers all passages of one query: the ONNX model batches
     * internally and overlaps those batches, and one call per query keeps the
     * per-query latency honest.
     */
    public Report run(Path queryFile) throws IOException {
        if (!model.available()) {
            throw new IllegalStateException("Cross-encoder model '" + model.modelId()
                    + "' is unavailable (kb.rerank.enabled / kb.rerank.model-path); "
                    + "passage-eval needs it and will not report guessed numbers");
        }
        KbProperties.Passage settings = properties.getPassage();
        int candidates = settings.getCandidates();
        int maxPerChunk = settings.getMaxPassagesPerChunk();
        boolean prefilter = settings.isLexicalPrefilter();

        String source = queryFile.toAbsolutePath().normalize().toString();
        List<PiSampler.QueryRow> queries = PiSampler.parseQueries(
                Files.readString(queryFile), source);
        // Warm up with worst-case shapes: full batches of long passages compile the
        // batch kernels before the first measured query. Never part of p50/p95.
        model.score("warmup", warmupPassages(properties.getRerank()));

        List<ResultRow> rows = new ArrayList<>();
        List<Long> retrievalMs = new ArrayList<>(queries.size());
        List<Long> splitMs = new ArrayList<>(queries.size());
        List<Long> prefilterMs = new ArrayList<>(queries.size());
        List<Long> scoreMs = new ArrayList<>(queries.size());
        List<Long> totalMs = new ArrayList<>(queries.size());
        List<String> emptyQueries = new ArrayList<>();
        int queriesWithHits = 0;
        int chunksRanked = 0;
        int passagesScored = 0;
        int unscoredChunks = 0;
        int top1Changed = 0;
        int top1Comparable = 0;

        for (PiSampler.QueryRow query : queries) {
            long totalStart = System.nanoTime();
            String mode = query.mode() == null ? "hybrid" : query.mode();

            long searchStart = System.nanoTime();
            SearchResult result = searchService.explain(new SearchRequest(
                    query.query(), candidates, mode, null, null, null, SNIPPET_TOKENS)).result();
            retrievalMs.add(elapsedMs(searchStart));

            List<SearchHit> hits = result.hits();
            SearchHit baselineTop = hits.isEmpty() ? null : hits.get(0);
            if (hits.isEmpty()) {
                emptyQueries.add(String.valueOf(query.id()));
            } else {
                queriesWithHits++;
            }

            long splitStart = System.nanoTime();
            List<ChunkPassages> perChunk = new ArrayList<>(hits.size());
            for (SearchHit hit : hits) {
                String body = chunks.findById(hit.chunkId())
                        .map(ChunkRecord::text)
                        .orElse(hit.snippet());
                perChunk.add(new ChunkPassages(hit, PassageSplitter.split(body)));
            }
            splitMs.add(elapsedMs(splitStart));

            long prefilterStart = System.nanoTime();
            List<ChunkCandidates> prepared = new ArrayList<>(perChunk.size());
            for (ChunkPassages chunk : perChunk) {
                List<CandidatePassage> scored = new ArrayList<>(chunk.passages().size());
                for (Passage passage : chunk.passages()) {
                    scored.add(new CandidatePassage(passage,
                            lexicalScore(query.query(), chunk.hit().headingPath(),
                                    passage.text())));
                }
                if (prefilter && scored.size() > maxPerChunk) {
                    // Stable sort: equal lexical scores keep the splitter order.
                    scored.sort(Comparator.comparingDouble(
                            CandidatePassage::lexicalScore).reversed());
                    scored = new ArrayList<>(scored.subList(0, maxPerChunk));
                }
                prepared.add(new ChunkCandidates(chunk.hit(), scored));
            }
            prefilterMs.add(elapsedMs(prefilterStart));

            List<String> inputs = new ArrayList<>();
            for (ChunkCandidates chunk : prepared) {
                for (CandidatePassage passage : chunk.passages()) {
                    inputs.add(input(chunk.hit().headingPath(), passage.passage().text()));
                }
            }
            long scoreStart = System.nanoTime();
            double[] scores = inputs.isEmpty() ? new double[0] : model.score(query.query(), inputs);
            scoreMs.add(elapsedMs(scoreStart));
            if (scores.length != inputs.size()) {
                throw new IllegalStateException("Model returned " + scores.length
                        + " scores for " + inputs.size() + " passages (query " + query.id() + ")");
            }
            passagesScored += scores.length;

            List<ScoredChunk> ranked = new ArrayList<>(prepared.size());
            int passageIndex = 0;
            for (ChunkCandidates chunk : prepared) {
                CandidatePassage best = null;
                double bestScore = Double.NEGATIVE_INFINITY;
                for (CandidatePassage passage : chunk.passages()) {
                    double score = scores[passageIndex++];
                    if (best == null || score > bestScore) {
                        best = passage;
                        bestScore = score;
                    }
                }
                if (best == null) {
                    unscoredChunks++;
                } else {
                    ranked.add(new ScoredChunk(chunk.hit(), best.passage(),
                            best.lexicalScore(), bestScore));
                }
            }
            // Stable sort: equal scores keep the un-reranked retrieval order.
            ranked.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
            chunksRanked += ranked.size();
            if (!ranked.isEmpty()) {
                top1Comparable++;
                if (baselineTop == null || ranked.get(0).hit().chunkId() != baselineTop.chunkId()) {
                    top1Changed++;
                }
            }

            int rank = 0;
            for (ScoredChunk chunk : ranked) {
                rank++;
                if (rank > OUTPUT_PASSAGES) {
                    break;
                }
                rows.add(new ResultRow(query.id(), query.query(), rank,
                        chunk.hit().docId(), chunk.hit().chunkId(), chunk.hit().title(),
                        chunk.hit().headingPath(), chunk.passage().text(),
                        chunk.passage().charStart(), chunk.passage().charEnd(), chunk.score(),
                        chunk.lexicalScore(),
                        baselineTop == null ? null : baselineTop.title(),
                        baselineTop == null ? null : baselineTop.snippet()));
            }
            totalMs.add(elapsedMs(totalStart));
        }

        return new Report(Instant.now().toString(), source, model.modelId(),
                candidates, maxPerChunk, prefilter,
                queries.size(), queriesWithHits, passagesScored, chunksRanked, unscoredChunks,
                top1Changed, top1Comparable,
                top1Comparable == 0 ? 0.0 : (double) top1Changed / top1Comparable,
                RetrievalMetrics.percentile(retrievalMs, 50),
                RetrievalMetrics.percentile(retrievalMs, 95),
                RetrievalMetrics.percentile(splitMs, 50),
                RetrievalMetrics.percentile(splitMs, 95),
                RetrievalMetrics.percentile(prefilterMs, 50),
                RetrievalMetrics.percentile(prefilterMs, 95),
                RetrievalMetrics.percentile(scoreMs, 50),
                RetrievalMetrics.percentile(scoreMs, 95),
                RetrievalMetrics.percentile(totalMs, 50),
                RetrievalMetrics.percentile(totalMs, 95),
                List.copyOf(emptyQueries), List.copyOf(rows));
    }

    /** Long passages in full batches so the first measured query is not the cold one. */
    private static List<String> warmupPassages(KbProperties.Rerank rerank) {
        int count = Math.max(2, rerank.getBatchSize() * 2);
        String sentence = "the quick brown fox jumps over the lazy dog ";
        String body = sentence.repeat(Math.max(1, rerank.getMaxLength() / 9));
        List<String> passages = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            passages.add(body);
        }
        return passages;
    }

    /** Model input: heading path, then the passage body. */
    private static String input(String heading, String passage) {
        if (heading == null || heading.isBlank()) {
            return passage;
        }
        return heading.strip() + "\n" + passage;
    }

    /**
     * Lexical prefilter score: distinct query content terms covered by the
     * passage dominate, heading overlap breaks ties, and capped term frequency
     * keeps one repeated identifier from outranking a real answer sentence.
     */
    static double lexicalScore(String query, String heading, String passage) {
        Set<String> terms = contentTokens(query);
        if (terms.isEmpty()) {
            return 0.0;
        }
        Set<String> matched = new HashSet<>();
        int occurrences = 0;
        for (String token : tokens(passage)) {
            if (terms.contains(token)) {
                matched.add(token);
                occurrences++;
            }
        }
        Set<String> headingMatched = new HashSet<>();
        for (String token : tokens(heading)) {
            if (terms.contains(token)) {
                headingMatched.add(token);
            }
        }
        long cappedOccurrences = Math.min(occurrences, terms.size() * 3L);
        return matched.size() * 1000.0
                + headingMatched.size() * 100.0
                + cappedOccurrences;
    }

    /** Normalized, stopword-free content tokens of a text. */
    private static Set<String> contentTokens(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String token : tokens(text)) {
            if (token.length() >= 2 && !LEXICAL_STOPWORDS.contains(token)) {
                out.add(token);
            }
        }
        return out;
    }

    private static List<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String word : text.strip().split("\\s+")) {
            String normalized = normalize(word);
            if (!normalized.isEmpty()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static String normalize(String word) {
        StringBuilder normalized = new StringBuilder(word.length());
        for (int index = 0; index < word.length(); index++) {
            char character = word.charAt(index);
            if (Character.isLetterOrDigit(character)) {
                normalized.append(Character.toLowerCase(character));
            }
        }
        return normalized.toString();
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private Path outputDir() {
        String configured = properties.getEval().getOutputDir();
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        return Path.of(properties.getHome(), "eval").toAbsolutePath().normalize();
    }

    /** One output row: a ranked chunk with its best passage and the baseline top-1. */
    public record ResultRow(long id, String query, int rank, long docId, long chunkId,
            String title, String heading, String passage, int charStart, int charEnd,
            double passageScore, double lexicalScore,
            String baselineTop1Title, String baselineTop1Snippet) {
    }

    /** Aggregate used for logging, the markdown report and the unit test. */
    public record Report(String generatedAt, String queryFile, String modelId,
            int candidates, int maxPassagesPerChunk, boolean lexicalPrefilter,
            int queries, int queriesWithHits, int passagesScored, int chunksRanked,
            int unscoredChunks, int top1Changed, int top1Comparable, double top1ChangeRate,
            long retrievalP50Ms, long retrievalP95Ms,
            long splitP50Ms, long splitP95Ms,
            long prefilterP50Ms, long prefilterP95Ms,
            long scoreP50Ms, long scoreP95Ms,
            long totalP50Ms, long totalP95Ms,
            List<String> emptyQueries, List<ResultRow> rows) {
    }

    static String renderCsv(List<ResultRow> rows) {
        StringBuilder out = new StringBuilder(4096);
        out.append("id,query,rank,doc_id,chunk_id,title,heading,passage,char_start,char_end,")
                .append("passage_score,baseline_top1_title,baseline_top1_snippet,")
                .append("lexical_score\n");
        for (ResultRow row : rows) {
            out.append(row.id()).append(',')
                    .append(quote(row.query())).append(',')
                    .append(row.rank()).append(',')
                    .append(row.docId()).append(',')
                    .append(row.chunkId()).append(',')
                    .append(quote(row.title())).append(',')
                    .append(quote(row.heading())).append(',')
                    .append(quote(row.passage())).append(',')
                    .append(row.charStart()).append(',')
                    .append(row.charEnd()).append(',')
                    .append(String.format(Locale.ROOT, "%.4f", row.passageScore())).append(',')
                    .append(quote(row.baselineTop1Title())).append(',')
                    .append(quote(row.baselineTop1Snippet())).append(',')
                    .append(String.format(Locale.ROOT, "%.4f", row.lexicalScore())).append('\n');
        }
        return out.toString();
    }

    static String renderMarkdown(Report report) {
        StringBuilder out = new StringBuilder(2048);
        out.append("# Passage rerank\n\n");
        out.append("- Generated: ").append(report.generatedAt()).append('\n');
        out.append("- Queries: `").append(report.queryFile()).append("`\n");
        out.append("- Model: `").append(report.modelId()).append("`\n");
        out.append("- Candidates per query: ").append(report.candidates())
                .append(", output passages per query: ").append(OUTPUT_PASSAGES).append('\n');
        out.append("- Passages per chunk: ").append(report.maxPassagesPerChunk())
                .append(", lexical prefilter: ")
                .append(report.lexicalPrefilter() ? "on" : "off").append('\n');
        out.append("- Queries: ").append(report.queries()).append(" (with hits ")
                .append(report.queriesWithHits()).append(", empty ")
                .append(report.queries() - report.queriesWithHits()).append(")\n");
        out.append("- Chunks ranked: ").append(report.chunksRanked())
                .append(", passages scored: ").append(report.passagesScored())
                .append(", unscored chunks: ").append(report.unscoredChunks()).append('\n');
        out.append("- Top-1 changed vs un-reranked baseline: ")
                .append(report.top1Changed()).append('/').append(report.top1Comparable())
                .append(" (").append(format(report.top1ChangeRate())).append(")\n\n");
        out.append("| Stage | p50 | p95 |\n");
        out.append("|---|---|---|\n");
        out.append("| Retrieval | ").append(report.retrievalP50Ms()).append(" ms | ")
                .append(report.retrievalP95Ms()).append(" ms |\n");
        out.append("| Split | ").append(report.splitP50Ms()).append(" ms | ")
                .append(report.splitP95Ms()).append(" ms |\n");
        out.append("| Prefilter | ").append(report.prefilterP50Ms()).append(" ms | ")
                .append(report.prefilterP95Ms()).append(" ms |\n");
        out.append("| Score | ").append(report.scoreP50Ms()).append(" ms | ")
                .append(report.scoreP95Ms()).append(" ms |\n");
        out.append("| Total | ").append(report.totalP50Ms()).append(" ms | ")
                .append(report.totalP95Ms()).append(" ms |\n\n");
        out.append("Passages are scored as `heading_path + \"\\n\" + passage` with the raw "
                + "query. Baseline columns in the CSV are the un-reranked top-1 hit, so "
                + "support@1 can be annotated against today's behaviour.\n");
        if (!report.emptyQueries().isEmpty()) {
            out.append("\nQueries without hits: ")
                    .append(String.join(", ", report.emptyQueries())).append('\n');
        }
        return out.toString();
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String quote(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    /** A hit plus the passages the splitter produced for its chunk. */
    private record ChunkPassages(SearchHit hit, List<Passage> passages) {
    }

    /** A passage with its lexical prefilter score. */
    private record CandidatePassage(Passage passage, double lexicalScore) {
    }

    /** A chunk and the passages that survived the lexical prefilter. */
    private record ChunkCandidates(SearchHit hit, List<CandidatePassage> passages) {
    }

    /** A chunk with its best-scoring passage. */
    private record ScoredChunk(SearchHit hit, Passage passage, double lexicalScore,
            double score) {
    }
}
