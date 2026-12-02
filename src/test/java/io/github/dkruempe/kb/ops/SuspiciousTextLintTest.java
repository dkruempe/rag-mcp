package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.junit.jupiter.api.Test;

class SuspiciousTextLintTest {

    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final SuspiciousTextLint lint = new SuspiciousTextLint(chunks);

    @Test
    void flagsFusedColumnSentence() {
        assertThat(SuspiciousTextLint.firstMatch(
                "The requested operation is not performed. An The en SQLCODE -911, -913, "
                        + "or -923 is issued, and/or"))
                .hasValueSatisfying(match ->
                        assertThat(match.pattern()).isEqualTo("fused_function_word"));
    }

    @Test
    void flagsDuplicatedFunctionWordButNotSingleLetterVariables() {
        assertThat(SuspiciousTextLint.firstMatch("The lock is held in in the table space."))
                .hasValueSatisfying(match ->
                        assertThat(match.pattern()).isEqualTo("duplicated_function_word"));
        // Single-letter variables (m, n, c, b) are normal in IBM manuals and must
        // not be reported; the lint targets parser damage, not prose style.
        assertThat(SuspiciousTextLint.firstMatch(
                "The object x remains identified by its DBD name.")).isEmpty();
    }

    @Test
    void ignoresCleanProseAndIdentifiers() {
        assertThat(SuspiciousTextLint.firstMatch(
                "The environmental descriptor manager (EDM) function did not have enough "
                        + "storage in its pool or data space.")).isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "SQLCODE -911, -913, or -923 is issued, and/or message DSNT501I is issued."))
                .isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "See the C language reference for the SQLCODE mapping.")).isEmpty();
    }

    @Test
    void flagsErrorCodeColumnLabelFusedIntoProse() {
        assertThat(SuspiciousTextLint.firstMatch(
                "Correct the logic of the application program to ensure System action "
                        + "that it does not attempt to execute an OPEN statement."))
                .hasValueSatisfying(match ->
                        assertThat(match.pattern()).isEqualTo("fused_column_label"));
        assertThat(SuspiciousTextLint.firstMatch(
                "following situations. Programmer response Correct the application program."))
                .as("a label after a period is not matched by the same-line rule")
                .isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "The statement cannot be processed. any Explanation The cursor was open."))
                .hasValueSatisfying(match ->
                        assertThat(match.pattern()).isEqualTo("fused_column_label"));
        assertThat(SuspiciousTextLint.firstMatch(
                "System action System action\nThe statement cannot be processed."))
                .as("a repeated label is a duplicate column, not a mid-sentence label")
                .isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "See the Explanation above.")).isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "The numbers in each Explanation column refer to the notes.")).isEmpty();
    }

    @Test
    void ignoresLegitimateColumnLabelHeadings() {
        assertThat(SuspiciousTextLint.firstMatch(
                "System action\nThe statement cannot be processed.")).isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "Programmer response:\nCorrect the application program.")).isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "Explanation\n\nThe statement cannot be processed.")).isEmpty();
        assertThat(SuspiciousTextLint.firstMatch(
                "The application program attempted to execute an OPEN statement.")).isEmpty();
    }

    @Test
    void scanCountsSuspiciousChunksAndKeepsCitationExamples() {
        when(chunks.findIndexableAfter(0L, SuspiciousTextLint.PAGE_SIZE)).thenReturn(List.of(
                chunk(101L, 7L, 477, 23560,
                        "The requested operation is not performed. An The en SQLCODE -911."),
                chunk(102L, 7L, 478, 23600,
                        "The lock is held in in the table space until commit."),
                chunk(103L, 8L, 12, 340,
                        "A clean sentence that mentions SQLCODE -904 and a table space.")));

        SuspiciousTextLint.Report report = lint.scan(3, 50_000);

        assertThat(report.scanned()).isEqualTo(3);
        assertThat(report.suspicious()).isEqualTo(2);
        assertThat(report.fusedFunctionWords()).isEqualTo(1);
        assertThat(report.fusedColumnLabels()).isZero();
        assertThat(report.duplicatedFunctionWords()).isEqualTo(1);
        assertThat(report.examples()).hasSize(2);
        SuspiciousTextLint.Example first = report.examples().get(0);
        assertThat(first.docId()).isEqualTo(7);
        assertThat(first.chunkId()).isEqualTo(101);
        assertThat(first.pageFrom()).isEqualTo(477);
        assertThat(first.lineStart()).isEqualTo(23560);
        assertThat(first.pattern()).isEqualTo("fused_function_word");
        assertThat(first.snippet()).contains("An The en SQLCODE");
    }

    @Test
    void scanCountsFusedColumnLabelsSeparately() {
        when(chunks.findIndexableAfter(0L, SuspiciousTextLint.PAGE_SIZE)).thenReturn(List.of(
                chunk(301L, 113L, 142, 6272,
                        "Correct the logic of the application program to ensure System action "
                                + "that it does not attempt to execute an OPEN statement.")));

        SuspiciousTextLint.Report report = lint.scan(3, 50_000);

        assertThat(report.scanned()).isEqualTo(1);
        assertThat(report.suspicious()).isEqualTo(1);
        assertThat(report.fusedColumnLabels()).isEqualTo(1);
        assertThat(report.fusedFunctionWords()).isZero();
        assertThat(report.duplicatedFunctionWords()).isZero();
        assertThat(report.examples()).singleElement().satisfies(example -> {
            assertThat(example.pattern()).isEqualTo("fused_column_label");
            assertThat(example.pageFrom()).isEqualTo(142);
            assertThat(example.snippet()).contains("ensure System action");
        });
    }

    @Test
    void scanStopsAtTheChunkBound() {
        when(chunks.findIndexableAfter(0L, SuspiciousTextLint.PAGE_SIZE)).thenReturn(List.of(
                chunk(201L, 1L, null, 10, "The lock is held in in the table space."),
                chunk(202L, 1L, null, 20, "The object y remains identified by its DBD name.")));

        SuspiciousTextLint.Report report = lint.scan(3, 1);

        assertThat(report.scanned()).isEqualTo(1);
        assertThat(report.suspicious()).isEqualTo(1);
        assertThat(report.examples()).hasSize(1);
    }

    private static IndexedChunk chunk(long chunkId, long docId, Integer page, int line,
            String body) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId, "uri", "title", "heading",
                body, "db2", "12", "PDF", "TEST", "en", 0, line, line + 5,
                null, null, page, page);
    }
}
