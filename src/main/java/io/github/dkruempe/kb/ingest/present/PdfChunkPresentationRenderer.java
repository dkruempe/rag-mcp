package io.github.dkruempe.kb.ingest.present;

import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.present.ChunkBodyRenderer;
import org.springframework.web.util.HtmlUtils;

/**
 * Pre-renders the display fragment for a PDF chunk at ingest. PDF chunks do
 * not have source lines, but their {@code kind}, text and optional inline
 * spans still carry the layout structure: code keeps indentation, tables keep
 * columns, lists keep their item boundaries and bold/italic/monospace runs
 * become inline markup. Graphics stay in the existing page PDF viewer.
 *
 * <p>A compact metadata header shows the heading path, the chunk page range
 * and, when the document knows them, product and version. The header is
 * presentation only; retrieval still sees {@link ChunkDraft#text()}.</p>
 */
public final class PdfChunkPresentationRenderer {

    private PdfChunkPresentationRenderer() {
    }

    public static String render(ChunkDraft chunk) {
        return render(chunk, null, null);
    }

    public static String render(ChunkDraft chunk, String product, String version) {
        if (chunk == null || chunk.text() == null || chunk.text().isBlank()) {
            return "";
        }
        String body = ChunkBodyRenderer.render(chunk.text(), chunk.kind(), chunk.spans(), true);
        return metadata(chunk, product, version) + body;
    }

    /**
     * Compact, escaped header. It is omitted entirely when the chunk has no
     * usable metadata, so old or non-PDF chunks keep the previous fragment
     * shape.
     */
    private static String metadata(ChunkDraft chunk, String product, String version) {
        List<String> parts = new ArrayList<>(3);
        if (chunk.headingPath() != null && !chunk.headingPath().isBlank()) {
            parts.add("<span class=\"meta-heading\">"
                    + escape(chunk.headingPath().strip()) + "</span>");
        }
        String pages = pageLabel(chunk.pageFrom(), chunk.pageTo());
        if (!pages.isEmpty()) {
            parts.add("<span class=\"meta-pages\">" + escape(pages) + "</span>");
        }
        String productLabel = productLabel(product, version);
        if (!productLabel.isEmpty()) {
            parts.add("<span class=\"meta-product\">" + escape(productLabel) + "</span>");
        }
        if (parts.isEmpty()) {
            return "";
        }
        return "<div class=\"chunk-meta\">" + String.join(" ", parts) + "</div>\n";
    }

    private static String pageLabel(Integer pageFrom, Integer pageTo) {
        if (pageFrom == null) {
            return "";
        }
        int from = Math.max(1, pageFrom);
        int to = pageTo == null ? from : Math.max(from, pageTo);
        return from == to ? "p. " + from : "pp. " + from + "-" + to;
    }

    private static String productLabel(String product, String version) {
        String value = product == null ? "" : product.strip();
        String number = version == null ? "" : version.strip();
        if (value.isEmpty()) {
            return number;
        }
        return number.isEmpty() ? value : value + " " + number;
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }
}
