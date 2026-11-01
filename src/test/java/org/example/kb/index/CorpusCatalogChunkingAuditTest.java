package org.example.kb.index;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.MultiBits;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.Bits;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Corpus-wide audit of the catalog-entry chunking contract. See
 * {@code docs/REVIEW-2026-11-01-CHUNKING-SQLCODE.md} §5.
 *
 * <p>Every IBM manual that prints entries as a bold title plus a body must keep
 * both in one retrieval unit. The test reads the live Lucene index, groups the
 * stored chunks by document and asserts two corpus-wide invariants:</p>
 * <ol>
 *   <li>no chunk consists only of a catalogue title (a short chunk whose first
 *       line is {@code -NNN <text>});</li>
 *   <li>no {@code -NNN} code is reachable only through such a title-only
 *       chunk; a body chunk must also carry the code.</li>
 * </ol>
 *
 * <p>Red before the fix: Doc 113 (Db2 z/OS Codes) has 532 title-only chunks
 * and 498 codes that appear nowhere but in a title-only chunk. All other 204
 * documents are clean today; the test stays in the suite so a future parser or
 * chunker change cannot reintroduce the defect in any document.</p>
 *
 * <p>Runs against the derived index, so it is skipped when
 * {@code data/lucene} is absent and must be executed after a full re-ingest.
 * It does not parse PDFs and needs no embedding model.</p>
 */
class CorpusCatalogChunkingAuditTest {

    private static final Path INDEX = Path.of("data/lucene");

    /** First line: a code followed by text, e.g. "-917 BIND PACKAGE FAILED". */
    private static final Pattern CODE_LINE = Pattern.compile("^[\\u2212\\-]\\d{3,5}\\b.*\\p{L}.*");

    /** A code token in running text. */
    private static final Pattern CODE_TOKEN = Pattern.compile("(?<![\\w.,])[\\u2212\\-](\\d{3,5})(?![\\w])");

    /**
     * A body sentence contains a lower-case function word; an all-caps title
     * does not. Used to catch prose-shaped title fragments in addition to the
     * structural table/list fragments.
     */
    private static final Pattern LOWER_STOPWORD = Pattern.compile(
            "\\b(?:the|and|of|to|in|is|are|for|with|by|that|this|from|was|were|be|not|as|or|on|at|an|a|it|its|can|will)\\b");

    /** Layout title fragments stay far below a normal 350-token chunk. */
    private static final int SHORT_CHUNK_TOKENS = 120;

    @Test
    @Timeout(120)
    void noDocumentSplitsCatalogTitleFromItsBody() throws IOException {
        assumeTrue(Files.isDirectory(INDEX), "Lucene index not available");

        Snapshot snapshot = readIndex();
        SoftAssertions softly = new SoftAssertions();

        softly.assertThat(snapshot.documents())
                .as("index looks empty or truncated; audit would pass vacuously")
                .isGreaterThan(100);

        softly.assertThat(snapshot.titleOnly().isEmpty())
                .as("title-only catalogue chunks: total=%d, first examples:%n%s",
                        snapshot.titleOnly().size(), examples(snapshot.titleOnly()))
                .isTrue();

        softly.assertThat(snapshot.orphanCodes().isEmpty())
                .as("codes whose body chunk does not repeat the code: total=%d, first examples:%n%s",
                        snapshot.orphanCodes().size(), examples(snapshot.orphanCodes()))
                .isTrue();

        softly.assertAll();
    }

    private static String examples(List<String> violations) {
        return String.join(System.lineSeparator(),
                violations.subList(0, Math.min(20, violations.size())));
    }

    private static Snapshot readIndex() throws IOException {
        Map<Integer, List<Chunk>> chunksByDoc = new TreeMap<>();
        try (Directory directory = FSDirectory.open(INDEX);
                DirectoryReader reader = DirectoryReader.open(directory)) {
            StoredFields storedFields = reader.storedFields();
            Bits live = MultiBits.getLiveDocs(reader);
            for (int i = 0; i < reader.maxDoc(); i++) {
                if (live != null && !live.get(i)) {
                    continue;
                }
                Document document;
                try {
                    document = storedFields.document(i);
                } catch (IOException | RuntimeException ex) {
                    continue;
                }
                String body = document.get(LuceneFields.BODY);
                String docId = document.get(LuceneFields.DOC_ID);
                String ordinal = document.get(LuceneFields.ORDINAL);
                if (body == null || docId == null || ordinal == null) {
                    continue;
                }
                chunksByDoc.computeIfAbsent(Integer.parseInt(docId), ignored -> new ArrayList<>())
                        .add(new Chunk(Integer.parseInt(ordinal),
                                document.get(LuceneFields.CHUNK_KIND), body));
            }
        }

        List<String> titleOnly = new ArrayList<>();
        List<String> orphanCodes = new ArrayList<>();
        for (Map.Entry<Integer, List<Chunk>> entry : chunksByDoc.entrySet()) {
            audit(entry.getKey(), entry.getValue(), titleOnly, orphanCodes);
        }
        return new Snapshot(chunksByDoc.size(), titleOnly, orphanCodes);
    }

    private static void audit(int docId, List<Chunk> chunks, List<String> titleOnly,
            List<String> orphanCodes) {
        List<Chunk> ordered = new ArrayList<>(chunks);
        ordered.sort(Comparator.comparingInt(Chunk::ordinal));
        Map<Integer, Set<String>> codesByOrdinal = new LinkedHashMap<>();
        for (Chunk chunk : ordered) {
            codesByOrdinal.put(chunk.ordinal(), codes(chunk.body()));
        }

        Set<Chunk> fragments = new LinkedHashSet<>();
        for (Chunk chunk : ordered) {
            boolean structural = "table".equals(chunk.kind()) || "list".equals(chunk.kind());
            boolean noBodyWords = !LOWER_STOPWORD.matcher(chunk.body()).find();
            Set<String> codes = codesByOrdinal.getOrDefault(chunk.ordinal(), Set.of());
            Set<String> previous = codesByOrdinal.getOrDefault(chunk.ordinal() - 1, Set.of());
            // A breadcrumb tail of a long entry repeats the title after a chunk
            // that already carried the code; that is the intended continuation,
            // not a title/body split.
            boolean continuation = codes.stream().anyMatch(previous::contains);
            if (!continuation
                    && chunk.tokenEstimate() < SHORT_CHUNK_TOKENS
                    && CODE_LINE.matcher(firstLine(chunk.body())).matches()
                    && (structural || noBodyWords)) {
                fragments.add(chunk);
                titleOnly.add("doc=" + docId + " ord=" + chunk.ordinal()
                        + " kind=" + chunk.kind() + " tokens=" + chunk.tokenEstimate()
                        + " [" + preview(chunk.body()) + "]");
            }
        }
        if (fragments.isEmpty()) {
            return;
        }

        Set<String> fragmentCodes = new LinkedHashSet<>();
        for (Chunk fragment : fragments) {
            fragmentCodes.addAll(codesByOrdinal.getOrDefault(fragment.ordinal(), Set.of()));
        }
        Set<String> codesWithBody = new LinkedHashSet<>();
        for (Chunk chunk : ordered) {
            if (!fragments.contains(chunk)) {
                codesWithBody.addAll(codesByOrdinal.getOrDefault(chunk.ordinal(), Set.of()));
            }
        }
        for (String code : fragmentCodes) {
            if (!codesWithBody.contains(code)) {
                orphanCodes.add("doc=" + docId + " code=-" + code);
            }
        }
    }

    private static Set<String> codes(String body) {
        Set<String> codes = new LinkedHashSet<>();
        Matcher matcher = CODE_TOKEN.matcher(body);
        while (matcher.find()) {
            codes.add(matcher.group(1));
        }
        return codes;
    }

    private static String firstLine(String body) {
        int newline = body.indexOf('\n');
        return (newline < 0 ? body : body.substring(0, newline)).strip();
    }

    private static String preview(String body) {
        String text = body.strip().replace('\n', ' ');
        return text.length() <= 100 ? text : text.substring(0, 100);
    }

    private record Chunk(int ordinal, String kind, String body) {

        private int tokenEstimate() {
            return Math.max(1, body.length() / 4);
        }
    }

    private record Snapshot(int documents, List<String> titleOnly, List<String> orphanCodes) {
    }
}
