package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.ingest.DocumentTypeRegistry;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.ObjectMapper;

class DocDirectoryConnectorTest {

    @TempDir
    Path tempDir;

    private final SourceConfigCodec configCodec = new SourceConfigCodec(new ObjectMapper());

    @Test
    void discoversEverySupportedTypeAndDerivesTheMimeType() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("docs"));
        Files.writeString(docs.resolve("page.html"), "<html><body>Page</body></html>");
        Files.writeString(docs.resolve("notes.md"), "# Notes\n");
        Files.writeString(docs.resolve("manual.adoc"), "= Manual\n");
        Files.writeString(docs.resolve("guide.pdf"), "%PDF-1.4");
        // Unsupported types stay out of the source.
        Files.writeString(docs.resolve("image.png"), "not a document");
        Files.writeString(docs.resolve("draft.docx"), "not a document");

        SourceRecord source = new SourceRecord(1L, SourceKind.DOC_DIR, "handbook",
                docs.toString(), "COMPANY_INTERNAL", "{}", true, null);

        List<IngestCandidate> candidates = new DocDirectoryConnector(configCodec)
                .discover(source).candidates();

        Map<String, String> mimeByFile = candidates.stream()
                .collect(Collectors.toMap(IngestCandidate::externalId,
                        IngestCandidate::mime));

        assertThat(mimeByFile).containsOnlyKeys("guide.pdf", "manual.adoc", "notes.md",
                "page.html");
        assertThat(mimeByFile)
                .containsEntry("page.html", "text/html")
                .containsEntry("notes.md", "text/markdown")
                .containsEntry("manual.adoc", "text/asciidoc")
                .containsEntry("guide.pdf", "application/pdf");
    }

    @Test
    void discoversConfiguredPlainTextExtensions() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("plain"));
        Files.writeString(docs.resolve("notes.txt"), "first paragraph\n\nsecond paragraph\n");
        Files.writeString(docs.resolve("server.log"), "2026-12-05 INFO started\n");

        KbProperties properties = new KbProperties();
        KbProperties.DocumentType type = new KbProperties.DocumentType();
        type.setExtensions(List.of(".txt", ".log"));
        type.setParser("plain-text");
        properties.getIngest().setDocumentTypes(List.of(type));

        SourceRecord source = new SourceRecord(1L, SourceKind.DOC_DIR, "plain",
                docs.toString(), "COMPANY_INTERNAL", "{}", true, null);

        List<IngestCandidate> candidates = new DocDirectoryConnector(
                configCodec, new DocumentTypeRegistry(properties)).discover(source).candidates();

        assertThat(candidates)
                .extracting(IngestCandidate::externalId)
                .containsExactlyInAnyOrder("notes.txt", "server.log");
        assertThat(candidates).allSatisfy(candidate ->
                assertThat(candidate.mime()).isEqualTo("text/plain"));
    }

    @Test
    void keepsTheConfigGlobsForMixedFolders() throws Exception {
        Path docs = Files.createDirectories(tempDir.resolve("filtered"));
        Files.writeString(docs.resolve("keep.md"), "# Keep\n");
        Files.writeString(docs.resolve("skip.md"), "# Skip\n");

        SourceRecord source = new SourceRecord(1L, SourceKind.DOC_DIR, "filtered",
                docs.toString(), "COMPANY_INTERNAL",
                "{\"excludeGlobs\":[\"skip.md\"]}", true, null);

        List<IngestCandidate> candidates = new DocDirectoryConnector(configCodec)
                .discover(source).candidates();

        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("keep.md");
    }
}
