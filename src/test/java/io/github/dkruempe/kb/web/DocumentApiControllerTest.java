package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentOutlineEntry;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.DocumentService.ChunkFocus;
import io.github.dkruempe.kb.search.DocumentService.DocumentDetail;
import io.github.dkruempe.kb.search.DocumentService.SectionDetail;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.web.pdf.PdfPageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DocumentApiControllerTest {

    private DocumentRepository repository;
    private DocumentService documents;
    private PdfPageService pdfPages;
    private DocumentApiController controller;

    @BeforeEach
    void setUp() {
        repository = mock(DocumentRepository.class);
        documents = mock(DocumentService.class);
        pdfPages = mock(PdfPageService.class);
        controller = new DocumentApiController(documents, repository,
                mock(ChunkRepository.class), mock(DocumentAssetRepository.class),
                mock(BlobStore.class), pdfPages);
    }

    @Test
    void thePdfOutlineFallsBackToThePersistedBookmarks() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(1L)).thenReturn(new DocumentRepository.PageInfo(42,
                List.of(new DocumentOutlineEntry(0, 1, "Chapter 1", 3),
                        new DocumentOutlineEntry(1, 2, "Section 1.1", 4))));

        DocumentApiController.PdfOutlineView view = controller.pdfOutline(1L);

        assertThat(view.available()).isTrue();
        assertThat(view.pageCount()).isEqualTo(42);
        assertThat(view.entries()).hasSize(2);
        assertThat(view.entries().get(1).title()).isEqualTo("Section 1.1");
        assertThat(view.entries().get(1).page()).isEqualTo(4);
    }

    @Test
    void anOldDocumentWithoutPersistedStructureStillReportsUnavailable() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(anyLong())).thenReturn(DocumentRepository.PageInfo.EMPTY);

        DocumentApiController.PdfOutlineView view = controller.pdfOutline(1L);

        assertThat(view.available()).isFalse();
        assertThat(view.entries()).isEmpty();
    }

    @Test
    void persistedOutlineIsPreferredOverLivePdfParsing() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(1L)).thenReturn(new DocumentRepository.PageInfo(42,
                List.of(new DocumentOutlineEntry(0, 1, "Chapter 1", 3))));

        DocumentApiController.PdfOutlineView view = controller.pdfOutline(1L);

        assertThat(view.available()).isTrue();
        assertThat(view.entries()).hasSize(1);
        verify(pdfPages, never()).outline(1L);
    }

    @Test
    void aPdfWithoutBookmarksStaysAvailableWithoutLiveParsing() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(1L)).thenReturn(new DocumentRepository.PageInfo(5,
                List.of()));

        DocumentApiController.PdfOutlineView view = controller.pdfOutline(1L);

        assertThat(view.available()).isTrue();
        assertThat(view.pageCount()).isEqualTo(5);
        assertThat(view.entries()).isEmpty();
        verify(pdfPages, never()).outline(1L);
    }

    @Test
    void anOldDocumentFallsBackToLiveParsing() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(1L)).thenReturn(DocumentRepository.PageInfo.EMPTY);
        when(pdfPages.outline(1L)).thenReturn(new PdfPageService.Outline(7,
                List.of(new io.github.dkruempe.kb.ingest.parse.PdfOutlineParser.OutlineEntry(
                        1, "Chapter 1", 2))));

        DocumentApiController.PdfOutlineView view = controller.pdfOutline(1L);

        assertThat(view.available()).isTrue();
        assertThat(view.pageCount()).isEqualTo(7);
        assertThat(view.entries()).singleElement()
                .satisfies(entry -> assertThat(entry.page()).isEqualTo(2));
    }

    @Test
    void aBrokenPdfWithoutPersistedStructureIsUnavailable() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(1L)).thenReturn(DocumentRepository.PageInfo.EMPTY);
        when(pdfPages.outline(1L)).thenThrow(new PdfPageService.PdfPageNotFoundException());

        DocumentApiController.PdfOutlineView view = controller.pdfOutline(1L);

        assertThat(view.available()).isFalse();
        assertThat(view.entries()).isEmpty();
    }

    @Test
    void thePageCountPrefersThePersistedValue() {
        when(repository.findById(1L)).thenReturn(Optional.of(pdfDocument()));
        when(repository.findPageInfo(1L)).thenReturn(new DocumentRepository.PageInfo(1414,
                List.of()));

        DocumentApiController.PdfInfo info = controller.pdf(1L);

        assertThat(info.available()).isTrue();
        assertThat(info.pageCount()).isEqualTo(1414);
    }

    @Test
    void aResolvedChunkIsReportedAsFocused() {
        DocumentRecord document = pdfDocument();
        SectionDetail section = sectionDetail();
        ChunkRecord chunk = section.chunks().get(0);
        stubOutline(document, section);
        when(documents.getChunkFocus(1L, 101L, 2000))
                .thenReturn(Optional.of(new ChunkFocus(document, section, chunk)));

        DocumentApiController.DocumentView view = controller.document(1L, null, 101L, null, null);

        assertThat(view.focusFound()).isTrue();
        assertThat(view.selectedChunkId()).isEqualTo(101L);
        assertThat(view.requestedFocus()).isEqualTo("chunk:101");
        assertThat(view.selectedSection()).isEqualTo(1);
    }

    @Test
    void anUnknownChunkDoesNotRetainTheRequestedChunkId() {
        DocumentRecord document = pdfDocument();
        SectionDetail section = sectionDetail();
        stubOutline(document, section);
        when(documents.getChunkFocus(1L, 999L, 2000)).thenReturn(Optional.empty());

        DocumentApiController.DocumentView view = controller.document(1L, null, 999L, null, null);

        assertThat(view.focusFound()).isFalse();
        assertThat(view.selectedChunkId()).isNull();
        assertThat(view.requestedFocus()).isEqualTo("chunk:999");
        assertThat(view.sections()).containsExactly(section);
    }

    @Test
    void linesMatchingAChunkAreFocused() {
        DocumentRecord document = pdfDocument();
        SectionDetail section = sectionDetail();
        ChunkRecord chunk = section.chunks().get(0);
        stubOutline(document, section);
        when(documents.chunkForLines(1L, 10, 12)).thenReturn(Optional.of(chunk));
        when(documents.getChunkFocus(1L, 101L, 2000))
                .thenReturn(Optional.of(new ChunkFocus(document, section, chunk)));

        DocumentApiController.DocumentView view =
                controller.document(1L, null, null, "L10-L12", null);

        assertThat(view.focusFound()).isTrue();
        assertThat(view.selectedChunkId()).isEqualTo(101L);
        assertThat(view.requestedFocus()).isEqualTo("lines:L10-L12");
        assertThat(view.sections()).containsExactly(section);
    }

    @Test
    void linesMatchingOnlyASectionCountAsFocused() {
        DocumentRecord document = pdfDocument();
        SectionDetail section = sectionDetail();
        stubOutline(document, section);
        when(documents.chunkForLines(1L, 10, 12)).thenReturn(Optional.empty());
        when(documents.sectionForLines(1L, 10, 12)).thenReturn(Optional.of(1));
        when(documents.get(1L, 1, 2000))
                .thenReturn(Optional.of(new DocumentDetail(document, List.of(section))));

        DocumentApiController.DocumentView view =
                controller.document(1L, null, null, "L10-L12", null);

        assertThat(view.focusFound()).isTrue();
        assertThat(view.selectedChunkId()).isNull();
        assertThat(view.selectedSection()).isEqualTo(1);
        assertThat(view.requestedFocus()).isEqualTo("lines:L10-L12");
    }

    @Test
    void linesMatchingNothingReportNoFocusAndKeepTheDocument() {
        DocumentRecord document = pdfDocument();
        SectionDetail section = sectionDetail();
        stubOutline(document, section);
        when(documents.chunkForLines(1L, 90, 99)).thenReturn(Optional.empty());
        when(documents.sectionForLines(1L, 90, 99)).thenReturn(Optional.empty());

        DocumentApiController.DocumentView view =
                controller.document(1L, null, null, "L90-L99", null);

        assertThat(view.focusFound()).isFalse();
        assertThat(view.selectedChunkId()).isNull();
        assertThat(view.requestedFocus()).isEqualTo("lines:L90-L99");
        assertThat(view.sections()).containsExactly(section);
    }

    @Test
    void noFocusRequestIsExplicitlyNotFocused() {
        DocumentRecord document = pdfDocument();
        SectionDetail section = sectionDetail();
        stubOutline(document, section);

        DocumentApiController.DocumentView view = controller.document(1L, null, null, null, null);

        assertThat(view.focusFound()).isFalse();
        assertThat(view.selectedChunkId()).isNull();
        assertThat(view.requestedFocus()).isNull();
        assertThat(view.selectedSection()).isNull();
        assertThat(view.sections()).containsExactly(section);
    }

    private void stubOutline(DocumentRecord document, SectionDetail section) {
        when(repository.findPageInfo(1L)).thenReturn(DocumentRepository.PageInfo.EMPTY);
        when(documents.get(1L, null, 2000))
                .thenReturn(Optional.of(new DocumentDetail(document, List.of(section))));
    }

    private static SectionDetail sectionDetail() {
        SectionRecord section = new SectionRecord(10L, 1L, null, 1, 1, "Chapter 1", "ch1", 1, 2);
        ChunkRecord chunk = new ChunkRecord(101L, 1L, 10L, 1, "Cited body", 4, "chunk-hash",
                ChunkKind.PROSE, 10, 12, 3, 4, null, null, "<p>Cited body</p>");
        return new SectionDetail(section, List.of(chunk));
    }

    private static DocumentRecord pdfDocument() {
        Instant now = Instant.parse("2026-12-14T00:00:00Z");
        return new DocumentRecord(1L, 1L, "manual.pdf", "https://example.test/manual.pdf",
                "Manual", "db2-zos", "12", "en", "application/pdf", "IBM_COPYRIGHT", "hash",
                null, null, "ab/cdef", 1L, DocumentStatus.ACTIVE, now, now);
    }
}
