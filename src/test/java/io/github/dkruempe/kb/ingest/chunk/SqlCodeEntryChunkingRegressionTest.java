package io.github.dkruempe.kb.ingest.chunk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.assertj.core.api.SoftAssertions;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.parse.PdfDocumentParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Regression test for the SQL-code catalogue of the Db2 z/OS codes book. See
 * {@code docs/archive/reviews/2026-11-01-chunking-sqlcode.md}.
 *
 * <p>The catalogue prints each entry as a bold title ({@code -917 BIND PACKAGE
 * FAILED}) followed by its body. The test protects the invariant that failed
 * before the entry-aware fix: the chunk that names an entry must also contain
 * the sentence that answers it. The two former failure modes stay covered:</p>
 * <ul>
 *   <li>{@code -913}: a multi-line bold title became a standalone title-only
 *       {@code TABLE} chunk;</li>
 *   <li>{@code -917}: a single-line title stayed in prose at the end of a full
 *       chunk, while the body started the next chunk without the code.</li>
 * </ul>
 *
 * <p>The test drives the real pipeline (layout parser → outline sections →
 * chunker) on the real PDF and asserts the retrieval unit, not an
 * implementation detail. Any correct implementation (parser block kind,
 * chunker boundary, title breadcrumb) passes; no synthetic fixture can drift
 * from the production parse.</p>
 *
 * <p>Skipped when the corpus is absent, like the other real-PDF tests. The
 * full-book parse takes about 12 s and ~750 MB, so this is the only test that
 * parses an entire IBM manual; the page-level tests stay fast.</p>
 */
class SqlCodeEntryChunkingRegressionTest {

    private static final Path CODES_BOOK = Path.of("data/ibm/zos/db2z_12_codesbook.pdf");

    private static final Pattern BIND_TITLE = Pattern.compile("-917\\s+BIND PACKAGE FAILED");
    private static final String BIND_BODY = "The bind fails and the package is not created.";

    private static final Pattern DEADLOCK_TITLE =
            Pattern.compile("-913\\s+UNSUCCESSFUL EXECUTION");
    private static final String DEADLOCK_BODY = "The application was the victim in a deadlock";

    /**
     * The {@code -457} entry prints a multi-column keyword list. Its rows are
     * laid out as ragged columns, so the layout parser emits row 1 as prose, a
     * two-row fragment as {@code TABLE}, and the rest as prose. The retrieval
     * contract is that every chunk carrying the list still names the entry.
     */
    private static final Pattern KEYWORD_ROW =
            Pattern.compile("(?s)ALL\\b.{0,40}\\bAND\\b.{0,40}\\bANY\\b.{0,40}\\bBETWEEN");
    private static final String ENTRY_457 = "-457";

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    void keepsSqlCodeEntryTitleWithItsBody() throws IOException {
        assumeTrue(Files.isRegularFile(CODES_BOOK), "Db2 z/OS codes book PDF not available");

        NormDoc doc = parseCodesBook();
        List<ChunkDraft> chunks = chunks(doc);

        SoftAssertions softly = new SoftAssertions();
        softly.assertThat(answered(chunks, BIND_TITLE, BIND_BODY))
                .as("no chunk names -917 and contains its body [%s]; the title ends a chunk and "
                        + "the follow-up chunk has no code", BIND_BODY)
                .isTrue();
        softly.assertThat(answered(chunks, DEADLOCK_TITLE, DEADLOCK_BODY))
                .as("no chunk names -913 and contains its body [%s]; the title is a standalone "
                        + "title-only fragment", DEADLOCK_BODY)
                .isTrue();

        ChunkDraft bindAnswer = chunks.stream()
                .filter(chunk -> BIND_TITLE.matcher(chunk.text()).find()
                        && chunk.text().contains(BIND_BODY))
                .findFirst()
                .orElse(null);
        softly.assertThat(bindAnswer)
                .as("no chunk names -917 and contains its body [%s]", BIND_BODY)
                .isNotNull();
        if (bindAnswer != null) {
            softly.assertThat(doc.sections().get(bindAnswer.sectionOrdinal()).heading())
                    .as("the -917 chunk must belong to its entry section, not to the whole chapter")
                    .contains("-917 BIND PACKAGE FAILED");
            softly.assertThat(bindAnswer.headingPath())
                    .as("the entry heading must follow the chapter in the heading path")
                    .contains("Chapter 2")
                    .contains("-917 BIND PACKAGE FAILED");
        }

        List<ChunkDraft> keywordRows = chunks.stream()
                .filter(chunk -> KEYWORD_ROW.matcher(chunk.text()).find())
                .toList();
        softly.assertThat(keywordRows)
                .as("keyword-list rows of -457 must not become an unanchored table fragment")
                .isNotEmpty()
                .allMatch(SqlCodeEntryChunkingRegressionTest::anchored);

        List<ChunkDraft> keywordTail = chunks.stream()
                .filter(chunk -> chunk.text().contains("DISTINCT")
                        && chunk.text().contains("SIMILAR")
                        && chunk.text().contains("UNKNOWN"))
                .toList();
        softly.assertThat(keywordTail)
                .as("the tail of the -457 keyword list must still name the entry")
                .isNotEmpty()
                .allMatch(SqlCodeEntryChunkingRegressionTest::anchored);

        softly.assertThat(chunks)
                .as("a real IBM table inside an entry must stay TABLE")
                .anySatisfy(chunk -> {
                    assertThat(chunk.kind()).isEqualTo(ChunkKind.TABLE);
                    assertThat(chunk.text()).contains("BIGINT");
                });

        softly.assertAll();
    }

    /** Text or heading path names the entry; either anchor is retrievable. */
    private static boolean anchored(ChunkDraft chunk) {
        return chunk.text().contains(ENTRY_457) || chunk.headingPath().contains(ENTRY_457);
    }

    /**
     * The retrieval contract: one chunk must both name the entry and answer it.
     * Cross-reference tables elsewhere in the book may repeat the title without
     * the body; they must not satisfy the assertion on their own.
     */
    private static boolean answered(List<ChunkDraft> chunks, Pattern title, String body) {
        return chunks.stream()
                .filter(chunk -> title.matcher(chunk.text()).find())
                .anyMatch(chunk -> chunk.text().contains(body));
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

    private static List<ChunkDraft> chunks(NormDoc doc) {
        return new StructureAwareChunker(properties()).chunk(doc);
    }

    private static KbProperties properties() {
        KbProperties properties = new KbProperties();
        properties.getIngest().setPdfLayout(true);
        properties.getIngest().setDropBoilerplate(true);
        properties.getIngest().setChunkTokens(350);
        return properties;
    }
}
