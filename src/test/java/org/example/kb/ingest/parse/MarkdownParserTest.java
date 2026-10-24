package org.example.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.example.kb.domain.norm.NormBlock;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

class MarkdownParserTest {

    private final MarkdownParser parser = new MarkdownParser();

    private static IngestCandidate candidate() {
        return new IngestCandidate("README.md", "file:///repo/README.md", "README",
                "demo", "1.0", "en", "text/markdown");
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
    void supportsMarkdownMimeAndExtensions() {
        assertThat(parser.supports("text/markdown", "x")).isTrue();
        assertThat(parser.supports(null, "docs/guide.md")).isTrue();
        assertThat(parser.supports(null, "docs/guide.markdown")).isTrue();
        assertThat(parser.supports("text/asciidoc", "guide.adoc")).isFalse();
    }
}
