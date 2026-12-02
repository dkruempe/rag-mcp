package io.github.dkruempe.kb.ingest.present;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import org.junit.jupiter.api.Test;

class PdfChunkPresentationRendererTest {

    @Test
    void rendersCodeChunkWithPreservedIndentation() {
        ChunkDraft chunk = chunk("if (x) {\n    run();\n}", ChunkKind.CODE);

        String html = PdfChunkPresentationRenderer.render(chunk);

        assertThat(html).contains(
                "<pre class=\"code-block\"><code>if (x) {\n    run();\n}</code></pre>");
    }

    @Test
    void rendersTableChunkAsADataTable() {
        ChunkDraft chunk = chunk("| Name | Value |\n| --- | --- |\n| A | 1 |",
                ChunkKind.TABLE);

        String html = PdfChunkPresentationRenderer.render(chunk);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>", "<th>Value</th>");
        assertThat(html).contains("<td>A</td>", "<td>1</td>");
    }

    @Test
    void rendersListChunkAsAChunkList() {
        ChunkDraft chunk = chunk("- one\n- two", ChunkKind.LIST);

        String html = PdfChunkPresentationRenderer.render(chunk);

        assertThat(html).contains("<ul class=\"chunk-list\">");
        assertThat(html).contains("<li>one</li>", "<li>two</li>");
    }

    @Test
    void blankChunkReturnsAnEmptyFragment() {
        assertThat(PdfChunkPresentationRenderer.render(chunk(" \n\t ", ChunkKind.PROSE)))
                .isEmpty();
        assertThat(PdfChunkPresentationRenderer.render(null)).isEmpty();
    }

    @Test
    void rendersInlineSpansInTheChunkBody() {
        String text = "The ALTER statement needs COMMIT.";
        ChunkDraft chunk = new ChunkDraft(0, 0, text, 5, ChunkKind.PROSE, "", 1, 1,
                null, null, null, null, null,
                List.of(
                        InlineSpan.plain("The "),
                        new InlineSpan("ALTER", true, false, false),
                        InlineSpan.plain(" statement needs "),
                        new InlineSpan("COMMIT", false, false, true),
                        InlineSpan.plain(".")));

        String html = PdfChunkPresentationRenderer.render(chunk);

        assertThat(html).contains("<strong>ALTER</strong>");
        assertThat(html).contains("<code>COMMIT</code>");
    }

    @Test
    void rendersACompactMetadataHeader() {
        ChunkDraft chunk = new ChunkDraft(0, 0, "Body text.", 2, ChunkKind.PROSE,
                "Codes > -803", 1, 1, 12, 13, null, null, null);

        String html = PdfChunkPresentationRenderer.render(chunk, "Db2 z/OS", "12");

        assertThat(html).startsWith("<div class=\"chunk-meta\">");
        assertThat(html).contains("<span class=\"meta-heading\">Codes &gt; -803</span>");
        assertThat(html).contains("<span class=\"meta-pages\">pp. 12-13</span>");
        assertThat(html).contains("<span class=\"meta-product\">Db2 z/OS 12</span>");
        assertThat(html).contains("<p class=\"prose\">Body text.</p>");
    }

    @Test
    void omitsTheMetadataHeaderWhenNothingIsKnown() {
        String html = PdfChunkPresentationRenderer.render(chunk("Body text.", ChunkKind.PROSE));

        assertThat(html).doesNotContain("chunk-meta");
        assertThat(html).contains("<p class=\"prose\">Body text.</p>");
    }

    @Test
    void rendersCaptionsAsCaptionDivs() {
        ChunkDraft chunk = chunk("Figure 2. Package bind sequence.", ChunkKind.PROSE);

        String html = PdfChunkPresentationRenderer.render(chunk);

        assertThat(html).contains("<div class=\"caption\">Figure 2. Package bind sequence.</div>");
    }

    private static ChunkDraft chunk(String text, ChunkKind kind) {
        return new ChunkDraft(0, 0, text, 1, kind, "", 1, 1);
    }
}
