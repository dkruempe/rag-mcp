package io.github.dkruempe.kb.index;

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
import io.github.dkruempe.kb.ingest.chunk.TokenCounter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Corpus-wide audit of the catalog-entry chunking contract. See
 * {@code docs/archive/reviews/2026-11-01-chunking-sqlcode.md} §5.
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
 * <p>This is an opt-in audit against the mutable live index, following the same
 * convention as {@code PdfFooterAuditTest} and
 * {@code PdfColumnOrderAuditTest}. Run it after a full re-ingest:</p>
 *
 * <pre>{@code
 * mvn -B -ntp -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test
 * }</pre>
 *
 * <p>Without {@code -Dkb.audit.corpus=true} the normal {@code mvn test} run
 * skips it, because the derived index is environment state, not a build
 * artifact. The audit also pins the expected corpus: if no chunk carries the
 * anchor entry {@code -917 BIND PACKAGE FAILED} from doc 113, the index is
 * stale or belongs to another corpus and the test skips with a message instead
 * of passing vacuously. Against the pre-fix index the audit stays red with 532
 * title-only chunks and 498 orphan codes until the re-ingest; all other
 * documents are clean.</p>
 *
 * <p>It does not parse PDFs and needs no embedding model.</p>
 */
class CorpusCatalogChunkingAuditTest {

    private static final Path INDEX = Path.of("data/lucene");

    /** First line: a code followed by text, e.g. "-917 BIND PACKAGE FAILED". */
    private static final Pattern CODE_LINE = Pattern.compile("^[\\u2212\\-]\\d{3,5}\\b.*\\p{L}.*");

    /** A code token in running text. */
    private static final Pattern CODE_TOKEN = Pattern.compile("(?<![\\w.,])[\\u2212\\-](\\d{3,5})(?![\\w])");

    /**
     * Anchor entry of the expected corpus. Doc 113 (Db2 z/OS Codes) must
     * contain this title; without it the index is not the corpus the audit was
     * written for and a green result would be meaningless.
     */
    private static final Pattern CATALOG_ANCHOR = Pattern.compile(
            "[\\u2212\\-]917\\s+BIND\\s+PACKAGE\\s+FAILED");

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
    @EnabledIfSystemProperty(named = "kb.audit.corpus", matches = "true")
    void noDocumentSplitsCatalogTitleFromItsBody() {
        assumeTrue(Files.isDirectory(INDEX), "Lucene index not available");

        Snapshot snapshot;
        try {
            snapshot = readIndex();
        } catch (IOException | RuntimeException ex) {
            assumeTrue(false, "Lucene index not readable: " + ex);
            return;
        }

        assumeTrue(snapshot.documents() > 100,
                () -> "index looks empty or truncated (" + snapshot.documents()
                        + " documents); audit would pass vacuously");
        assumeTrue(snapshot.hasCatalogAnchor(),
                "expected corpus not loaded: no chunk contains "
                        + "'-917 BIND PACKAGE FAILED' (doc 113); run a full re-ingest first");

        SoftAssertions softly = new SoftAssertions();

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
        boolean catalogAnchor = false;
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
                if (!catalogAnchor && CATALOG_ANCHOR.matcher(body).find()) {
                    catalogAnchor = true;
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
        return new Snapshot(chunksByDoc.size(), catalogAnchor, titleOnly, orphanCodes);
    }

    private static void audit(int docId, List<Chunk> chunks, List<String> titleOnly,
            List<String> orphanCodes) {
        List<Chunk> ordered = new ArrayList<>(chunks);
        ordered.sort(Comparator.comparingInt(Chunk::ordinal));
        Map<Integer, Chunk> chunksByOrdinal = new LinkedHashMap<>();
        Map<Integer, Set<String>> codesByOrdinal = new LinkedHashMap<>();
        for (Chunk chunk : ordered) {
            chunksByOrdinal.put(chunk.ordinal(), chunk);
            codesByOrdinal.put(chunk.ordinal(), codes(chunk.body()));
        }

        Set<Chunk> fragments = new LinkedHashSet<>();
        for (Chunk chunk : ordered) {
            Chunk previous = chunksByOrdinal.get(chunk.ordinal() - 1);
            if (isTitleOnlyFragment(chunk, previous)) {
                fragments.add(chunk);
                titleOnly.add("doc=" + docId + " ord=" + chunk.ordinal()
                        + " kind=" + chunk.kind() + " tokens=" + chunk.tokens()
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

    /**
     * A short chunk whose first line is a catalogue title is a title/body split
     * unless it is the intended continuation of the previous chunk.
     *
     * <p>A breadcrumb tail repeats the entry title at the start of a
     * continuation chunk for a long entry. It only counts as a continuation
     * when the chunk at {@code ordinal - 1} is an actual prose entry: same first
     * line, not a {@code table}/{@code list}, and carrying body words. Sharing a
     * code with a cross-reference or TOC chunk is not enough, and a chain of
     * title-only chunks never becomes a continuation.</p>
     */
    static boolean isTitleOnlyFragment(Chunk chunk, Chunk previous) {
        boolean structural = isStructuralKind(chunk.kind());
        boolean noBodyWords = !LOWER_STOPWORD.matcher(chunk.body()).find();
        return chunk.tokens() < SHORT_CHUNK_TOKENS
                && CODE_LINE.matcher(firstLine(chunk.body())).matches()
                && (structural || noBodyWords)
                && !isBreadcrumbContinuation(chunk, previous);
    }

    static boolean isBreadcrumbContinuation(Chunk chunk, Chunk previous) {
        if (previous == null || isStructuralKind(previous.kind())) {
            return false;
        }
        if (!LOWER_STOPWORD.matcher(previous.body()).find()) {
            return false;
        }
        return sharesCatalogTitle(chunk.body(), previous.body());
    }

    /**
     * A breadcrumb tail repeats the entry title, but the previous chunk may have
     * the first body sentence joined onto the same line (the accumulator joins
     * prose segments with a space). Comparing the whole first line would miss
     * that; a shared title prefix plus the same code is the reliable signal.
     */
    static boolean sharesCatalogTitle(String currentBody, String previousBody) {
        String current = firstLine(currentBody);
        String previous = firstLine(previousBody);
        if (!CODE_LINE.matcher(current).matches() || !CODE_LINE.matcher(previous).matches()) {
            return false;
        }
        String currentCode = codeDigits(current);
        if (currentCode.isEmpty() || !currentCode.equals(codeDigits(previous))) {
            return false;
        }
        int limit = Math.min(20, Math.min(current.length(), previous.length()));
        int prefix = 0;
        while (prefix < limit && current.charAt(prefix) == previous.charAt(prefix)) {
            prefix++;
        }
        return prefix >= limit;
    }

    private static boolean isStructuralKind(String kind) {
        return "table".equals(kind) || "list".equals(kind);
    }

    private static String codeDigits(String line) {
        Matcher matcher = CODE_TOKEN.matcher(line);
        return matcher.find() ? matcher.group(1) : "";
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

    record Chunk(int ordinal, String kind, String body) {

        int tokens() {
            return TokenCounter.count(body);
        }
    }

    record Snapshot(int documents, boolean hasCatalogAnchor, List<String> titleOnly,
            List<String> orphanCodes) {
    }
}
