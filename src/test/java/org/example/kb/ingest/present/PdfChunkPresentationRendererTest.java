package org.example.kb.ingest.present;

import static org.assertj.core.api.Assertions.assertThat;

import org.example.kb.domain.ChunkKind;
import org.example.kb.ingest.ChunkDraft;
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

    private static ChunkDraft chunk(String text, ChunkKind kind) {
        return new ChunkDraft(0, 0, text, 1, kind, "", 1, 1);
    }
}
