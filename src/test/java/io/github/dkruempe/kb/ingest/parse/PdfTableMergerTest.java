package io.github.dkruempe.kb.ingest.parse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PdfTableMergerTest {

    private static final String HEADER = "Name            Value       Unit";

    @Test
    void mergesFragmentsAcrossPagesAndRemovesRepeatedHeaderAndCaption() {
        PdfBlock caption = caption("Table 7. Options", 1);
        PdfBlock first = table(1, 1,
                HEADER,
                "Alpha           1           kg",
                "Beta            2           m");
        PdfBlock continued = caption("Table 7. Options (continued)", 2);
        PdfBlock second = table(2, 2,
                HEADER,
                "Gamma           3           s",
                "Delta           4           s");

        List<PdfBlock> merged = PdfTableMerger.merge(
                List.of(caption, first, continued, second));

        assertThat(merged).extracting(PdfBlock::kind)
                .containsExactly(PdfBlockKind.CAPTION, PdfBlockKind.TABLE);
        PdfBlock table = merged.get(1);
        assertThat(table.pageFrom()).isEqualTo(1);
        assertThat(table.pageTo()).isEqualTo(2);
        assertThat(table.text())
                .contains("Alpha")
                .contains("Beta")
                .contains("Gamma")
                .contains("Delta")
                .doesNotContain("continued");
        assertThat(occurrences(table.text(), "Name            Value")).isEqualTo(1);
    }

    @Test
    void keepsDifferentTablesSeparate() {
        PdfBlock first = table(1, 1,
                HEADER,
                "Alpha           1           kg");
        PdfBlock secondCaption = caption("Table 8. Other options", 2);
        PdfBlock second = table(2, 2,
                HEADER,
                "Gamma           3           s");

        List<PdfBlock> merged = PdfTableMerger.merge(List.of(first, secondCaption, second));

        assertThat(merged).filteredOn(block -> block.kind() == PdfBlockKind.TABLE).hasSize(2);
        assertThat(merged).contains(secondCaption);
    }

    @Test
    void absorbsPageNumberAndWrappedCellFragmentsBetweenFragments() {
        PdfBlock first = table(1, 1,
                HEADER,
                "jdk_64_path     Configurable    on page");
        PdfBlock footer = new PdfBlock(PdfBlockKind.PROSE,
                "18 IBM Db2 V11.5: Configuration Parameters", 1, 1);
        PdfBlock continued = caption("Table 5. DAS Configuration Parameters (continued)", 2);
        PdfBlock second = table(2, 2,
                HEADER,
                "jdk_path        Configurable    on page");
        PdfBlock pageNumber = new PdfBlock(PdfBlockKind.PROSE, "230", 2, 2);
        PdfBlock third = table(2, 2,
                "sched_enable    Configurable    Scheduler mode");

        List<PdfBlock> merged = PdfTableMerger.merge(
                List.of(first, footer, continued, second, pageNumber, third));

        assertThat(merged).filteredOn(block -> block.kind() == PdfBlockKind.TABLE).hasSize(1);
        PdfBlock table = merged.get(0);
        assertThat(table.pageFrom()).isEqualTo(1);
        assertThat(table.pageTo()).isEqualTo(2);
        assertThat(table.text())
                .contains("on page 230")
                .contains("sched_enable")
                .doesNotContain("IBM Db2 V11.5")
                .doesNotContain("continued");
        assertThat(occurrences(table.text(), "Name            Value")).isEqualTo(1);
    }

    @Test
    void dropsRepeatedHeaderThatWasClassifiedAsProse() {
        PdfBlock first = table(1, 1,
                HEADER,
                "Alpha           1           kg");
        PdfBlock headerAsProse = new PdfBlock(PdfBlockKind.PROSE,
                "Name Value Unit", 2, 2);
        PdfBlock second = table(2, 2,
                "Gamma           3           s");

        List<PdfBlock> merged = PdfTableMerger.merge(
                List.of(first, headerAsProse, second));

        assertThat(merged).filteredOn(block -> block.kind() == PdfBlockKind.TABLE).hasSize(1);
        assertThat(merged.get(0).text())
                .contains("Alpha")
                .contains("Gamma");
        assertThat(occurrences(merged.get(0).text(), "Name")).isEqualTo(1);
        assertThat(merged).doesNotContain(headerAsProse);
    }

    @Test
    void stopsAtRealNoteInsteadOfSwallowingIt() {
        PdfBlock first = table(1, 1,
                HEADER,
                "Alpha           1           kg");
        PdfBlock note = new PdfBlock(PdfBlockKind.PROSE,
                "Note: This table continues on the next page.", 2, 2);
        PdfBlock second = table(2, 2,
                HEADER,
                "Gamma           3           s");

        List<PdfBlock> merged = PdfTableMerger.merge(List.of(first, note, second));

        assertThat(merged).contains(note);
        assertThat(merged).filteredOn(block -> block.kind() == PdfBlockKind.TABLE).hasSize(2);
    }

    @Test
    void stopsAtHeadingAndAtANonTableCaption() {
        PdfBlock first = table(1, 1,
                HEADER,
                "Alpha           1           kg");
        PdfBlock heading = new PdfBlock(PdfBlockKind.HEADING, "Next section", 2, 2);
        PdfBlock second = table(2, 2,
                HEADER,
                "Gamma           3           s");

        assertThat(PdfTableMerger.merge(List.of(first, heading, second)))
                .filteredOn(block -> block.kind() == PdfBlockKind.TABLE)
                .hasSize(2);

        PdfBlock figure = new PdfBlock(PdfBlockKind.CAPTION, "Figure 4. Overview", 2, 2);
        assertThat(PdfTableMerger.merge(List.of(first, figure, second)))
                .filteredOn(block -> block.kind() == PdfBlockKind.TABLE)
                .hasSize(2);
    }

    @Test
    void doesNotMergeAcrossASkippedPage() {
        PdfBlock first = table(1, 1,
                HEADER,
                "Alpha           1           kg");
        PdfBlock third = table(3, 3,
                HEADER,
                "Gamma           3           s");

        assertThat(PdfTableMerger.merge(List.of(first, third)))
                .filteredOn(block -> block.kind() == PdfBlockKind.TABLE)
                .hasSize(2);
    }

    @Test
    void keepsASingleTableUnchanged() {
        PdfBlock table = table(1, 1, HEADER, "Alpha           1           kg");

        assertThat(PdfTableMerger.merge(List.of(table))).containsExactly(table);
    }

    private static PdfBlock table(int pageFrom, int pageTo, String... rows) {
        return new PdfBlock(PdfBlockKind.TABLE, String.join("\n", rows), pageFrom, pageTo);
    }

    private static PdfBlock caption(String text, int page) {
        return new PdfBlock(PdfBlockKind.CAPTION, text, page, page);
    }

    private static int occurrences(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
