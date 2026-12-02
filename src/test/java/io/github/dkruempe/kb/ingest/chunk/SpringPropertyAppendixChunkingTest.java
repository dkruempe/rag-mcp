package io.github.dkruempe.kb.ingest.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.parse.AsciiDocParser;
import io.github.dkruempe.kb.ingest.parse.HtmlDocumentParser;
import org.junit.jupiter.api.Test;

/**
 * Chunking of the generated Spring Boot "Common Application Properties"
 * appendix: one table per area, thousands of keys. The page must not become a
 * single chunk and a key must never be separated from its description.
 */
class SpringPropertyAppendixChunkingTest {

    private static final String TITLE = "Common Application Properties";

    private static final Map<String, String> PROPERTIES = properties();

    private static Map<String, String> properties() {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("server.servlet.session.cookie-max-age",
                "Maximum age of the session cookie.");
        for (int i = 0; i < 10; i++) {
            properties.put("server.servlet.session.option-" + i,
                    "Controls option " + i + " of the servlet session configuration block.");
        }
        for (int i = 0; i < 10; i++) {
            properties.put("spring.datasource.hikari.option-" + i,
                    "Controls option " + i + " of the datasource pool configuration block.");
        }
        properties.put("spring.datasource.url", "JDBC URL of the database.");
        for (int i = 0; i < 10; i++) {
            properties.put("spring.kafka.consumer.option-" + i,
                    "Controls option " + i + " of the Kafka consumer configuration block.");
        }
        return java.util.Collections.unmodifiableMap(properties);
    }

    private static KbProperties properties(int chunkTokens) {
        KbProperties properties = new KbProperties();
        properties.getIngest().setChunkTokens(chunkTokens);
        return properties;
    }

    private static NormDoc parseHtml(String html) {
        return new HtmlDocumentParser().parse(
                new RawDocument(html.getBytes(StandardCharsets.UTF_8), "text/html",
                        "file:///docs/application-properties.html"),
                new IngestCandidate("application-properties.html",
                        "file:///docs/application-properties.html", "application-properties",
                        "spring-boot", "4.0", "en", "text/html"),
                new SourceConfig("spring-boot", "4.0", "en", null, null, null, true));
    }

    private static NormDoc parseAsciiDoc(String text) {
        return new AsciiDocParser().parse(
                new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/asciidoc",
                        "file:///docs/application-properties.adoc"),
                new IngestCandidate("application-properties.adoc",
                        "file:///docs/application-properties.adoc", "application-properties",
                        "spring-boot", "4.0", "en", "text/asciidoc"),
                new SourceConfig("spring-boot", "4.0", "en", null, null, null, true));
    }

    private static String htmlPage() {
        StringBuilder html = new StringBuilder("""
                <html><body>
                <h1>Common Application Properties</h1>
                <p>Various properties can be specified inside your application.properties file.</p>
                <h2>Server Properties</h2>
                <table>
                <tr><th>Name</th><th>Description</th><th>Default Value</th></tr>
                """);
        PROPERTIES.forEach((key, description) -> html.append("<tr><td>")
                .append(key)
                .append("</td><td>")
                .append(description)
                .append("</td><td>10</td></tr>\n"));
        html.append("</table>\n</body></html>\n");
        return html.toString();
    }

    private static String asciiDocPage() {
        StringBuilder text = new StringBuilder("""
                = Common Application Properties

                == Server Properties

                [cols="1,3,1"]
                |===
                | Name | Description | Default Value
                """);
        PROPERTIES.forEach((key, description) -> text.append("| ")
                .append(key)
                .append(" | ")
                .append(description)
                .append(" | 10\n"));
        text.append("|===\n");
        return text.toString();
    }

    @Test
    void splitsTheHtmlAppendixByPropertyFamily() {
        NormDoc doc = parseHtml(htmlPage());
        List<ChunkDraft> chunks = new StructureAwareChunker(properties(350)).chunk(doc);

        assertThat(doc.title()).isEqualTo(TITLE);
        List<ChunkDraft> tables = chunks.stream()
                .filter(chunk -> chunk.kind() == ChunkKind.TABLE)
                .toList();
        assertThat(tables).hasSize(3);
        assertThat(tables).allSatisfy(chunk -> {
            assertThat(chunk.text()).startsWith("| Name | Description | Default Value |");
            assertThat(chunk.headingPath()).isEqualTo(TITLE + " > Server Properties");
            assertThat(chunk.tokenCount()).isBetween(150, 350);
        });
        assertThat(tables.stream()
                .map(chunk -> PropertyTableSplitter.family(chunk.text().lines().toList().get(2)))
                .toList())
                .containsExactly("server.servlet", "spring.datasource", "spring.kafka");
        assertEveryKeyKeepsItsDescription(tables);
    }

    @Test
    void splitsTheAsciiDocAppendixByPropertyFamily() {
        NormDoc doc = parseAsciiDoc(asciiDocPage());
        List<ChunkDraft> chunks = new StructureAwareChunker(properties(350)).chunk(doc);

        assertThat(doc.title()).isEqualTo(TITLE);
        List<ChunkDraft> tables = chunks.stream()
                .filter(chunk -> chunk.kind() == ChunkKind.TABLE)
                .toList();
        assertThat(tables).hasSize(3);
        assertThat(tables).allSatisfy(chunk -> {
            assertThat(chunk.text()).startsWith("| Name | Description | Default Value |");
            assertThat(chunk.headingPath()).isEqualTo(TITLE + " > Server Properties");
            assertThat(chunk.tokenCount()).isLessThanOrEqualTo(350);
        });
        assertEveryKeyKeepsItsDescription(tables);
    }

    @Test
    void leavesIbmStyleTablesWhole() {
        StringBuilder markdown = new StringBuilder("| Name | Description | Default Value |\n");
        markdown.append("| --- | --- | --- |\n");
        PROPERTIES.forEach((key, description) -> markdown.append("| ")
                .append(key)
                .append(" | ")
                .append(description)
                .append(" | 10 |\n"));
        NormDoc doc = new NormDoc("doc-1", "https://example.test/doc", "Manual", "db2-luw",
                "11.5", "en", null, "text/html",
                List.of(new NormSection(1, "Table", null, null, null,
                        List.of(new NormBlock.Table(markdown.toString().strip())))));

        List<ChunkDraft> chunks = new StructureAwareChunker(properties(350)).chunk(doc);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.TABLE);
        assertThat(chunks.get(0).text()).contains("server.servlet.session.option-9",
                "spring.kafka.consumer.option-9");
    }

    private static void assertEveryKeyKeepsItsDescription(List<ChunkDraft> tables) {
        PROPERTIES.forEach((key, description) -> {
            List<ChunkDraft> hits = tables.stream()
                    .filter(chunk -> chunk.text().contains("| " + key + " | "))
                    .toList();
            assertThat(hits)
                    .as("exactly one chunk holds key %s", key)
                    .hasSize(1);
            assertThat(hits.get(0).text()).contains(description);
            assertThat(hits.get(0).text()).contains("| " + key + " | " + description + " | 10 |");
        });
    }
}
