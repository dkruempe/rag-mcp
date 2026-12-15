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
                .contains("| 50 | AOT Cache | spring-boot-docs | n/a | 4.0 |")
                .contains("| 414 | AOT Cache | spring-boot-howto | n/a | 4.0 |")
                .contains("## Review plan (dry run)")
                .contains("Estimated impact if every DROP/DISABLE is applied")
                .contains("Nothing is deleted or modified by this report.");
    }

    @Test
    void theReviewPlanRecommendsKeepDropDisableAndInvestigate() {
        List<DuplicateTitleGroup> groups = List.of(
                new DuplicateTitleGroup("aot cache", List.of(
                        new DuplicateDocument(50L, "AOT Cache", "docs", "4.0", "file:/a", 12L,
                                "same", "spring-boot", "whole-a"),
                        new DuplicateDocument(414L, "AOT Cache", "howto", "4.0", "file:/b", 9L,
                                "same", "spring-boot", "whole-a"))),
                new DuplicateTitleGroup("packaging", List.of(
                        new DuplicateDocument(51L, "Packaging", "docs", "4.0", "file:/c", 7L,
                                "ref", "spring-boot"),
                        new DuplicateDocument(415L, "Packaging", "docs", "4.0", "file:/d", 6L,
                                "howto", "spring-boot"))),
                new DuplicateTitleGroup("empty", List.of(
                        new DuplicateDocument(60L, "Empty", "docs", "4.0", "file:/e", 0L,
                                null, "spring-boot"))),
                new DuplicateTitleGroup("versioned", List.of(
                        new DuplicateDocument(70L, "Versioned", "docs", "11.5", "file:/f", 8L,
                                "v115", "db2-luw", "whole-115"),
                        new DuplicateDocument(71L, "Versioned", "docs", "12.1", "file:/g", 8L,
                                "v121", "db2-luw", "whole-121"))));

        List<DuplicateReport.GroupPlan> plan = DuplicateReport.plan(groups);
        DuplicateReport.ActionSummary summary = DuplicateReport.summarizeActions(plan);

        assertThat(plan.get(0).action()).isEqualTo(DuplicateReport.Action.DROP);
        assertThat(plan.get(0).documents())
                .filteredOn(action -> action.action() == DuplicateReport.Action.DROP)
                .extracting(DuplicateReport.DocumentAction::id)
                .containsExactly(414L);
        assertThat(plan.get(1).action()).isEqualTo(DuplicateReport.Action.INVESTIGATE);
        assertThat(plan.get(2).action()).isEqualTo(DuplicateReport.Action.DISABLE);
        assertThat(plan.get(3).action()).isEqualTo(DuplicateReport.Action.KEEP);
        assertThat(summary.drop()).isEqualTo(1);
        assertThat(summary.disable()).isEqualTo(1);
        assertThat(summary.investigate()).isEqualTo(2);
        assertThat(summary.keep()).isEqualTo(3);
        assertThat(summary.removableChunks()).isEqualTo(9L);
    }

    @Test
    void exactContentDuplicatesAreDroppedWithinOneProductButInvestigatesAcrossProducts() {
        List<io.github.dkruempe.kb.domain.DuplicateContentGroup> groups = List.of(
                new io.github.dkruempe.kb.domain.DuplicateContentGroup("sha-a", List.of(
                        new DuplicateDocument(1L, "A", "src", "1.0", "file:/a", 4L, "h",
                                "spring-boot", "sha-a"),
                        new DuplicateDocument(2L, "A copy", "src2", "1.0", "file:/b", 4L, "h",
                                "spring-boot", "sha-a"))),
                new io.github.dkruempe.kb.domain.DuplicateContentGroup("sha-b", List.of(
                        new DuplicateDocument(3L, "B", "src", "1.0", "file:/c", 2L, "i",
                                "cics", "sha-b"),
                        new DuplicateDocument(4L, "B", "src", "1.0", "file:/d", 2L, "i",
                                "db2-luw", "sha-b"))));

        List<DuplicateReport.ContentPlan> plans = DuplicateReport.planContent(groups);

        assertThat(plans.get(0).action()).isEqualTo(DuplicateReport.Action.DROP);
        assertThat(plans.get(0).removableChunks()).isEqualTo(4L);
        assertThat(plans.get(1).action()).isEqualTo(DuplicateReport.Action.INVESTIGATE);
        assertThat(DuplicateReport.render(List.of(), groups, Instant.EPOCH, "/tmp/kb"))
                .contains("Exact content duplicates (all titles)")
                .contains("- drop: 1");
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
