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

import io.github.dkruempe.kb.domain.DocumentOutlineEntry;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.web.pdf.PdfPageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DocumentApiControllerTest {

    private DocumentRepository repository;
    private PdfPageService pdfPages;
    private DocumentApiController controller;

    @BeforeEach
    void setUp() {
        repository = mock(DocumentRepository.class);
        pdfPages = mock(PdfPageService.class);
        controller = new DocumentApiController(mock(DocumentService.class), repository,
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

    private static DocumentRecord pdfDocument() {
        Instant now = Instant.parse("2026-12-14T00:00:00Z");
        return new DocumentRecord(1L, 1L, "manual.pdf", "https://example.test/manual.pdf",
                "Manual", "db2-zos", "12", "en", "application/pdf", "IBM_COPYRIGHT", "hash",
                null, null, "ab/cdef", 1L, DocumentStatus.ACTIVE, now, now);
    }
}
