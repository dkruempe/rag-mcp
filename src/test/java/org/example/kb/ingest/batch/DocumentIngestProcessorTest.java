package org.example.kb.ingest.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.domain.norm.NormBlock;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.domain.norm.NormSection;
import org.example.kb.ingest.ChangedDocument;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.IngestOutcome;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.UnchangedDocument;
import org.example.kb.ingest.chunk.StructureAwareChunker;
import org.example.kb.ingest.connector.ConnectorRegistry;
import org.example.kb.ingest.connector.NotModifiedException;
import org.example.kb.ingest.connector.SourceConnector;
import org.example.kb.ingest.connector.TransientConnectorException;
import org.example.kb.ingest.fetch.BlobStore;
import org.example.kb.ingest.parse.DocumentParser;
import org.example.kb.ingest.parse.ParserRegistry;
import org.example.kb.ingest.present.AsciiDocPresentationRenderer;
import org.example.kb.ingest.present.SourceAssetService;
import org.example.kb.ingest.SourceConfigCodec;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SourceRepository;
import org.example.kb.util.Hashes;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class DocumentIngestProcessorTest {

    private final SourceRepository sources = mock(SourceRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final ParserRegistry parsers = mock(ParserRegistry.class);
    private final BlobStore blobs = mock(BlobStore.class);

    @Test
    void sameHashReturnsUnchangedWithoutParsing() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument("same".getBytes(), "text/html", "file:///a.html",
                "etag-1", "Wed, 21 Oct 2026 07:28:00 GMT");
        DocumentIngestProcessor processor = processor(connector);
        DocumentRecord document = document(Hashes.sha256Hex("same".getBytes()));

        IngestOutcome outcome = processor.process(document);

        assertThat(outcome).isInstanceOf(UnchangedDocument.class);
        assertThat(connector.previous).isSameAs(document);
        verifyNoInteractions(parsers);
    }

    @Test
    void notModifiedReturnsUnchangedWithoutParsing() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.failure = new NotModifiedException("304");
        DocumentIngestProcessor processor = processor(connector);

        IngestOutcome outcome = processor.process(document(Hashes.sha256Hex("same".getBytes())));

        assertThat(outcome).isInstanceOf(UnchangedDocument.class);
        verifyNoInteractions(parsers);
    }

    @Test
    void changedContentCarriesHttpValidators() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument("new".getBytes(), "text/html", "file:///a.html",
                "\"v2\"", "Thu, 22 Oct 2026 07:28:00 GMT");
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(normDoc());
        when(blobs.store(any(), any())).thenReturn("raw/x");
        DocumentIngestProcessor processor = processor(connector);

        IngestOutcome outcome = processor.process(document(Hashes.sha256Hex("old".getBytes())));

        assertThat(outcome).isInstanceOf(ChangedDocument.class);
        ChangedDocument changed = (ChangedDocument) outcome;
        assertThat(changed.etag()).isEqualTo("\"v2\"");
        assertThat(changed.lastModified()).isEqualTo("Thu, 22 Oct 2026 07:28:00 GMT");
        assertThat(changed.chunks()).isNotEmpty();
    }

    @Test
    void asciiDocIngestAttachesSourceLinesAndPresentation() throws Exception {
        FakeConnector connector = new FakeConnector();
        String source = "= Demo\nHello *world*.\n";
        connector.result = new RawDocument(source.getBytes(), "text/asciidoc",
                "file:///a.adoc", null, null, null);
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(new NormDoc("a.adoc",
                "file:///a.adoc", "Demo", "spring-boot", "4.0", "en", "TEST",
                "text/asciidoc", List.of(new NormSection(1, "Demo", null, null, null,
                        List.of(new NormBlock.Prose("Hello *world*.")), List.of(),
                        List.of(new NormSection.BlockSource(1, 2))))));
        when(blobs.store(any(), any())).thenReturn("raw/x");
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        SourceAssetService assets = mock(SourceAssetService.class);
        when(assets.capture(any(Long.class), any(), any())).thenReturn(Map.of());
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                new ConnectorRegistry(List.of(connector)), parsers,
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()),
                assets, new AsciiDocPresentationRenderer());

        ChangedDocument changed = (ChangedDocument) processor.process(document("oldhash"));

        assertThat(changed.chunks()).singleElement().satisfies(chunk -> {
            assertThat(chunk.sourceLineStart()).isEqualTo(1);
            assertThat(chunk.sourceLineEnd()).isEqualTo(2);
            assertThat(chunk.presentation()).contains("Hello <strong>world</strong>.");
        });
    }

    @Test
    void pdfIngestAttachesPresentationWithoutSourceLines() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument("%PDF-1.7".getBytes(),
                "application/pdf; charset=binary", "file:///a.pdf?download=1", null, null,
                null);
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(new NormDoc("a.pdf",
                "file:///a.pdf", "Demo", "cics", "6.1", "en", "TEST",
                "application/pdf", List.of(new NormSection(1, "Demo", null, null, null,
                        List.of(new NormBlock.Code("if (x) {\n    run();\n}", "java"))))));
        when(blobs.store(any(), any())).thenReturn("raw/x");
        DocumentIngestProcessor processor = processor(connector);

        ChangedDocument changed = (ChangedDocument) processor.process(document("oldhash"));

        assertThat(changed.chunks()).singleElement().satisfies(chunk -> {
            assertThat(chunk.kind()).isEqualTo(ChunkKind.CODE);
            assertThat(chunk.sourceLineStart()).isNull();
            assertThat(chunk.sourceLineEnd()).isNull();
            assertThat(chunk.presentation()).isNotBlank();
            assertThat(chunk.presentation())
                    .contains("<pre class=\"code-block\"><code>if (x) {\n    run();\n}");
        });
    }

    @Test
    void transientFailurePropagatesToBatchRetry() {
        FakeConnector connector = new FakeConnector();
        connector.failure = new TransientConnectorException("HTTP 503");
        DocumentIngestProcessor processor = processor(connector);

        assertThatThrownBy(() -> processor.process(document("oldhash")))
                .isInstanceOf(TransientConnectorException.class);
        verifyNoInteractions(parsers);
    }

    private DocumentIngestProcessor processor(SourceConnector connector) {
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        ConnectorRegistry connectors = new ConnectorRegistry(List.of(connector));
        return new DocumentIngestProcessor(sources, documents, connectors, parsers,
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()));
    }

    private static NormDoc normDoc() {
        return new NormDoc("a.html", "file:///a.html", "a", "demo", null, "en", "TEST",
                "text/html", List.of(new NormSection(1, "Intro", null, null, null,
                        List.of(new NormBlock.Prose("Hello world.")))));
    }

    private static DocumentRecord document(String contentHash) {
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        return new DocumentRecord(1L, 1L, "a.html", "file:///a.html", "a", "demo", null, "en",
                "text/html", "TEST", contentHash, "etag-old", "old-date", "raw/a", 1L,
                DocumentStatus.PENDING, now, now);
    }

    private static final class FakeConnector implements SourceConnector {

        private RawDocument result;
        private RuntimeException failure;
        private DocumentRecord previous;

        @Override
        public SourceKind kind() {
            return SourceKind.HTML_DIR;
        }

        @Override
        public org.example.kb.ingest.connector.Discovery discover(SourceRecord source) {
            return org.example.kb.ingest.connector.Discovery.complete(List.of());
        }

        @Override
        public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
            return result;
        }

        @Override
        public RawDocument fetch(SourceRecord source, IngestCandidate candidate,
                DocumentRecord previous) {
            this.previous = previous;
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }
}
