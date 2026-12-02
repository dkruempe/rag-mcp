package io.github.dkruempe.kb.ingest.preflight;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.SourceKind;
import org.junit.jupiter.api.Test;

class PreflightPrinterTest {

    @Test
    void printsStableSummaryAndPreviewLines() {
        PreflightReport report = new PreflightReport(5, 1, List.of(
                new PreflightReport.SourcePreflight(SourceKind.PDF_DIR, "ibm-db2", 42, 1,
                        1, 0, 64, 18, List.of(
                                new PreflightReport.DocumentPreflight("IBM Db2",
                                        "db2/sqlref.pdf", "application/pdf", true, null,
                                        64, 18, 4210, List.of(
                                                new PreflightReport.ChunkPreview(0, 42, 58,
                                                        ChunkKind.PROSE, 180,
                                                        "Db2 11.5 > SQL Reference > LOCK TABLE",
                                                        "LOCK TABLE table-name IN EXCLUSIVE MODE ...")))))));

        assertThat(PreflightPrinter.lines(report, false)).containsExactly(
                "preflight: source=ibm-db2 kind=PDF_DIR candidates=42 inspected=1 ok=1 "
                        + "errors=0 chunks=64 sections=18",
                "  ok    chunks=64 sections=18 tokens=4210  IBM Db2  (db2/sqlref.pdf, application/pdf)");

        assertThat(PreflightPrinter.lines(report, true)).containsExactly(
                "preview: source=ibm-db2 kind=PDF_DIR candidates=42 inspected=1 ok=1 "
                        + "errors=0 chunks=64 sections=18",
                "  ok    chunks=64 sections=18 tokens=4210  IBM Db2  (db2/sqlref.pdf, application/pdf)",
                "  chunk 1  lines=42-58 kind=PROSE tokens=180  "
                        + "Db2 11.5 > SQL Reference > LOCK TABLE",
                "    LOCK TABLE table-name IN EXCLUSIVE MODE ...");
    }

    @Test
    void printsPerDocumentErrorsWithoutAbortingTheSource() {
        PreflightReport report = new PreflightReport(5, 0, List.of(
                new PreflightReport.SourcePreflight(SourceKind.HTML_DIR, "demo", 2, 2, 1, 1,
                        1, 1, List.of(
                                new PreflightReport.DocumentPreflight("Broken", "bad.html",
                                        "text/html", false,
                                        "fetch failed: ConnectorException: HTTP 500", 0, 0, 0,
                                        List.of())))));

        assertThat(PreflightPrinter.lines(report, false))
                .contains("  error chunks=0 sections=0 tokens=0  Broken  (bad.html, text/html)",
                        "    fetch failed: ConnectorException: HTTP 500");
    }
}
