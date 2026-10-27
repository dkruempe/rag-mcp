package org.example.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.SectionRecord;
import org.example.kb.search.DocumentService.ChunkFocus;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DocumentServiceTest {

    private DocumentRepository documents;
    private SectionRepository sections;
    private ChunkRepository chunks;
    private DocumentService service;

    @BeforeEach
    void setUp() {
        documents = mock(DocumentRepository.class);
        sections = mock(SectionRepository.class);
        chunks = mock(ChunkRepository.class);
        service = new DocumentService(documents, sections, chunks);
    }

    @Test
    void chunkFocusKeepsATargetBeyondTheTokenBudget() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Huge", "huge", 1, 9);
        List<ChunkRecord> sectionChunks = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 30; ordinal++) {
            sectionChunks.add(chunk(100L + ordinal, 1, 10L, ordinal, "body ".repeat(60),
                    100 + ordinal * 10, 110 + ordinal * 10));
        }
        ChunkRecord target = sectionChunks.get(19);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(sectionChunks);
        when(chunks.findById(target.id())).thenReturn(Optional.of(target));

        Optional<ChunkFocus> focus = service.getChunkFocus(1L, target.id(), 100);

        assertThat(focus).isPresent();
        assertThat(focus.get().chunk()).isEqualTo(target);
        assertThat(focus.get().section()).isNotNull();
        assertThat(focus.get().section().section()).isEqualTo(section);
        assertThat(focus.get().section().chunks()).contains(target);
        assertThat(focus.get().section().chunks()).hasSize(1);
    }

    @Test
    void chunkFocusIncludesATargetThatAloneExceedsTheBudget() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 1);
        ChunkRecord target = chunk(101, 1, 10L, 1, "x ".repeat(5000), 100, 120);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(target));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<ChunkFocus> focus = service.getChunkFocus(1L, 101L, 100);

        assertThat(focus).isPresent();
        assertThat(focus.get().section().chunks()).containsExactly(target);
    }

    @Test
    void chunkFocusAddsSurroundingChunksWhenTheBudgetAllows() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 1);
        ChunkRecord before = chunk(100, 1, 10L, 1, "before", 10, 12);
        ChunkRecord target = chunk(101, 1, 10L, 2, "target", 20, 22);
        ChunkRecord after = chunk(102, 1, 10L, 3, "after", 30, 32);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(before, target, after));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<ChunkFocus> focus = service.getChunkFocus(1L, 101L, 2000);

        assertThat(focus).isPresent();
        assertThat(focus.get().section().chunks()).containsExactly(before, target, after);
    }

    @Test
    void chunkFocusKeepsSectionlessChunksStandalone() {
        DocumentRecord document = document(1);
        ChunkRecord target = chunk(101, 1, null, 1, "standalone", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<ChunkFocus> focus = service.getChunkFocus(1L, 101L, 2000);

        assertThat(focus).isPresent();
        assertThat(focus.get().section()).isNull();
        assertThat(focus.get().chunk()).isEqualTo(target);
    }

    @Test
    void chunkFocusRejectsAMissingChunkOrADocumentMismatch() {
        DocumentRecord document = document(1);
        ChunkRecord foreign = chunk(101, 2, null, 1, "other doc", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findById(101L)).thenReturn(Optional.of(foreign));
        when(chunks.findById(999L)).thenReturn(Optional.empty());

        assertThat(service.getChunkFocus(1L, 101L, 2000)).isEmpty();
        assertThat(service.getChunkFocus(1L, 999L, 2000)).isEmpty();
        assertThat(service.getChunkFocus(99L, 101L, 2000)).isEmpty();
    }

    @Test
    void chunkForLinesPrefersAnExactLineRange() {
        ChunkRecord exact = chunk(101, 1, 10L, 2, "exact", 20, 22);
        ChunkRecord wider = chunk(100, 1, 10L, 1, "wider", 10, 22);
        when(chunks.findByDocId(1L)).thenReturn(List.of(wider, exact));

        assertThat(service.chunkForLines(1L, 20, 22)).contains(exact);
    }

    @Test
    void chunkForLinesFallsBackToTheGreatestOverlap() {
        ChunkRecord small = chunk(100, 1, 10L, 1, "small", 10, 12);
        ChunkRecord best = chunk(101, 1, 10L, 2, "best", 14, 30);
        ChunkRecord medium = chunk(102, 1, 10L, 3, "medium", 20, 24);
        when(chunks.findByDocId(1L)).thenReturn(List.of(small, best, medium));

        assertThat(service.chunkForLines(1L, 18, 25)).contains(best);
    }

    @Test
    void chunkForLinesBreaksOverlapTiesByOrdinalThenId() {
        ChunkRecord first = chunk(102, 1, 10L, 2, "first", 20, 22);
        ChunkRecord second = chunk(101, 1, 10L, 3, "second", 20, 22);
        when(chunks.findByDocId(1L)).thenReturn(List.of(second, first));

        assertThat(service.chunkForLines(1L, 20, 22)).contains(first);
    }

    @Test
    void chunkForLinesReturnsEmptyWhenNothingOverlaps() {
        when(chunks.findByDocId(1L))
                .thenReturn(List.of(chunk(100, 1, 10L, 1, "body", 10, 12)));

        assertThat(service.chunkForLines(1L, 90, 95)).isEmpty();
        assertThat(service.chunkForLines(2L, 10, 12)).isEmpty();
    }

    private static DocumentRecord document(long id) {
        return new DocumentRecord(id, 7, "external-" + id, "https://example.test/doc/" + id,
                "Document " + id, "cics", "6.1", "en", "application/pdf", "IBM_INTERNAL", "hash",
                "etag", "2026-10-24T09:00:00Z", "/raw/" + id + ".pdf", 3,
                DocumentStatus.ACTIVE, Instant.parse("2026-10-24T09:00:00Z"),
                Instant.parse("2026-10-24T10:00:00Z"));
    }

    private static ChunkRecord chunk(long id, long docId, Long sectionId, int ordinal, String text,
            int lineStart, int lineEnd) {
        return new ChunkRecord(id, docId, sectionId, ordinal, text, 10, "hash-" + id,
                ChunkKind.PROSE, lineStart, lineEnd);
    }
}
