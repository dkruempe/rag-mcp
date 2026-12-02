package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.domain.DuplicateDocument;
import io.github.dkruempe.kb.domain.DuplicateTitleGroup;
import org.junit.jupiter.api.Test;

class DuplicateReportTest {

    @Test
    void summarizesPairsAndRendersEveryDuplicate() {
        List<DuplicateTitleGroup> groups = List.of(
                new DuplicateTitleGroup("aot cache", List.of(
                        document(50L, "AOT Cache", "spring-boot-docs", "4.0",
                                "https://example.org/reference/aot-cache", 12L, "same"),
                        document(414L, "AOT Cache", "spring-boot-howto", "4.0",
                                "https://example.org/how-to/aot-cache", 9L, "same"))),
                new DuplicateTitleGroup("packaging", List.of(
                        document(51L, "Packaging", "spring-boot-docs", "4.0",
                                "https://example.org/reference/packaging", 7L, "ref"),
                        document(415L, "Packaging", "spring-boot-howto", "4.0",
                                "https://example.org/how-to/packaging", 6L, "howto"))));

        DuplicateReport.Summary summary = DuplicateReport.summarize(groups);

        assertThat(summary.groups()).isEqualTo(2);
        assertThat(summary.documents()).isEqualTo(4);
        assertThat(summary.identicalPairs()).isEqualTo(1);
        assertThat(summary.differentPairs()).isEqualTo(1);

        String markdown = DuplicateReport.render(groups, Instant.parse("2026-10-31T12:00:00Z"),
                "/tmp/kb");

        assertThat(markdown)
                .contains("# Duplicate report")
                .contains("Duplicate groups: 2")
                .contains("Documents in groups: 4")
                .contains("Identical-first-chunk pairs: 1")
                .contains("Different-content pairs: 1")
                .contains("## 1. aot cache (2 documents)")
                .contains("Group verdict: first chunk identical")
                .contains("## 2. packaging (2 documents)")
                .contains("Group verdict: different content")
                .contains("| 50 | AOT Cache | spring-boot-docs | 4.0 |")
                .contains("| 414 | AOT Cache | spring-boot-howto | 4.0 |")
                .contains("Nothing is deleted or modified by this report.");
    }

    @Test
    void countsMissingHashesAsDifferentAndRendersAnEmptyReport() {
        DuplicateTitleGroup empty = new DuplicateTitleGroup("empty", List.of(
                document(1L, "Empty", "docs", "4.0", "file:/a", 0L, null),
                document(2L, "Empty", "docs", "4.0", "file:/b", 0L, null)));

        assertThat(DuplicateReport.summarize(List.of(empty)).differentPairs()).isEqualTo(1);
        assertThat(DuplicateReport.render(List.of(empty), Instant.EPOCH, "/tmp/kb"))
                .contains("different content")
                .contains("| n/a |");

        String emptyReport = DuplicateReport.render(List.of(), Instant.EPOCH, "/tmp/kb");
        assertThat(emptyReport)
                .contains("Duplicate groups: 0")
                .contains("No duplicate titles among ACTIVE documents.");
    }

    private static DuplicateDocument document(long id, String title, String source,
            String version, String uri, long chunks, String hash) {
        return new DuplicateDocument(id, title, source, version, uri, chunks, hash);
    }
}
