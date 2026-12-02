package io.github.dkruempe.kb.ops;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.ingest.parse.TextNormalizer;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.springframework.stereotype.Service;

/**
 * Read-only lint for parser damage in stored chunks.
 *
 * <p>Column-fusion bugs do not fail ingestion: the text is valid UTF-8 and the
 * chunk still has a heading and a page. They surface only as odd sentences such
 * as {@code "An The en SQLCODE -911 ..."} (Db2 z/OS codes book, page 477). This
 * lint scans the chunk table for a few high-signal patterns and reports count
 * and examples, so {@code --kb.mode=doctor} can make new parser regressions
 * visible without touching the index or the database.</p>
 *
 * <p>Deliberately conservative and bounded: it reads at most
 * {@code maxChunks} rows through the existing repository paging, never writes,
 * and only keeps the first {@code maxExamples} hits. Patterns are hints, not
 * proof; a match needs a look at the cited chunk.</p>
 */
@Service
public class SuspiciousTextLint {

    /** Rows fetched per repository round trip. */
    static final int PAGE_SIZE = 1000;

    /** Context characters kept around a match in the example snippet. */
    private static final int SNIPPET_RADIUS = 60;

    /**
     * A function word, a short token and an orphaned {@code en}: the shape a
     * right-column paragraph takes when its first word was detached.
     */
    static final Pattern FUSED_FUNCTION_WORD = Pattern.compile(
            "\\b(?:An|The|A)\\s+[A-Za-z]{1,5}\\s+en\\b");

    /**
     * Adjacent duplicate lowercase function words: {@code "the the"},
     * {@code "of of"}. Case-sensitive on purpose: assembly listings contain
     * operand sequences such as {@code "A A"}, which are not prose damage.
     */
    static final Pattern DUPLICATED_FUNCTION_WORD = Pattern.compile(
            "\\b(the|a|an|of|to|in|on|at|is|are|was|were|and|or|for|with|by|as|be|it"
                    + "|this|that)\\s+\\1\\b");

    /**
     * A column label that ended up in the middle of a prose line. In IBM error
     * code tables the labels {@code Explanation}, {@code System action} and
     * {@code Programmer response} start their own row; a parser that reads two
     * page columns as one puts them between two half-sentences, as in
     * {@code "Correct the logic ... to ensure System action that it does not"}.
     * A label at the start of a line, or followed by a colon, is a normal
     * heading and stays silent. {@code Explanation} additionally needs a
     * capitalized continuation, because prose legitimately says
     * {@code "see the Explanation above"} or {@code "each Explanation column"}.
     */
    static final Pattern FUSED_COLUMN_LABEL = Pattern.compile(
            "(?<![\\p{L}\\n])(?<!System )(?<!Programmer )[a-z]{2,}[ \\t]+"
                    + "(?:System action|Programmer response)\\b(?!\\s*:)"
                    + "|(?<![\\p{L}\\n])[a-z]{2,}[ \\t]+Explanation[ \\t]+(?=\\p{Lu})");

    private final ChunkRepository chunks;

    public SuspiciousTextLint(ChunkRepository chunks) {
        this.chunks = chunks;
    }

    /**
     * Scans the active chunk table.
     *
     * @param maxExamples maximum examples to keep, clamped to 0..20
     * @param maxChunks   maximum chunks to read, clamped to 1..200000
     */
    public Report scan(int maxExamples, int maxChunks) {
        int exampleLimit = Math.max(0, Math.min(20, maxExamples));
        int limit = Math.max(1, Math.min(200_000, maxChunks));
        long started = System.nanoTime();
        long scanned = 0;
        long suspicious = 0;
        long fused = 0;
        long labels = 0;
        long duplicated = 0;
        List<Example> examples = new ArrayList<>();

        long after = 0;
        while (scanned < limit) {
            List<IndexedChunk> page = chunks.findIndexableAfter(after, PAGE_SIZE);
            if (page.isEmpty()) {
                break;
            }
            for (IndexedChunk chunk : page) {
                if (scanned >= limit) {
                    break;
                }
                after = chunk.chunkId();
                scanned++;
                // Code and table blocks legitimately repeat single-letter tokens
                // (assembly operands, matrix columns); only prose is linted.
                if (chunk.kind() != null && chunk.kind() != ChunkKind.PROSE) {
                    continue;
                }
                Optional<Match> match = firstMatch(chunk.body());
                if (match.isEmpty()) {
                    continue;
                }
                suspicious++;
                switch (match.get().pattern()) {
                    case "fused_function_word" -> fused++;
                    case "fused_column_label" -> labels++;
                    default -> duplicated++;
                }
                if (examples.size() < exampleLimit) {
                    examples.add(new Example(
                            chunk.docId(),
                            chunk.chunkId(),
                            chunk.pageFrom(),
                            chunk.lineStart(),
                            match.get().pattern(),
                            snippet(chunk.body(), match.get())));
                }
            }
        }
        long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
        return new Report(scanned, suspicious, fused, labels, duplicated,
                elapsedMs, examples);
    }

    /** @return the first matching hint for {@code text}, if any */
    static Optional<Match> firstMatch(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher fused = FUSED_FUNCTION_WORD.matcher(text);
        if (fused.find()) {
            return Optional.of(new Match("fused_function_word", fused.start(), fused.end()));
        }
        Matcher label = FUSED_COLUMN_LABEL.matcher(text);
        if (label.find()) {
            return Optional.of(new Match("fused_column_label", label.start(), label.end()));
        }
        Matcher duplicated = DUPLICATED_FUNCTION_WORD.matcher(text);
        if (duplicated.find()) {
            return Optional.of(new Match("duplicated_function_word",
                    duplicated.start(), duplicated.end()));
        }
        return Optional.empty();
    }

    private static String snippet(String body, Match match) {
        int from = Math.max(0, match.start() - SNIPPET_RADIUS);
        int to = Math.min(body.length(), match.end() + SNIPPET_RADIUS);
        String value = TextNormalizer.normalizeProse(body.substring(from, to));
        return (from > 0 ? "..." : "") + value + (to < body.length() ? "..." : "");
    }

    record Match(String pattern, int start, int end) {
    }

    /**
     * One citation-shaped hit. {@code pageFrom} is {@code null} for sources
     * without page metadata; {@code lineStart} is always present.
     */
    public record Example(long docId, long chunkId, Integer pageFrom, int lineStart,
            String pattern, String snippet) {
    }

    /**
     * @param scanned     chunks read
     * @param suspicious  chunks with at least one hint
     * @param elapsedMs   wall-clock duration of the scan
     * @param examples    first hits, at most the requested number
     */
    public record Report(long scanned, long suspicious, long fusedFunctionWords,
            long fusedColumnLabels, long duplicatedFunctionWords, long elapsedMs,
            List<Example> examples) {

        public Report {
            examples = examples == null ? List.of() : List.copyOf(examples);
        }
    }
}
