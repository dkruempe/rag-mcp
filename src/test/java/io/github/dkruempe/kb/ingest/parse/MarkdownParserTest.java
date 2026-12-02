package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

class MarkdownParserTest {

    private final MarkdownParser parser = new MarkdownParser();

    private static IngestCandidate candidate() {
        return new IngestCandidate("README.md", "file:///repo/README.md", "README",
                "demo", "1.0", "en", "text/markdown");
    }

    private NormDoc parse(String markdown) {
        return parser.parse(
                new RawDocument(markdown.getBytes(StandardCharsets.UTF_8), "text/markdown",
                        "file:///repo/README.md"),
                candidate(), SourceConfig.defaults());
    }

    private static List<String> blockTexts(NormDoc doc) {
        return doc.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .map(NormBlock::text)
                .toList();
    }

    @Test
    void rendersHeadingsCodeAndTables() {
        String markdown = """
                ---
                title: ignored front matter
                ---

                # Demo Manual

                Some **bold** introduction.

                ## Configuration

                ```java
                int answer = 42;
                ```

                | Key | Value |
                | --- | --- |
                | a | 1 |
                """;
        NormDoc doc = parser.parse(
                new RawDocument(markdown.getBytes(StandardCharsets.UTF_8), "text/markdown",
                        "file:///repo/README.md"),
                candidate(), SourceConfig.defaults());

        assertThat(doc.title()).isEqualTo("Demo Manual");
        assertThat(doc.sections()).hasSize(2);
        assertThat(doc.sections().get(0).heading()).isEqualTo("Demo Manual");
        assertThat(doc.sections().get(1).heading()).isEqualTo("Configuration");
        assertThat(doc.sections().get(1).blocks()).anyMatch(block -> block instanceof NormBlock.Code);
        assertThat(doc.sections().get(1).blocks()).anyMatch(block -> block instanceof NormBlock.Table
                && block.text().contains("| Key | Value |"));
    }

    @Test
    void usesFrontMatterTitleWhenBodyHasNoHeading() {
        String markdown = """
                ---
                title: "Home Assistant"
                ---

                Some introduction.
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Home Assistant");
        assertThat(doc.sections()).isNotEmpty();
        assertThat(doc.sections().get(0).heading()).isEqualTo("Home Assistant");
        assertThat(doc.sections().get(0).blocks())
                .anyMatch(block -> block.text().contains("Some introduction."));
    }

    @Test
    void bodyHeadingWinsOverFrontMatterTitle() {
        String markdown = """
                ---
                title: Ignored front matter
                ---

                # Real Title

                Body text.
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Real Title");
        assertThat(doc.sections().get(0).heading()).isEqualTo("Real Title");
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("Ignored front matter"));
    }

    @Test
    void stripsFrontMatterBlockThatEndsAtEof() {
        // Without a trailing newline after the closing delimiter the block still
        // ends at EOF. The title is the only content, so it becomes the H1 and
        // the raw front matter must not leak into the document.
        String markdown = """
                ---
                title: End Of File
                ---""";

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("End Of File");
        assertThat(doc.sections()).isNotEmpty();
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("title:"));
    }

    @Test
    void includeOnlyPageWithoutTitleIsAnEmptyDocument() {
        // Valid stub page: YAML front matter plus an include that the
        // preprocessor removes. There is no title and no body to index.
        String markdown = """
                ---
                description: Stub integration
                ---

                {% include integrations/config_flow.md %}
                """;

        assertThatThrownBy(() -> parse(markdown))
                .isInstanceOf(EmptyDocumentException.class)
                .hasMessageContaining("README.md");
    }

    @Test
    void emptyDocumentMessageDoesNotLeakTheRawUri() {
        String markdown = """
                ---
                description: Stub integration
                ---

                {% include integrations/config_flow.md %}
                """;
        RawDocument raw = new RawDocument(markdown.getBytes(StandardCharsets.UTF_8),
                "text/markdown", "https://user:token@example.com/doc.md?token=secret");

        assertThatThrownBy(() -> parser.parse(raw, null, SourceConfig.defaults()))
                .isInstanceOf(EmptyDocumentException.class)
                .hasMessageContaining("https://example.com/doc.md")
                .hasMessageNotContaining("token");
    }

    @Test
    void includeOnlyPageWithFrontMatterTitleKeepsTheTitleHeading() {
        String markdown = """
                ---
                title: Demo Integration
                ---

                {% include integrations/config_flow.md %}
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Demo Integration");
        assertThat(doc.sections()).singleElement().satisfies(section -> {
            assertThat(section.heading()).isEqualTo("Demo Integration");
            assertThat(section.blocks())
                    .anyMatch(block -> block.text().equals("Demo Integration"));
        });
    }

    @Test
    void redirectOnlyBodyWithFrontMatterTitleKeepsTheTitleSection() {
        // Home Assistant ships redirect stubs whose whole body is raw HTML:
        // no paragraph or heading survives the boilerplate removal in the
        // HTML parser, so the front-matter title is the only retrieval unit.
        String markdown = """
                ---
                title: Redirected Integration
                ---

                <link rel="canonical" href="https://www.home-assistant.io/integrations/real/" />
                <script>window.location.href = "/integrations/real/";</script>
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Redirected Integration");
        assertThat(doc.sections()).singleElement().satisfies(section -> {
            assertThat(section.heading()).isEqualTo("Redirected Integration");
            assertThat(section.blocks())
                    .anyMatch(block -> block.text().equals("Redirected Integration"));
        });
    }

    @Test
    void headingOnlyBodyWithFrontMatterTitleKeepsTheTitleSection() {
        // A lone heading plus a removed include renders as an H1 without any
        // following content; the HTML parser drops the empty section.
        String markdown = """
                ---
                title: Redirected Integration
                ---

                # Moved

                {% include integrations/redirect.md %}
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Redirected Integration");
        assertThat(doc.sections()).singleElement().satisfies(section -> {
            assertThat(section.heading()).isEqualTo("Redirected Integration");
            assertThat(section.blocks())
                    .anyMatch(block -> block.text().equals("Redirected Integration"));
        });
    }

    @Test
    void scriptOnlyBodyWithoutTitleIsAnEmptyDocument() {
        String markdown = """
                <script>window.location.href = "/integrations/real/";</script>
                """;

        assertThatThrownBy(() -> parse(markdown))
                .isInstanceOf(EmptyDocumentException.class)
                .hasMessageContaining("README.md");
    }

    @Test
    void frontMatterClosesOnlyOnAStandaloneDelimiter() {
        // "--- text" and "----" are content, not closing delimiters; the block
        // ends at the first standalone "---" line.
        String markdown = """
                ---
                title: Real Title
                --- text
                ----
                nested: still metadata
                ---

                Body text.
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Real Title");
        assertThat(doc.sections().get(0).heading()).isEqualTo("Real Title");
        assertThat(blockTexts(doc))
                .anyMatch(text -> text.contains("Body text."))
                .noneMatch(text -> text.contains("still metadata"));
    }

    @Test
    void onlyAColumnZeroTitleKeyCounts() {
        String markdown = """
                ---
                sidebar:
                  title: Nested Title
                title: Top Level
                ---

                Body text.
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Top Level");
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("Nested Title"));
    }

    @Test
    void stripsTrailingCommentBeforeUnquotingTitle() {
        String markdown = """
                ---
                title: "Foo" # note
                ---

                Body text.
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Foo");
    }

    @Test
    void hashInsideFenceDoesNotCountAsHeading() {
        String markdown = """
                ---
                title: Fenced Title
                ---

                ```bash
                # this is a comment
                ```

                Body text.
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Fenced Title");
        assertThat(doc.sections().get(0).heading()).isEqualTo("Fenced Title");
        assertThat(doc.sections().get(0).blocks())
                .filteredOn(block -> block instanceof NormBlock.Code)
                .anySatisfy(block -> assertThat(block.text()).contains("# this is a comment"));
    }

    @Test
    void removesLiquidTemplateTagsFromBlocks() {
        String markdown = """
                ---
                title: Liquid
                ---

                The {% term "Automation" %} uses triggers.

                {% note %}
                Check the {% icon "mdi:check" %} result.
                {% endnote %}

                {% include integrations/template.md %}
                """;

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Liquid");
        assertThat(blockTexts(doc))
                .noneMatch(text -> text.contains("{%") || text.contains("%}"))
                .anyMatch(text -> text.contains("Automation"));
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("integrations/template.md"));
    }

    @Test
    void crlfFrontMatterTitleBecomesTheHeading() {
        String markdown = "---\r\n"
                + "title: Windows Title\r\n"
                + "---\r\n"
                + "\r\n"
                + "Body text.\r\n";

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("Windows Title");
        assertThat(doc.sections().get(0).heading()).isEqualTo("Windows Title");
        assertThat(blockTexts(doc)).anyMatch(text -> text.contains("Body text."));
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("title:"));
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("\r"));
    }

    @Test
    void crlfAndLoneCarriageReturnBodiesKeepTheirStructure() {
        String markdown = "# CRLF Title\r\n"
                + "\r\n"
                + "Paragraph.\r\n"
                + "\r\n"
                + "```bash\r\n"
                + "echo hi\r\n"
                + "```\r"
                + "\r"
                + "Tail paragraph.\r";

        NormDoc doc = parse(markdown);

        assertThat(doc.title()).isEqualTo("CRLF Title");
        assertThat(doc.sections().get(0).heading()).isEqualTo("CRLF Title");
        assertThat(blockTexts(doc)).noneMatch(text -> text.contains("\r"));
        assertThat(blockTexts(doc)).anyMatch(text -> text.contains("echo hi"));
        assertThat(blockTexts(doc)).anyMatch(text -> text.contains("Tail paragraph."));
    }

    @Test
    void supportsMarkdownMimeAndExtensions() {
        assertThat(parser.supports("text/markdown", "x")).isTrue();
        assertThat(parser.supports(null, "docs/guide.md")).isTrue();
        assertThat(parser.supports(null, "docs/guide.markdown")).isTrue();
        assertThat(parser.supports("text/asciidoc", "guide.adoc")).isFalse();
    }
}
