package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

class AbstractDirectoryConnectorTest {

    @TempDir
    Path tempDir;

    private final SourceConfigCodec configCodec = new SourceConfigCodec(new ObjectMapper());

    @Test
    void sidecarOverridesMetadataAndOtherFilesFallBack() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("html"));
        Files.writeString(docs.resolve("page.html"),
                "<html><body><main><h1>Page</h1></main></body></html>");
        Files.writeString(docs.resolve("page.html.meta.json"), """
                {"title":"Lock Table","product":"db2","version":"11.5","lang":"de",
                 "licenseTag":"INTERNAL","ignored":"value"}
                """);
        Files.writeString(docs.resolve("other.html"), "<html><body>Other</body></html>");

        SourceRecord source = source(SourceKind.HTML_DIR, docs,
                "{\"product\":\"fallback\",\"version\":\"1.0\"}");

        List<IngestCandidate> candidates = new HtmlDirectoryConnector(configCodec)
                .discover(source).candidates();

        assertThat(candidates).hasSize(2);
        IngestCandidate page = candidate(candidates, "page.html");
        assertThat(page.title()).isEqualTo("Lock Table");
        assertThat(page.product()).isEqualTo("db2");
        assertThat(page.productVersion()).isEqualTo("11.5");
        assertThat(page.lang()).isEqualTo("de");

        IngestCandidate other = candidate(candidates, "other.html");
        assertThat(other.title()).isEqualTo("other");
        assertThat(other.product()).isEqualTo("fallback");
        assertThat(other.productVersion()).isEqualTo("1.0");
        assertThat(other.lang()).isEqualTo("en");
    }

    @Test
    void invalidPdfSidecarKeepsDefaults() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("pdf"));
        Files.writeString(docs.resolve("manual.pdf"), "not a real pdf");
        Files.writeString(docs.resolve("manual.pdf.meta.json"), "{\"title\": }");

        SourceRecord source = source(SourceKind.PDF_DIR, docs, "{\"version\":\"2.0\"}");
        PdfDirectoryConnector connector = new PdfDirectoryConnector(configCodec);

        List<IngestCandidate> candidates = connector.discover(source).candidates();

        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).title()).isEqualTo("manual");
        assertThat(candidates.get(0).product()).isEqualTo("pdf-source");
        assertThat(candidates.get(0).productVersion()).isEqualTo("2.0");
        assertThat(candidates.get(0).uri()).startsWith("file:");

        // Second run must stay stable (and must not warn repeatedly internally).
        assertThat(connector.discover(source).candidates()).hasSize(1);
    }

    @Test
    void appliesIncludeAndExcludeGlobListsToFileNames() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("glob-dir"));
        Files.createDirectories(docs.resolve("nested"));
        Files.writeString(docs.resolve("page.html"), "<html><body>Page</body></html>");
        Files.writeString(docs.resolve("guide.htm"), "<html><body>Guide</body></html>");
        Files.writeString(docs.resolve("draft.html"), "<html><body>Draft</body></html>");
        Files.writeString(docs.resolve("nested/deep.html"), "<html><body>Deep</body></html>");

        SourceRecord source = source(SourceKind.HTML_DIR, docs,
                "{\"includeGlobs\":[\"page.*\",\"*.htm\"],\"excludeGlobs\":[\"draft.*\"]}");

        List<IngestCandidate> candidates = new HtmlDirectoryConnector(configCodec)
                .discover(source).candidates();

        // Directory globs stay filename-only: no glob can reach into "nested/".
        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("guide.htm", "page.html");
    }

    @Test
    void explicitFilterThatSelectsNothingReturnsPartialWithoutIdSweep() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("empty-filter"));
        Files.writeString(docs.resolve("page.html"), "<html><body>Page</body></html>");

        SourceRecord source = source(SourceKind.HTML_DIR, docs, "{\"excludeGlobs\":[\"*.html\"]}");

        Discovery discovery = new HtmlDirectoryConnector(configCodec).discover(source);

        assertThat(discovery.candidates()).isEmpty();
        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.allExternalIds()).isNull();
    }

    @Test
    void emptyDirectoryWithDefaultFiltersIsACompleteEmptyDiscovery() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("empty-default"));

        SourceRecord source = source(SourceKind.HTML_DIR, docs, "{}");

        Discovery discovery = new HtmlDirectoryConnector(configCodec).discover(source);

        assertThat(discovery.candidates()).isEmpty();
        assertThat(discovery.complete()).isTrue();
        assertThat(discovery.allExternalIds()).isEmpty();
    }

    @Test
    void invalidGlobIsAConnectorError() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("bad-glob"));
        Files.writeString(docs.resolve("page.html"), "<html><body>Page</body></html>");

        SourceRecord source = source(SourceKind.HTML_DIR, docs, "{\"includeGlobs\":[\"[\"]}");

        assertThatThrownBy(() -> new HtmlDirectoryConnector(configCodec).discover(source))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("invalid glob '['");
    }

    @Test
    void fetchRejectsCandidatesOutsideTheSourceRoot() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("safe"));
        Files.writeString(docs.resolve("page.html"), "<html><body>Safe</body></html>");
        Files.writeString(tempDir.resolve("secret.html"), "<html><body>Secret</body></html>");
        SourceRecord source = source(SourceKind.HTML_DIR, docs, "{}");
        HtmlDirectoryConnector connector = new HtmlDirectoryConnector(configCodec);

        IngestCandidate escaped = new IngestCandidate("../secret.html",
                "file:" + tempDir.resolve("secret.html"), "Secret", "safe", null, "en",
                "text/html");

        assertThatThrownBy(() -> connector.fetch(source, escaped))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("outside source root");
    }

    private static IngestCandidate candidate(List<IngestCandidate> candidates, String externalId) {
        return candidates.stream()
                .filter(candidate -> candidate.externalId().equals(externalId))
                .findFirst()
                .orElseThrow();
    }

    private static SourceRecord source(SourceKind kind, Path directory, String config) {
        return new SourceRecord(1L, kind, "pdf-source", directory.toString(), "TEST", config,
                true, null);
    }
}
