package io.github.dkruempe.kb.ingest.present;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentAsset;
import org.junit.jupiter.api.Test;

class AsciiDocPresentationRendererTest {

    private final AsciiDocPresentationRenderer renderer = new AsciiDocPresentationRenderer();

    @Test
    void rendersFencedCodeWithLanguageAndPreservedIndentation() {
        String source = """
                [source,java]
                ----
                if (x) {
                    call();
                }
                ----""";

        String html = renderer.render(source, 1, 6, 1, Map.of());

        assertThat(html).contains(
                "<pre class=\"code-block source-code\"><code class=\"language-java\">"
                        + "if (x) {\n    call();\n}</code></pre>");
    }

    @Test
    void rendersNestedListsWithTheirSourceDepth() {
        String source = """
                * one
                ** two""";

        String html = renderer.render(source, 1, 2, 1, Map.of());

        assertThat(html).contains("<div class=\"source-list\">");
        assertThat(html).contains(
                "<div class=\"source-list-item\" data-source-depth=\"1\">"
                        + "<span class=\"source-list-marker\">*</span><span>one</span></div>");
        assertThat(html).contains(
                "<div class=\"source-list-item\" data-source-depth=\"2\">"
                        + "<span class=\"source-list-marker\">*</span><span>two</span></div>");
    }

    @Test
    void rendersAsciiDocTablesAsHtmlTables() {
        String source = """
                |===
                |Name |Value
                |A |1
                |===""";

        String html = renderer.render(source, 1, 4, 1, Map.of());

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>");
        assertThat(html).contains("<th>Value</th>");
        assertThat(html).contains("<td>A</td>");
        assertThat(html).contains("<td>1</td>");
    }

    @Test
    void rendersCapturedImageThroughTheAssetEndpoint() {
        String source = "image::pic.png[A picture]";
        DocumentAsset asset = new DocumentAsset(1, "pic.png", "ab/hash", "image/png", 128);

        String html = renderer.render(source, 1, 1, 1, Map.of("pic.png", asset));

        assertThat(html).contains("<figure class=\"source-figure\">");
        assertThat(html).contains("src=\"/document/1/asset?path=pic.png\"");
        assertThat(html).contains("alt=\"A picture\"");
        assertThat(html).contains("<figcaption>A picture</figcaption>");
    }

    @Test
    void normalizesQuotedAndQueryImageTargetsForTheAssetLookup() {
        DocumentAsset asset = new DocumentAsset(1, "pic.png", "ab/hash", "image/png", 128);

        assertThat(renderer.render("image::\"pic.png\"[A picture]", 1, 1, 1,
                Map.of("pic.png", asset))).contains("src=\"/document/1/asset?path=pic.png\"");
        assertThat(renderer.render("image::pic.png?raw=1[A picture]", 1, 1, 1,
                Map.of("pic.png", asset))).contains("src=\"/document/1/asset?path=pic.png\"");
    }

    @Test
    void fallsBackToTheLogicalPathWhenTheImageIsMissing() {
        String source = "image::pic.png[A picture]";

        String html = renderer.render(source, 1, 1, 1, Map.of());

        assertThat(html).contains("source-image-missing");
        assertThat(html).contains("Image: A picture");
        assertThat(html).contains("<code>pic.png</code>");
        assertThat(html).doesNotContain("<img ");
    }

    @Test
    void escapesHtmlFromTheSourceInsteadOfRenderingIt() {
        String source = "Use <script>alert('x')</script> now.";

        String html = renderer.render(source, 1, 1, 1, Map.of());

        assertThat(html).contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
    }

    @Test
    void neverTurnsJavascriptLinksIntoHrefs() {
        String source = "See link:javascript:alert(1)[click] now.";

        String html = renderer.render(source, 1, 1, 1, Map.of());

        assertThat(html).doesNotContain("href=\"javascript:");
        assertThat(html).contains("link:javascript:alert(1)[click]");
    }
}
