package io.github.dkruempe.kb.ingest.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChangedDocument;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.IngestOutcome;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.UnchangedDocument;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.NotModifiedException;
import io.github.dkruempe.kb.ingest.connector.SourceConnector;
import io.github.dkruempe.kb.ingest.connector.TransientConnectorException;
import io.github.dkruempe.kb.ingest.diagram.DiagramPdfFixture;
import io.github.dkruempe.kb.ingest.diagram.PdfDiagramExtractor;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.parse.DocumentParser;
import io.github.dkruempe.kb.ingest.parse.MarkdownParser;
import io.github.dkruempe.kb.ingest.parse.ParserRegistry;
import io.github.dkruempe.kb.ingest.present.AsciiDocPresentationRenderer;
import io.github.dkruempe.kb.ingest.present.PdfImageExtractor;
import io.github.dkruempe.kb.ingest.present.SourceAssetService;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import io.github.dkruempe.kb.util.Hashes;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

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
    void stubMarkdownWithoutContentIsChangedWithZeroChunks() throws Exception {
        FakeConnector connector = new FakeConnector();
        String stub = """
                ---
                description: Stub integration
                ---

                {% include integrations/config_flow.md %}
                """;
        connector.result = new RawDocument(stub.getBytes(), "text/markdown", "file:///a.md",
                null, null, null);
        when(blobs.store(any(), any())).thenReturn("raw/stub");
        DocumentIngestProcessor processor = markdownProcessor(connector);

        IngestOutcome outcome = processor.process(document("oldhash"));

        assertThat(outcome).isInstanceOf(ChangedDocument.class);
        ChangedDocument changed = (ChangedDocument) outcome;
        assertThat(changed.chunks()).isEmpty();
        assertThat(changed.normDoc().sections()).isEmpty();
        assertThat(changed.contentHash())
                .isEqualTo(Hashes.sha256Hex(stub.getBytes()));
        verify(blobs).store(any(), any());
    }

    @Test
    void firstTimeBlankMarkdownDocumentStoresTheHashWithZeroChunks() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument("".getBytes(), "text/markdown", "file:///a.md",
                null, null, null);
        when(blobs.store(any(), any())).thenReturn("raw/empty");
        DocumentIngestProcessor processor = markdownProcessor(connector);

        IngestOutcome outcome = processor.process(document(null));

        assertThat(outcome).isInstanceOf(ChangedDocument.class);
        ChangedDocument changed = (ChangedDocument) outcome;
        assertThat(changed.chunks()).isEmpty();
        assertThat(changed.contentHash()).isEqualTo(Hashes.sha256Hex("".getBytes()));
    }

    @Test
    void stubMarkdownWithFrontMatterTitleIsIngestedAsTitleOnlyChunk() throws Exception {
        FakeConnector connector = new FakeConnector();
        String stub = """
                ---
                title: Demo Integration
                ---

                {% include integrations/config_flow.md %}
                """;
        connector.result = new RawDocument(stub.getBytes(), "text/markdown", "file:///a.md",
                null, null, null);
        DocumentIngestProcessor processor = markdownProcessor(connector);

        IngestOutcome outcome = processor.process(document("oldhash"));

        assertThat(outcome).isInstanceOf(ChangedDocument.class);
        ChangedDocument changed = (ChangedDocument) outcome;
        assertThat(changed.chunks()).singleElement().satisfies(chunk -> {
            assertThat(chunk.text()).isEqualTo("Demo Integration");
            assertThat(chunk.sectionOrdinal()).isZero();
        });
        verify(blobs).store(any(), any());
    }

    @Test
    void pdfIngestCarriesThePageCountAndTheResolvedOutline() throws Exception {
        FakeConnector connector = new FakeConnector();
        byte[] pdf = pdfWithOutline(false);
        connector.result = new RawDocument(pdf, "application/pdf", "file:///a.pdf",
                null, null, null);
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        ConnectorRegistry connectors = new ConnectorRegistry(List.of(connector));
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                connectors,
                new ParserRegistry(List.of(
                        new io.github.dkruempe.kb.ingest.parse.PdfDocumentParser())),
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()));
        when(blobs.store(any(), any())).thenReturn("raw/pdf");

        IngestOutcome outcome = processor.process(pdfDocument());

        assertThat(outcome).isInstanceOf(ChangedDocument.class);
        ChangedDocument changed = (ChangedDocument) outcome;
        assertThat(changed.pageInfo()).isNotNull();
        assertThat(changed.pageInfo().pageCount()).isEqualTo(2);
        assertThat(changed.pageInfo().outline()).singleElement().satisfies(entry -> {
            assertThat(entry.title()).isEqualTo("Chapter 1");
            assertThat(entry.level()).isEqualTo(1);
            assertThat(entry.page()).isEqualTo(1);
        });
    }

    @Test
    void aBrokenOutlineStillPersistsThePageCount() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument(pdfWithOutline(true), "application/pdf",
                "file:///a.pdf", null, null, null);
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        ConnectorRegistry connectors = new ConnectorRegistry(List.of(connector));
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                connectors,
                new ParserRegistry(List.of(
                        new io.github.dkruempe.kb.ingest.parse.PdfDocumentParser())),
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()));
        when(blobs.store(any(), any())).thenReturn("raw/pdf");

        ChangedDocument changed = (ChangedDocument) processor.process(pdfDocument());

        assertThat(changed.pageInfo()).isNotNull();
        assertThat(changed.pageInfo().pageCount()).isEqualTo(2);
        assertThat(changed.pageInfo().outline()).isEmpty();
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
            assertThat(chunk.presentation())
                    .contains("<div class=\"chunk-meta\">")
                    .contains("<span class=\"meta-product\">cics 6.1</span>");
        });
    }

    @Test
    void pdfIngestStoresExtractedFigureAssetsNextToTheChunks() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument(pdfWithImage(), "application/pdf", "file:///a.pdf",
                null, null, null);
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(normDoc());
        when(blobs.store(any(), any())).thenReturn("raw/x");
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                new ConnectorRegistry(List.of(connector)), parsers,
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()),
                null, new AsciiDocPresentationRenderer(),
                new PdfImageExtractor(blobs));

        ChangedDocument changed = (ChangedDocument) processor.process(document("oldhash"));

        assertThat(changed.assets()).singleElement().satisfies(asset -> {
            assertThat(asset.docId()).isEqualTo(1L);
            assertThat(asset.logicalPath()).isEqualTo("pdf/page-1/image-0.png");
            assertThat(asset.mime()).isEqualTo("image/png");
        });
        assertThat(changed.chunks()).extracting(chunk -> chunk.text())
                .containsExactly("Hello world.");
    }

    @Test
    void pdfImageFailureSkipsTheGalleryWithoutFailingIngest() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument("%PDF-1.7".getBytes(), "application/pdf",
                "file:///a.pdf", null, null, null);
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(normDoc());
        when(blobs.store(any(), any())).thenReturn("raw/x");
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        PdfImageExtractor pdfImages = mock(PdfImageExtractor.class);
        when(pdfImages.extract(anyLong(), any())).thenThrow(new IOException("broken image"));
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                new ConnectorRegistry(List.of(connector)), parsers,
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()),
                null, new AsciiDocPresentationRenderer(), pdfImages);

        ChangedDocument changed = (ChangedDocument) processor.process(document("oldhash"));

        assertThat(changed.assets()).isEmpty();
        assertThat(changed.chunks()).isNotEmpty();
        assertThat(changed.contentHash()).isEqualTo(Hashes.sha256Hex("%PDF-1.7".getBytes()));
    }

    @Test
    void pdfIngestStoresOneDiagramAssetPerDiagramAndKeepsChunksUnchanged() throws Exception {
        byte[] pdfBytes = DiagramPdfFixture.twoPages();
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument(pdfBytes, "application/pdf",
                "file:///a.pdf", null, null, null);
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(normDoc());
        when(blobs.store(any(), any())).thenReturn("raw/x");
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                new ConnectorRegistry(List.of(connector)), parsers,
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()),
                null, new AsciiDocPresentationRenderer(), null,
                new PdfDiagramExtractor(blobs));

        ChangedDocument changed = (ChangedDocument) processor.process(document("oldhash"));

        assertThat(changed.assets()).extracting(asset -> asset.logicalPath())
                .containsExactly("pdf/diagram/page-1/0.png",
                        "pdf/diagram/page-2/0.png", "pdf/diagram/page-2/1.png");
        assertThat(changed.assets()).allSatisfy(asset ->
                assertThat(asset.mime()).isEqualTo("image/png"));
        assertThat(changed.chunks()).singleElement().satisfies(chunk -> {
            assertThat(chunk.text()).isEqualTo("Hello world.");
            assertThat(chunk.kind()).isEqualTo(ChunkKind.PROSE);
            assertThat(chunk.presentation()).doesNotContain("diagram-figure");
        });
        assertThat(changed.contentHash())
                .isEqualTo(Hashes.sha256Hex(pdfBytes));
    }

    @Test
    void pdfDiagramFailureSkipsTheAssetsWithoutFailingIngest() throws Exception {
        FakeConnector connector = new FakeConnector();
        connector.result = new RawDocument("%PDF-1.7".getBytes(), "application/pdf",
                "file:///a.pdf", null, null, null);
        DocumentParser parser = mock(DocumentParser.class);
        when(parsers.forDocument(any(), any())).thenReturn(parser);
        when(parser.parse(any(), any(), any())).thenReturn(normDoc());
        when(blobs.store(any(), any())).thenReturn("raw/x");
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        PdfDiagramExtractor diagrams = mock(PdfDiagramExtractor.class);
        when(diagrams.extract(anyLong(), any())).thenThrow(new IOException("broken diagram"));
        DocumentIngestProcessor processor = new DocumentIngestProcessor(sources, documents,
                new ConnectorRegistry(List.of(connector)), parsers,
                new StructureAwareChunker(null), blobs, new SourceConfigCodec(new ObjectMapper()),
                null, new AsciiDocPresentationRenderer(), null, diagrams);

        ChangedDocument changed = (ChangedDocument) processor.process(document("oldhash"));

        assertThat(changed.assets()).isEmpty();
        assertThat(changed.chunks()).isNotEmpty();
        assertThat(changed.contentHash()).isEqualTo(Hashes.sha256Hex("%PDF-1.7".getBytes()));
    }

    private static byte[] pdfWithImage() throws IOException {
        try (PDDocument document = new PDDocument()) {
            BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setColor(Color.RED);
                graphics.fillRect(0, 0, 64, 64);
            } finally {
                graphics.dispose();
            }
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            PDImageXObject xObject = PDImageXObject.createFromByteArray(document,
                    png.toByteArray(), "fig");
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(xObject, 50, 500, 200, 200);
            }
            ByteArrayOutputStream pdf = new ByteArrayOutputStream();
            document.save(pdf);
            return pdf.toByteArray();
        }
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

    private DocumentIngestProcessor markdownProcessor(SourceConnector connector) {
        when(sources.findById(1L)).thenReturn(Optional.of(new SourceRecord(1L,
                SourceKind.HTML_DIR, "fixture", "file:///", "TEST", "{}", true, null)));
        ConnectorRegistry connectors = new ConnectorRegistry(List.of(connector));
        return new DocumentIngestProcessor(sources, documents, connectors,
                new ParserRegistry(List.of(new MarkdownParser())), new StructureAwareChunker(null),
                blobs, new SourceConfigCodec(new ObjectMapper()));
    }

    private static NormDoc normDoc() {
        return new NormDoc("a.html", "file:///a.html", "a", "demo", null, "en", "TEST",
                "text/html", List.of(new NormSection(1, "Intro", null, null, null,
                        List.of(new NormBlock.Prose("Hello world.")))));
    }

    private static byte[] pdfWithOutline(boolean brokenDestination) throws IOException {
        try (PDDocument pdf = new PDDocument()) {
            org.apache.pdfbox.pdmodel.font.PDType1Font font =
                    new org.apache.pdfbox.pdmodel.font.PDType1Font(
                            org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA);
            List<PDPage> pages = new java.util.ArrayList<>();
            for (int index = 0; index < 2; index++) {
                PDPage page = new PDPage(PDRectangle.A4);
                pdf.addPage(page);
                pages.add(page);
                try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                    content.beginText();
                    content.setFont(font, 11);
                    content.newLineAtOffset(50, 760);
                    content.showText("Page " + (index + 1) + " contains enough text for the "
                            + "parser to treat this as a text page with real content. "
                            + "Alpha bravo charlie delta echo foxtrot golf hotel india.");
                    content.endText();
                }
            }
            org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline
                    .PDDocumentOutline outline =
                    new org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline
                            .PDDocumentOutline();
            pdf.getDocumentCatalog().setDocumentOutline(outline);
            org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem item =
                    new org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline
                            .PDOutlineItem();
            item.setTitle("Chapter 1");
            org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination
                    .PDPageFitDestination destination =
                    new org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination
                            .PDPageFitDestination();
            if (!brokenDestination) {
                destination.setPage(pages.get(0));
            }
            item.setDestination(destination);
            outline.addLast(item);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            pdf.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static DocumentRecord pdfDocument() {
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        return new DocumentRecord(1L, 1L, "a.pdf", "file:///a.pdf", "a", "demo", null, "en",
                "application/pdf", "TEST", "oldhash", null, null, "raw/a", 1L,
                DocumentStatus.PENDING, now, now);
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
        public io.github.dkruempe.kb.ingest.connector.Discovery discover(SourceRecord source) {
            return io.github.dkruempe.kb.ingest.connector.Discovery.complete(List.of());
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
