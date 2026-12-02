package io.github.dkruempe.kb.present;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import org.junit.jupiter.api.Test;

class ChunkBodyRendererTest {

    @Test
    void codePreservesIndentationAndEscapesHtml() {
        String code = "if (x) {\n    run(\"<script>\");\n}";

        String html = ChunkBodyRenderer.render(code, ChunkKind.CODE);

        assertThat(html).isEqualTo("<pre class=\"code-block\"><code>"
                + "if (x) {\n    run(&quot;&lt;script&gt;&quot;);\n}"
                + "</code></pre>\n");
        assertThat(html).doesNotContain("<script>");
    }

    @Test
    void rendersSpaceAlignedPdfTableAsADataTable() {
        String table = "Name    Value    Status\n"
                + "Alpha   1    OK\n"
                + "Beta    2    OK";

        String html = ChunkBodyRenderer.render(table, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>", "<th>Value</th>", "<th>Status</th>");
        assertThat(html).contains("<td>Alpha</td>", "<td>1</td>", "<td>OK</td>");
        assertThat(html).contains("<td>Beta</td>", "<td>2</td>");
        assertThat(html).doesNotContain("table-block");
    }

    @Test
    void keepsTwoRowTwoColumnTextAsPreformattedFallback() {
        String text = "Name    Value\n"
                + "Alpha   1";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).startsWith("<pre class=\"table-block\">");
        assertThat(html).contains("Name    Value");
        assertThat(html).doesNotContain("data-table");
    }

    @Test
    void rendersThreeRowTwoColumnTable() {
        String text = "Name    Value\n"
                + "Alpha   1\n"
                + "Beta    2";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>", "<th>Value</th>");
        assertThat(html).contains("<td>Alpha</td>", "<td>1</td>");
        assertThat(html).contains("<td>Beta</td>", "<td>2</td>");
        assertThat(html).doesNotContain("table-block");
    }

    @Test
    void rendersTwoRowThreeColumnTable() {
        String text = "Name    Value    Status\n"
                + "Alpha   1    OK";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>", "<th>Value</th>", "<th>Status</th>");
        assertThat(html).contains("<td>Alpha</td>", "<td>1</td>", "<td>OK</td>");
        assertThat(html.split("<tr>", -1)).hasSize(3);
        assertThat(html).doesNotContain("table-block");
    }

    @Test
    void rendersHeaderlessNumericTableWithoutHeader() {
        String text = "245    123-45-6789    First entry\n"
                + "246    987-65-4321    Second entry";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<tbody>");
        assertThat(html).contains("<td>245</td>", "<td>123-45-6789</td>",
                "<td>First entry</td>");
        assertThat(html).doesNotContain("<thead>");
        assertThat(html).doesNotContain("<th>");
    }

    @Test
    void acceptsCommentPrefixedFirstRowAsHeader() {
        String text = "//    PROGLIB=ABC123    Name of output library\n"
                + "//    PROGLIB=DEF456    Another output library";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<thead>");
        assertThat(html).contains("<th>//</th>", "<th>PROGLIB=ABC123</th>");
        assertThat(html).contains("<td>PROGLIB=DEF456</td>");
    }

    @Test
    void dropsRuleLineAndTreatsFirstRowAsHeader() {
        String text = "Name    Value    Status\n"
                + "--------    -----    ----------------\n"
                + "Alpha    1    OK\n"
                + "Beta    2    OK";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<thead>");
        assertThat(html).contains("<th>Name</th>");
        assertThat(html).doesNotContain("--------");
        assertThat(html).doesNotContain("----");
    }

    @Test
    void fallsBackForSingleCharacterMarkdownGrid() {
        StringBuilder table = new StringBuilder("|");
        for (int column = 0; column < 12; column++) {
            table.append(" ").append((char) ('a' + column)).append(" |");
        }
        table.append("\n|");
        for (int column = 0; column < 12; column++) {
            table.append(" --- |");
        }
        table.append("\n|");
        for (int column = 0; column < 12; column++) {
            table.append(" ").append((char) ('a' + column)).append(" |");
        }

        String html = ChunkBodyRenderer.render(table.toString(), ChunkKind.TABLE);

        assertThat(html).startsWith("<pre class=\"table-block\">");
        assertThat(html).doesNotContain("data-table");
    }

    @Test
    void keepsWideFeatureMatrixWithLabelColumnAsTable() {
        StringBuilder table = new StringBuilder("| Type |");
        for (int column = 0; column < 11; column++) {
            table.append(" h").append(column).append(" |");
        }
        table.append("\n| --- |");
        for (int column = 0; column < 11; column++) {
            table.append(" --- |");
        }
        table.append("\n| CHAR |");
        for (int column = 0; column < 11; column++) {
            table.append(" Y |");
        }
        table.append("\n| VARCHAR |");
        for (int column = 0; column < 11; column++) {
            table.append(" - |");
        }

        String html = ChunkBodyRenderer.render(table.toString(), ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<td>CHAR</td>");
        assertThat(html).doesNotContain("table-block");
    }

    @Test
    void fallsBackForSingleCharacterGrid() {
        String text = "a  b  c  d  e  f  g  h  i  j  k  l\n"
                + "m  n  o  p  q  r  s  t  u  v  w  x";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).startsWith("<pre class=\"table-block\">");
        assertThat(html).doesNotContain("data-table");
    }

    @Test
    void fallsBackForOverlongCell() {
        String text = "Name    Value    Status\n"
                + "A".repeat(400) + "    1    OK\n"
                + "Beta    2    OK";

        String html = ChunkBodyRenderer.render(text, ChunkKind.TABLE);

        assertThat(html).startsWith("<pre class=\"table-block\">");
        assertThat(html).doesNotContain("data-table");
    }

    @Test
    void rendersMarkdownTableWithEmptyTrailingColumns() {
        String table = "| SESSIONS options | APPC possible values | IPCONN equivalent value |  |  |\n"
                + "| --- | --- | --- |  |  |\n"
                + "| AUTOCONNECT | NO | YES | ALL |  |";

        String html = ChunkBodyRenderer.render(table, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<td>AUTOCONNECT</td>");
        assertThat(html).doesNotContain("table-block");
    }

    @Test
    void rendersMarkdownTableAsADataTable() {
        String table = "| Name | Value |\n"
                + "| --- | --- |\n"
                + "| A | 1 |\n"
                + "| B | 2 |";

        String html = ChunkBodyRenderer.render(table, ChunkKind.TABLE);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>", "<th>Value</th>");
        assertThat(html).contains("<td>A</td>", "<td>1</td>");
        assertThat(html).contains("<td>B</td>", "<td>2</td>");
        assertThat(html).doesNotContain("table-block");
    }

    @Test
    void rendersListChunkAsChunkListAndEscapesItems() {
        String list = "- one\n"
                + "- two <script>\n"
                + "1. three";

        String html = ChunkBodyRenderer.render(list, ChunkKind.LIST);

        assertThat(html).contains("<ul class=\"chunk-list\">");
        assertThat(html).contains("<li>one</li>");
        assertThat(html).contains("<li>two &lt;script&gt;</li>");
        assertThat(html).contains("<li>three</li>");
        assertThat(html).doesNotContain("<script>");
    }

    @Test
    void rendersProseParagraphFollowedByABulletBlock() {
        String text = "Intro line.\n\n"
                + "- one\n"
                + "- two";

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE);

        assertThat(html).contains("<p class=\"prose\">Intro line.</p>");
        assertThat(html).contains("<ul class=\"chunk-list\">");
        assertThat(html).contains("<li>one</li>");
        assertThat(html).contains("<li>two</li>");
    }

    @Test
    void keepsProseBeforeAndAfterAnEmbeddedMarkdownTable() {
        String text = "Before the table.\n"
                + "| A | B |\n"
                + "| --- | --- |\n"
                + "| 1 | 2 |\n"
                + "After the table.";

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE);

        assertThat(html).contains("<p class=\"prose\">Before the table.</p>");
        assertThat(html).contains("<p class=\"prose\">After the table.</p>");
        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>A</th>", "<th>B</th>");
        assertThat(html).containsSubsequence("Before the table.",
                "<table class=\"data-table\">", "After the table.");
    }

    @Test
    void rendersIndentedProseBlockAsSourceCode() {
        String text = "    line one\n"
                + "    line two\n"
                + "    line three";

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE);

        assertThat(html).isEqualTo("<pre class=\"code-block source-code\"><code>"
                + "    line one\n    line two\n    line three"
                + "</code></pre>\n");
    }

    @Test
    void doesNotEmitEmptyParagraphAroundATableAtChunkEdges() {
        String atStart = "| A | B |\n| --- | --- |\n| 1 | 2 |";
        String atEnd = "Before.\n| A | B |\n| --- | --- |\n| 1 | 2 |";

        assertThat(ChunkBodyRenderer.render(atStart, ChunkKind.PROSE))
                .doesNotContain("<p class=\"prose\"></p>")
                .contains("<table class=\"data-table\">");
        assertThat(ChunkBodyRenderer.render(atEnd, ChunkKind.PROSE))
                .doesNotContain("<p class=\"prose\"></p>")
                .contains("<p class=\"prose\">Before.</p>");
    }

    @Test
    void treatsABulletDirectlyAfterProseAsAList() {
        String text = "Intro without blank.\n- one\n- two";

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE);

        assertThat(html).contains("<p class=\"prose\">Intro without blank.</p>");
        assertThat(html).contains("<ul class=\"chunk-list\">");
        assertThat(html).contains("<li>one</li>", "<li>two</li>");
    }

    @Test
    void handlesNullKindAndCrlfInput() {
        assertThat(ChunkBodyRenderer.render("a\r\nb", null))
                .contains("a\nb");
        assertThat(ChunkBodyRenderer.render(null, ChunkKind.PROSE)).isEmpty();
    }

    @Test
    void fallsBackToPreForATooWideMarkdownTable() {
        String header = "| " + "h |".repeat(80);
        String separator = "| " + "--- |".repeat(80);
        String row = "| " + "x |".repeat(80);
        String table = header + "\n" + separator + "\n" + row;

        String html = ChunkBodyRenderer.render(table, ChunkKind.TABLE);

        assertThat(html).startsWith("<pre class=\"table-block\">");
        assertThat(html).doesNotContain("<table class=\"data-table\">");
    }

    @Test
    void rendersBoldItalicAndMonospacedSpansWithEscaping() {
        String text = "Use <b>ALTER</b> with COMMIT and care.";
        List<InlineSpan> spans = List.of(
                InlineSpan.plain("Use "),
                new InlineSpan("<b>ALTER</b>", true, false, false),
                InlineSpan.plain(" with "),
                new InlineSpan("COMMIT", false, false, true),
                InlineSpan.plain(" and "),
                new InlineSpan("care", false, true, false),
                InlineSpan.plain("."));

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE, spans);

        assertThat(html).contains("<p class=\"prose\">Use <strong>&lt;b&gt;ALTER&lt;/b&gt;</strong>"
                + " with <code>COMMIT</code> and <em>care</em>.</p>");
        assertThat(html).doesNotContain("<b>");
    }

    @Test
    void rendersCaptionParagraphAsCaptionDiv() {
        String text = "Figure 4. Control flow of the bind process.";

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE,
                List.of(InlineSpan.plain(text)), true);

        assertThat(html).isEqualTo("<div class=\"caption\">"
                + "Figure 4. Control flow of the bind process.</div>\n");
    }

    @Test
    void keepsLegacyRenderingWhenThereAreNoSpans() {
        String text = "A plain paragraph with <angle> brackets.";

        String legacy = ChunkBodyRenderer.render(text, ChunkKind.PROSE);
        String emptySpans = ChunkBodyRenderer.render(text, ChunkKind.PROSE, List.of());
        String mismatched = ChunkBodyRenderer.render(text, ChunkKind.PROSE,
                List.of(new InlineSpan("different text", true, false, false)));

        assertThat(emptySpans).isEqualTo(legacy);
        assertThat(mismatched).isEqualTo(legacy);
        assertThat(legacy).contains("&lt;angle&gt;");
    }

    @Test
    void rendersCobolStyleMonospacedLinesAsCodeBlockEvenWithTwoSpaceIndent() {
        String text = "  DATA DIVISION.\n"
                + "  PROCEDURE DIVISION.\n"
                + "      DISPLAY \"HI\".";
        List<InlineSpan> spans = List.of(new InlineSpan(text, false, false, true));

        String html = ChunkBodyRenderer.render(text, ChunkKind.PROSE, spans);

        assertThat(html).contains("<pre class=\"code-block source-code\"><code>");
        assertThat(html).contains("  DATA DIVISION.\n"
                + "  PROCEDURE DIVISION.\n"
                + "      DISPLAY &quot;HI&quot;.");
        assertThat(html).doesNotContain("<p class=\"prose\">");
    }

    @Test
    void keepsCobolSyntaxDiagramRowsOutOfFlowingProse() {
        String syntax = "COMPUTE        identifier-1 = arithmetic-expression\n"
                + "ROUNDED                EQUAL\n"
                + "SIZE ERROR    imperative-statement-1\n"
                + "ON\n"
                + "NOT                   SIZE ERROR     imperative-statement-2\n"
                + "ON\n"
                + "END-COMPUTE";

        String html = ChunkBodyRenderer.render(syntax, ChunkKind.PROSE);

        assertThat(html).contains("<pre class=\"code-block syntax-block\"><code>");
        assertThat(html).contains("COMPUTE        identifier-1 = arithmetic-expression\n"
                + "ROUNDED                EQUAL\n"
                + "SIZE ERROR    imperative-statement-1\n"
                + "ON\n"
                + "NOT                   SIZE ERROR     imperative-statement-2\n"
                + "ON\n"
                + "END-COMPUTE");
        assertThat(html).doesNotContain("<p class=\"prose\">");
    }
}
