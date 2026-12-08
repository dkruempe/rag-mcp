package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AsciiDocParserTest {

    private static final String SAMPLE = """
            = Spring Boot Reference
            :url-spring-framework-site: https://spring.io

            [[using.build-systems]]
            == Build Systems

            Choose {url-spring-framework-site}[Spring Framework] and xref:using/maven.adoc[Maven].
            NOTE: You can still override versions.

            === Maven

            [source,xml]
            ----
            <dependency>
              <groupId>io.github.dkruempe</groupId>
            </dependency>
            ----

            |===
            |Name |Value
            |A |1
            |===

            * one
            * two
            """;

    private final AsciiDocParser parser = new AsciiDocParser();

    @TempDir
    Path temp;

    @Test
    void resolvesLocalIncludesIntoNormalizedSections() throws Exception {
        Path partial = temp.resolve("partials/extra.adoc");
        Files.createDirectories(partial.getParent());
        Files.writeString(partial, "== Included section\n\nIncluded prose.\n");
        Path page = temp.resolve("page.adoc");
        Files.writeString(page, "= Page\n\ninclude::partials/extra.adoc[]\n");

        RawDocument raw = new RawDocument(Files.readAllBytes(page), "text/asciidoc",
                page.toUri().toString(), null, null, page, temp);
        NormDoc doc = parser.parse(raw, candidate(), config());

        assertThat(doc.sections()).extracting(NormSection::heading)
                .contains("Included section");
        assertThat(doc.sections()).flatExtracting(NormSection::blocks)
                .extracting(NormBlock::text)
                .anySatisfy(text -> assertThat(text).contains("Included prose."));
    }

    private static IngestCandidate candidate() {
        return new IngestCandidate("docs/index.adoc", "file:///repo/docs/index.adoc",
                "index", "spring-boot", "4.0", "en", "text/asciidoc");
    }

    private static SourceConfig config() {
        return new SourceConfig("spring-boot", "4.0", "en", null, null, null, true);
    }

    @Test
    void parsesTitlesSectionsMacrosCodeTablesAndLists() {
        NormDoc doc = parser.parse(
                new RawDocument(SAMPLE.getBytes(StandardCharsets.UTF_8), "text/asciidoc",
                        "file:///repo/docs/index.adoc"),
                candidate(), config());

        assertThat(doc.title()).isEqualTo("Spring Boot Reference");
        assertThat(doc.product()).isEqualTo("spring-boot");
        assertThat(doc.sections()).hasSize(2);

        NormSection build = doc.sections().get(0);
        assertThat(build.level()).isEqualTo(1);
        assertThat(build.heading()).isEqualTo("Build Systems");
        assertThat(build.anchor()).isEqualTo("using.build-systems");

        String prose = build.blocks().stream()
                .filter(NormBlock.Prose.class::isInstance)
                .map(NormBlock::text)
                .reduce("", (left, right) -> left + " " + right);
        assertThat(prose).contains("Spring Framework", "Maven", "NOTE: You can still override versions");
        assertThat(prose).doesNotContain("{url-spring-framework-site}", "xref:", "`");

        NormSection maven = doc.sections().get(1);
        assertThat(maven.level()).isEqualTo(2);
        assertThat(maven.heading()).isEqualTo("Maven");

        NormBlock.Code code = maven.blocks().stream()
                .filter(NormBlock.Code.class::isInstance)
                .map(NormBlock.Code.class::cast)
                .findFirst().orElseThrow();
        assertThat(code.language()).isEqualTo("xml");
        assertThat(code.text()).contains("<dependency>", "  <groupId>io.github.dkruempe</groupId>");

        NormBlock.Table table = maven.blocks().stream()
                .filter(NormBlock.Table.class::isInstance)
                .map(NormBlock.Table.class::cast)
                .findFirst().orElseThrow();
        assertThat(table.text()).contains("| Name | Value |", "| --- | --- |", "| A | 1 |");

        NormBlock.ListItems list = maven.blocks().stream()
                .filter(NormBlock.ListItems.class::isInstance)
                .map(NormBlock.ListItems.class::cast)
                .findFirst().orElseThrow();
        assertThat(list.items()).containsExactly("one", "two");
    }

    @Test
    void recordsOneBasedSourceLineRangesForProseCodeTableAndListBlocks() {
        NormDoc doc = parser.parse(
                new RawDocument(SAMPLE.getBytes(StandardCharsets.UTF_8), "text/asciidoc",
                        "file:///repo/docs/index.adoc"),
                candidate(), config());

        NormSection build = doc.sections().get(0);
        assertThat(build.blocks()).hasSameSizeAs(build.blockSources());
        assertThat(build.blockSources()).singleElement().satisfies(source -> {
            // Paragraph plus admonition are merged into one prose block.
            assertThat(source.lineFrom()).isEqualTo(7);
            assertThat(source.lineTo()).isEqualTo(8);
        });

        NormSection maven = doc.sections().get(1);
        assertThat(maven.blocks()).hasSameSizeAs(maven.blockSources());
        assertThat(maven.blockSources()).hasSize(3);

        NormSection.BlockSource code = maven.blockSources().get(0);
        // The range starts at the [source,xml] attribute and includes both fences.
        assertThat(code.lineFrom()).isEqualTo(12);
        assertThat(code.lineTo()).isEqualTo(17);

        NormSection.BlockSource table = maven.blockSources().get(1);
        assertThat(table.lineFrom()).isEqualTo(19);
        assertThat(table.lineTo()).isEqualTo(22);

        NormSection.BlockSource list = maven.blockSources().get(2);
        assertThat(list.lineFrom()).isEqualTo(24);
        assertThat(list.lineTo()).isEqualTo(25);
    }

    @Test
    void parsesCellPerLineTablesWithColumnCount() {
        String text = """
                = Demo
                == Table

                [cols="2,5"]
                |===
                | ID | Description
                | one
                | First row
                | two
                | Second row
                |===
                """;

        NormDoc doc = parser.parse(
                new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/asciidoc",
                        "file:///repo/docs/table.adoc"),
                candidate(), config());

        NormBlock.Table table = doc.sections().get(0).blocks().stream()
                .filter(NormBlock.Table.class::isInstance)
                .map(NormBlock.Table.class::cast)
                .findFirst().orElseThrow();
        assertThat(table.text()).isEqualTo("""
                | ID | Description |
                | --- | --- |
                | one | First row |
                | two | Second row |""");
    }

    @Test
    void infersColumnsFromFirstTableLine() {
        String text = """
                = Demo
                == Table

                |===
                | Tag | Description
                | exception
                | The simple class name of any exception.
                |===
                """;

        NormDoc doc = parser.parse(
                new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/asciidoc",
                        "file:///repo/docs/table.adoc"),
                candidate(), config());

        NormBlock.Table table = doc.sections().get(0).blocks().stream()
                .filter(NormBlock.Table.class::isInstance)
                .map(NormBlock.Table.class::cast)
                .findFirst().orElseThrow();
        assertThat(table.text()).isEqualTo("""
                | Tag | Description |
                | --- | --- |
                | exception | The simple class name of any exception. |""");
    }

    @Test
    void supportsAsciiDocMimeAndExtensions() {
        assertThat(parser.supports("text/asciidoc", "x")).isTrue();
        assertThat(parser.supports("text/asciidoc;charset=UTF-8", "x")).isTrue();
        assertThat(parser.supports(null, "docs/page.adoc")).isTrue();
        assertThat(parser.supports("text/markdown", "page.md")).isFalse();
    }

    @Test
    void keepsCodeIndentationAndIgnoresAttributeLines() {
        String text = """
                = Demo
                :toc:

                == Code
                [source,java]
                ----
                if (x) {
                    call();
                }
                ----
                """;
        NormDoc doc = parser.parse(
                new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/asciidoc", "file:///demo.adoc"),
                candidate(), config());
        NormBlock.Code code = doc.sections().get(0).blocks().stream()
                .filter(NormBlock.Code.class::isInstance)
                .map(NormBlock.Code.class::cast)
                .findFirst().orElseThrow();
        assertThat(code.text()).isEqualTo("if (x) {\n    call();\n}");
    }

    @Test
    void skipsAntoraIncludesAndUnknownDirectives() {
        String text = """
                = Demo

                == Intro

                include::partial$common.adoc[]

                include-code::MyController[]

                This paragraph survives.
                """;
        NormDoc doc = parser.parse(
                new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/asciidoc", "file:///demo.adoc"),
                candidate(), config());
        String all = doc.sections().get(0).blocks().stream()
                .map(NormBlock::text)
                .reduce("", (a, b) -> a + " " + b);
        assertThat(all).contains("This paragraph survives").doesNotContain("include::", "partial$");
    }

    @Test
    void multipleListsAreSeparated() {
        String text = """
                = Demo

                == Lists

                * a
                * b

                Text between.

                . first
                . second
                """;
        NormDoc doc = parser.parse(
                new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/asciidoc", "file:///demo.adoc"),
                candidate(), config());
        List<NormBlock> blocks = doc.sections().get(0).blocks();
        assertThat(blocks).filteredOn(NormBlock.ListItems.class::isInstance).hasSize(2);
        assertThat(blocks).filteredOn(NormBlock.Prose.class::isInstance)
                .anyMatch(block -> block.text().contains("Text between"));
    }
}
