package io.github.dkruempe.kb.index;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.assertj.core.api.SoftAssertions;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.ingest.parse.PdfDocumentParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Opt-in, code-exact reachability audit for the Db2 z/OS codes book (doc 113).
 *
 * <p>The live-index audit {@code CorpusCatalogChunkingAuditTest} only proves
 * that no code is <em>orphaned</em> by a title-only fragment. It does not prove
 * that every code is actually reachable through the identifier postings that
 * search uses. This audit closes that gap on the production parse path:</p>
 *
 * <ol>
 *   <li>parse the real PDF with {@code PdfDocumentParser} (layout mode,
 *       {@code db2-zos}, 350 chunk tokens);</li>
 *   <li>chunk it with {@code StructureAwareChunker};</li>
 *   <li>collect every code announced by a {@link NormBlock.CatalogEntry} title
 *       ({@code -NNN});</li>
 *   <li>require at least one chunk that carries the code in its body, contains
 *       body words (not only the title/{@code SQLSTATE}), and whose indexed
 *       identifier set contains {@code sqlcode -NNN}.</li>
 * </ol>
 *
 * <p>The identifier set is built exactly like
 * {@code LuceneDocumentFactory}: {@code title + headingPath + body} fed to
 * {@link IdentifierExtractor#extract(String)}. Body-only extraction is
 * intentionally not used for the pass/fail decision: catalogue titles such as
 * {@code -051 identifier-name (sql-type) ...} start with a lower-case slot
 * name, so the row rule cannot fire on the body alone, while the real posting
 * comes from the {@code ... SQL codes ...} heading path. The body-only misses
 * are still printed as a diagnostic.</p>
 *
 * <p>Run it explicitly after parser/chunker or identifier changes:</p>
 *
 * <pre>{@code
 * mvn -B -ntp -Dtest=SqlCodeReachabilityAuditTest -Dkb.audit.reachability=true test
 * }</pre>
 *
 * <p>Without the system property a normal {@code mvn test} skips it. The audit
 * skips when the PDF is absent, like the other real-PDF tests.</p>
 */
class SqlCodeReachabilityAuditTest {

    private static final Path CODES_BOOK = Path.of("data/ibm/zos/db2z_12_codesbook.pdf");

    /** A catalogue entry title such as "-917 BIND PACKAGE FAILED". */
    private static final Pattern CATALOG_TITLE = Pattern.compile("^[\\u2212-](\\d{3,5})\\b");

    /** A code token in running text, including the Unicode minus. */
    private static final Pattern CODE_TOKEN = Pattern.compile("(?<![\\w.,])[\\u2212-](\\d{3,5})(?![\\w])");

    /**
     * Real body prose contains lower-case words. Catalogue titles are
     * upper-case, and {@code SQLSTATE}/{@code SQLCODE} labels alone are not an
     * answer. Three lower-case words keep the check robust against sentence
     * case titles such as "-206 COLUMN column-name DOES NOT EXIST" while still
     * rejecting title/SQLSTATE-only fragments.
     */
    private static final Pattern LOWER_BODY_WORD = Pattern.compile(
            "\\b(?!sqlcode\\b|sqlstate\\b)[a-z]{3,}\\b");
    private static final int MIN_BODY_WORDS = 3;

    /** Rows of the -457 keyword list; the list must stay anchored to its entry. */
    private static final Pattern KEYWORD_ROW = Pattern.compile("ALL\\s+AND\\s+ANY\\s+BETWEEN");

    @Test
    @Timeout(value = 180, unit = TimeUnit.SECONDS)
    @EnabledIfSystemProperty(named = "kb.audit.reachability", matches = "true")
    void everyCatalogCodeIsReachableWithBodyAndSqlCodeIdentifier() throws IOException {
        assumeTrue(Files.isRegularFile(CODES_BOOK), "Db2 z/OS codes book PDF not available");

        NormDoc doc = parseCodesBook();
        Set<String> catalogCodes = catalogCodes(doc);
        List<ChunkDraft> chunks = new StructureAwareChunker(properties()).chunk(doc);

        List<ChunkFacts> facts = chunks.stream()
                .map(chunk -> new ChunkFacts(chunk.ordinal(), chunk.text(),
                        codes(chunk.text()),
                        IdentifierExtractor.extract(doc.title() + "\n"
                                + safe(chunk.headingPath()) + "\n" + chunk.text()),
                        IdentifierExtractor.extract(chunk.text()),
                        hasBodyWords(chunk.text())))
                .toList();

        Map<String, Integer> reachableByCode = new LinkedHashMap<>();
        Set<String> bodyOnlyReachable = new LinkedHashSet<>();
        for (ChunkFacts chunk : facts) {
            for (String code : chunk.codes()) {
                if (!chunk.bodyWords()) {
                    continue;
                }
                if (chunk.identifiers().contains("sqlcode -" + code)
                        && !reachableByCode.containsKey(code)) {
                    reachableByCode.put(code, chunk.ordinal());
                }
                if (chunk.bodyOnlyIdentifiers().contains("sqlcode -" + code)) {
                    bodyOnlyReachable.add(code);
                }
            }
        }

        List<String> missing = new ArrayList<>();
        List<String> bodyOnlyMissing = new ArrayList<>();
        for (String code : catalogCodes) {
            if (!reachableByCode.containsKey(code)) {
                missing.add("-" + code);
            }
            if (!bodyOnlyReachable.contains(code)) {
                bodyOnlyMissing.add("-" + code);
            }
        }

        System.out.printf(
                "reachability audit: doc=113 catalogCodes=%d checked=%d reachable=%d missing=%d "
                        + "bodyOnlyMissing=%d chunks=%d%n",
                catalogCodes.size(), catalogCodes.size(), reachableByCode.size(), missing.size(),
                bodyOnlyMissing.size(), chunks.size());
        System.out.println("missing codes: " + (missing.isEmpty() ? "none" : missing));
        System.out.println("body-only missing codes (diagnostic, not an assertion): "
                + (bodyOnlyMissing.isEmpty() ? "none" : bodyOnlyMissing));
        for (String anchor : List.of("917", "913", "803", "457")) {
            System.out.println("anchor -" + anchor + " reachable chunk ordinal: "
                    + reachableByCode.getOrDefault(anchor, -1));
        }

        SoftAssertions softly = new SoftAssertions();

        softly.assertThat(catalogCodes.size())
                .as("doc 113 must announce more than 800 catalogue codes; found %d",
                        catalogCodes.size())
                .isGreaterThan(800);

        softly.assertThat(missing)
                .as("codes without any chunk that carries the code, has body words and "
                        + "produces the indexed identifier posting 'sqlcode -NNN': %s", missing)
                .isEmpty();

        for (String anchor : List.of("917", "913", "803")) {
            softly.assertThat(reachableByCode)
                    .as("catalogue entry -%s must be reachable with body and identifier posting",
                            anchor)
                    .containsKey(anchor);
            boolean entryChunkReachable = facts.stream()
                    .anyMatch(chunk -> startsWithCode(chunk.text(), anchor)
                            && chunk.bodyWords()
                            && chunk.identifiers().contains("sqlcode -" + anchor));
            softly.assertThat(entryChunkReachable)
                    .as("a chunk starting with the -%s entry title must carry body words and "
                            + "the 'sqlcode -%s' identifier posting; a cross-reference chunk "
                            + "alone is not enough", anchor, anchor)
                    .isTrue();
        }

        List<ChunkFacts> keywordRows = facts.stream()
                .filter(chunk -> KEYWORD_ROW.matcher(chunk.text()).find())
                .toList();
        softly.assertThat(keywordRows)
                .as("the -457 keyword list rows 'ALL AND ANY BETWEEN' must exist")
                .isNotEmpty();
        softly.assertThat(keywordRows)
                .as("every -457 keyword-list chunk must carry -457, body words and the "
                        + "'sqlcode -457' identifier posting")
                .allMatch(chunk -> chunk.bodyWords()
                        && chunk.identifiers().contains("sqlcode -457"));

        softly.assertAll();
    }

    private static Set<String> catalogCodes(NormDoc doc) {
        Set<String> codes = new TreeSet<>();
        for (NormSection section : doc.sections()) {
            if (section == null || section.blocks() == null) {
                continue;
            }
            for (NormBlock block : section.blocks()) {
                if (block instanceof NormBlock.CatalogEntry entry) {
                    Matcher matcher = CATALOG_TITLE.matcher(entry.text().strip());
                    if (matcher.find()) {
                        codes.add(matcher.group(1));
                    }
                }
            }
        }
        return codes;
    }

    private static boolean startsWithCode(String text, String code) {
        Matcher matcher = CATALOG_TITLE.matcher(text.strip());
        return matcher.find() && matcher.group(1).equals(code);
    }

    private static Set<String> codes(String text) {
        Set<String> codes = new LinkedHashSet<>();
        Matcher matcher = CODE_TOKEN.matcher(text);
        while (matcher.find()) {
            codes.add(matcher.group(1));
        }
        return codes;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static boolean hasBodyWords(String text) {
        Matcher matcher = LOWER_BODY_WORD.matcher(text);
        int found = 0;
        while (matcher.find()) {
            if (++found >= MIN_BODY_WORDS) {
                return true;
            }
        }
        return false;
    }

    private static NormDoc parseCodesBook() throws IOException {
        Path pdf = CODES_BOOK.toAbsolutePath();
        IngestCandidate candidate = new IngestCandidate(
                "db2z-12-codes",
                pdf.toUri().toString(),
                "Db2 12 for z/OS: Codes",
                "db2-zos",
                "12",
                "en",
                "application/pdf");
        return new PdfDocumentParser(properties())
                .parse(new RawDocument(Files.readAllBytes(pdf), "application/pdf",
                        pdf.toUri().toString()), candidate, null);
    }

    private static KbProperties properties() {
        KbProperties properties = new KbProperties();
        properties.getIngest().setPdfLayout(true);
        properties.getIngest().setDropBoilerplate(true);
        properties.getIngest().setChunkTokens(350);
        return properties;
    }

    private record ChunkFacts(int ordinal, String text, Set<String> codes,
            Set<String> identifiers, Set<String> bodyOnlyIdentifiers, boolean bodyWords) {
    }
}
