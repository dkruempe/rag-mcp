package io.github.dkruempe.kb.ingest.parse;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HtmlDocumentParserTest {

    private final HtmlDocumentParser parser = new HtmlDocumentParser();

    @Test
    void supportsHtmlMimeAndExtension() {
        assertThat(parser.supports("text/html", "https://example.test/page")).isTrue();
        assertThat(parser.supports("text/html; charset=utf-8", null)).isTrue();
        assertThat(parser.supports(null, "https://example.test/doc.html?x=1")).isTrue();
        assertThat(parser.supports(null, "https://example.test/doc.HTM")).isTrue();
        assertThat(parser.supports("application/pdf", "https://example.test/doc.pdf")).isFalse();
        assertThat(parser.supports(null, null)).isFalse();
    }

    @Test
    void usesFirstH1AsTitle() {
        NormDoc doc = parse("""
                <html><head><title>Browser Title</title></head><body>
                  <main id="content">
                    <h1 id="top">Real <em>Title</em></h1>
                    <p>Body text.</p>
                  </main>
                </body></html>
                """);

        assertThat(doc.title()).isEqualTo("Real Title");
        assertThat(doc.uri()).isEqualTo("https://example.test/doc.html");
        assertThat(doc.externalId()).isEqualTo("ext-1");
        assertThat(doc.mime()).isEqualTo("text/html");
        assertThat(doc.sections()).hasSize(1);
        assertThat(doc.sections().get(0).heading()).isEqualTo("Real Title");
        assertThat(doc.sections().get(0).anchor()).isEqualTo("top");
    }

    @Test
    void fallsBackToDocumentTitleAndKeepsUnheadedContent() {
        NormDoc doc = parse("""
                <html><head><title>Document Title</title></head><body>
                  <main>
                    <p>Just prose, no headings at all.</p>
                  </main>
                </body></html>
                """);

        assertThat(doc.title()).isEqualTo("Document Title");
        assertThat(doc.sections()).hasSize(1);

        NormSection section = doc.sections().get(0);
        assertThat(section.level()).isEqualTo(1);
        assertThat(section.heading()).isEqualTo("Document Title");
        assertThat(section.blocks()).containsExactly(new NormBlock.Prose("Just prose, no headings at all."));
    }

    @Test
    void fallsBackToCandidateTitleWhenDocumentHasNoTitle() {
        NormDoc doc = parse("""
                <html><body><main><p>Only paragraph.</p></main></body></html>
                """);

        assertThat(doc.title()).isEqualTo("Candidate Title");
    }

    @Test
    void buildsHeadingHierarchyWithAnchorsAndNoDuplicateBlocks() {
        NormDoc doc = parse("""
                <html><body><main>
                  <h1 id="one">One</h1>
                  <p>First paragraph.</p>
                  <div><p>Nested paragraph.</p></div>
                  <h2 id="two">Two</h2>
                  <p>Second paragraph.</p>
                  <h3>Three</h3>
                  <p>Third paragraph.</p>
                  <blockquote>Quoted text.</blockquote>
                  <h2>Empty heading</h2>
                  <h2 id="four">Four</h2>
                  <p>Fourth paragraph.</p>
                </main></body></html>
                """);

        assertThat(doc.sections())
                .extracting(NormSection::level, NormSection::heading, NormSection::anchor)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1, "One", "one"),
                        org.assertj.core.groups.Tuple.tuple(2, "Two", "two"),
                        org.assertj.core.groups.Tuple.tuple(3, "Three", null),
                        org.assertj.core.groups.Tuple.tuple(2, "Four", "four"));

        assertThat(doc.sections().get(0).blocks()).containsExactly(
                new NormBlock.Prose("First paragraph."),
                new NormBlock.Prose("Nested paragraph."));
        assertThat(doc.sections().get(1).blocks()).containsExactly(
                new NormBlock.Prose("Second paragraph."));
        assertThat(doc.sections().get(2).blocks()).containsExactly(
                new NormBlock.Prose("Third paragraph."),
                new NormBlock.Prose("Quoted text."));
    }

    @Test
    void codeBlockPreservesIndentationAndLanguage() {
        String html = "<html><body><main><h1>Code</h1>"
                + "<pre class=\"language-java\"><code>class A {\n"
                + "    void m() {\n"
                + "        System.out.println(\"hi\");\n"
                + "    }\n"
                + "}</code></pre></main></body></html>";

        NormDoc doc = parse(html);

        List<NormBlock> blocks = doc.sections().get(0).blocks();
        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0)).isInstanceOf(NormBlock.Code.class);

        NormBlock.Code code = (NormBlock.Code) blocks.get(0);
        assertThat(code.language()).isEqualTo("java");
        assertThat(code.text()).startsWith("class A {");
        assertThat(code.text()).contains("\n    void m() {");
        assertThat(code.text()).contains("\n        System.out.println(\"hi\");");
    }

    @Test
    void rendersTableAsGithubMarkdown() {
        NormDoc doc = parse("""
                <html><body><main>
                  <h1>Table</h1>
                  <table>
                    <thead><tr><th>Name</th><th>Value</th></tr></thead>
                    <tbody>
                      <tr><td>a</td><td>b|c</td></tr>
                      <tr><td colspan="2">wide</td></tr>
                      <tr><td></td><td></td></tr>
                    </tbody>
                  </table>
                </main></body></html>
                """);

        List<NormBlock> blocks = doc.sections().get(0).blocks();
        assertThat(blocks).containsExactly(new NormBlock.Table("""
                | Name | Value |
                | --- | --- |
                | a | b\\|c |
                | wide |  |"""));
    }

    @Test
    void flattensListsIntoItems() {
        NormDoc doc = parse("""
                <html><body><main>
                  <h1>List</h1>
                  <ul>
                    <li>one</li>
                    <li>two
                      <ul><li>nested</li></ul>
                    </li>
                  </ul>
                  <ol><li>step</li></ol>
                </main></body></html>
                """);

        List<NormBlock> blocks = doc.sections().get(0).blocks();
        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(0)).isEqualTo(new NormBlock.ListItems(List.of("one", "two nested")));
        assertThat(blocks.get(1)).isEqualTo(new NormBlock.ListItems(List.of("step")));
    }

    @Test
    void removesBoilerplateBeforeParsing() {
        NormDoc doc = parse("""
                <html><body>
                  <nav>Navigation links</nav>
                  <header>Site header</header>
                  <aside>Sidebar</aside>
                  <div class="toc">Table of contents</div>
                  <main>
                    <h1>Kept heading</h1>
                    <p>Kept paragraph.</p>
                    <div class="feedback">Was this helpful?</div>
                    <script>var hidden = "script";</script>
                  </main>
                  <footer>Site footer</footer>
                </body></html>
                """);

        String allText = allText(doc);
        assertThat(allText)
                .contains("Kept paragraph.")
                .doesNotContain("Navigation links")
                .doesNotContain("Site header")
                .doesNotContain("Sidebar")
                .doesNotContain("Table of contents")
                .doesNotContain("Was this helpful?")
                .doesNotContain("script");
    }

    @Test
    void honoursConfiguredMainSelector() {
        String html = """
                <html><body>
                  <div id="chosen"><h1>Chosen</h1><p>Chosen body.</p></div>
                  <div id="other"><p>Other body.</p></div>
                </body></html>
                """;
        SourceConfig config = new SourceConfig("conf-prod", "9.9", "fr", "#chosen", null, null, true);

        NormDoc doc = parser.parse(raw(html), candidate(), config);

        assertThat(doc.title()).isEqualTo("Chosen");
        assertThat(allText(doc)).contains("Chosen body.").doesNotContain("Other body.");
        assertThat(doc.product()).isEqualTo("conf-prod");
        assertThat(doc.productVersion()).isEqualTo("9.9");
        assertThat(doc.lang()).isEqualTo("fr");
    }

    @Test
    void throwsWhenNoContentRemains() {
        String html = """
                <html><body><nav>Only navigation</nav></body></html>
                """;

        assertThatThrownBy(() -> parse(html))
                .isInstanceOf(MalformedDocumentException.class)
                .hasMessageContaining("no extractable content");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private NormDoc parse(String html) {
        return parser.parse(raw(html), candidate(), SourceConfig.defaults());
    }

    private RawDocument raw(String html) {
        return new RawDocument(html.getBytes(StandardCharsets.UTF_8),
                "text/html", "https://example.test/doc.html");
    }

    private IngestCandidate candidate() {
        return new IngestCandidate("ext-1", "https://example.test/doc.html",
                "Candidate Title", "prod", "1.0", "de", "text/html");
    }

    private String allText(NormDoc doc) {
        return doc.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .map(NormBlock::text)
                .reduce("", (left, right) -> left.isEmpty() ? right : left + "\n" + right);
    }
}
