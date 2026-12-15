package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.search.DocumentService.ChunkFocus;
import io.github.dkruempe.kb.search.DocumentService.DocumentDetail;
import io.github.dkruempe.kb.search.DocumentService.DocumentRead;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SectionRepository;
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

    private void stubLineBounds(long docId, int min, int max, long overlaps) {
        when(chunks.lineBounds(eq(docId), anyInt(), anyInt()))
                .thenReturn(new ChunkRepository.LineBounds(min, max, overlaps));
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

    @Test
    void readResolvesAnExactChunkId() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 9);
        ChunkRecord before = chunk(100, 1, 10L, 1, "before", 10, 12);
        ChunkRecord target = chunk(101, 1, 10L, 2, "target", 20, 22);
        ChunkRecord after = chunk(102, 1, 10L, 3, "after", 30, 32);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(before, target, after));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<DocumentRead> read = service.read(1L, null, 101L, null, null, 2000, false);

        assertThat(read).isPresent();
        assertThat(read.get().document()).isEqualTo(document);
        assertThat(read.get().focusChunk()).isEqualTo(target);
        assertThat(read.get().sections()).hasSize(1);
        assertThat(read.get().sections().get(0).section()).isEqualTo(section);
        assertThat(read.get().sections().get(0).chunks()).containsExactly(target);
        assertThat(read.get().standaloneChunks()).isEmpty();
        assertThat(read.get().truncated()).isFalse();
        assertThat(read.get().nextSectionOrdinal()).isNull();
        assertThat(read.get().totalSections()).isEqualTo(1);
        assertThat(read.get().totalChunks()).isEqualTo(3);
        assertThat(read.get().returnedChunks()).isEqualTo(1);
    }

    @Test
    void readResolvesALineRangeToItsChunk() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 30);
        ChunkRecord small = chunk(100, 1, 10L, 1, "small", 10, 12);
        ChunkRecord best = chunk(101, 1, 10L, 2, "best", 14, 30);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(small, best));

        Optional<DocumentRead> read = service.read(1L, null, null, 18, 25, 2000, false);

        assertThat(read).isPresent();
        assertThat(read.get().focusChunk()).isEqualTo(best);
        assertThat(read.get().sections().get(0).chunks()).containsExactly(best);
    }

    @Test
    void readAddsAdjacentChunksWhenNeighboursAreRequested() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 32);
        ChunkRecord before = chunk(100, 1, 10L, 1, "before", 10, 12);
        ChunkRecord target = chunk(101, 1, 10L, 2, "target", 20, 22);
        ChunkRecord after = chunk(102, 1, 10L, 3, "after", 30, 32);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(before, target, after));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<DocumentRead> read = service.read(1L, null, 101L, null, null, 2000, true);

        assertThat(read).isPresent();
        assertThat(read.get().sections().get(0).chunks()).containsExactly(before, target, after);
        assertThat(read.get().returnedChunks()).isEqualTo(3);
        assertThat(read.get().truncated()).isFalse();
    }

    @Test
    void readFlagsTruncationWhenANeighbourDoesNotFitTheBudget() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 32);
        ChunkRecord big = chunk(100, 1, 10L, 1, "x ".repeat(2000), 10, 12);
        ChunkRecord target = chunk(101, 1, 10L, 2, "target", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(big, target));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<DocumentRead> read = service.read(1L, null, 101L, null, null, 100, true);

        assertThat(read).isPresent();
        assertThat(read.get().focusChunk()).isEqualTo(target);
        assertThat(read.get().sections().get(0).chunks()).containsExactly(target);
        assertThat(read.get().returnedChunks()).isEqualTo(1);
        assertThat(read.get().truncated()).isTrue();
        // The focus is the last chunk, so the continuation falls back to the
        // first omitted chunk in ordinal order instead of leaving a dead end.
        assertThat(read.get().nextChunkId()).isEqualTo(big.id());
    }

    @Test
    void readKeepsTheFocusChunkEvenWhenItAloneExceedsTheBudget() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 1);
        ChunkRecord target = chunk(101, 1, 10L, 1, "x ".repeat(5000), 100, 120);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(target));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<DocumentRead> read = service.read(1L, null, 101L, null, null, 100, false);

        assertThat(read).isPresent();
        assertThat(read.get().focusChunk()).isEqualTo(target);
        assertThat(read.get().sections().get(0).chunks()).containsExactly(target);
        assertThat(read.get().truncated()).isFalse();
    }

    @Test
    void readReturnsSectionlessChunksAsStandalone() {
        DocumentRecord document = document(1);
        ChunkRecord target = chunk(101, 1, null, 1, "standalone", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findByDocId(1L)).thenReturn(List.of(target));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        Optional<DocumentRead> read = service.read(1L, null, 101L, null, null, 2000, true);

        assertThat(read).isPresent();
        assertThat(read.get().focusChunk()).isEqualTo(target);
        assertThat(read.get().sections()).isEmpty();
        assertThat(read.get().standaloneChunks()).containsExactly(target);
        assertThat(read.get().returnedChunks()).isEqualTo(1);
        assertThat(read.get().totalChunks()).isEqualTo(1);
    }

    @Test
    void readReportsTheNextSectionOrdinalWhenTheBudgetRunsOut() {
        DocumentRecord document = document(1);
        SectionRecord first = new SectionRecord(10, 1, null, 1, 1, "First", "first", 1, 1);
        SectionRecord second = new SectionRecord(11, 1, null, 2, 1, "Second", "second", 2, 2);
        ChunkRecord firstChunk = chunk(100, 1, 10L, 1, "x ".repeat(2000), 10, 12);
        ChunkRecord secondChunk = chunk(101, 1, 11L, 2, "y ".repeat(2000), 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(first, second));
        when(chunks.findByDocId(1L)).thenReturn(List.of(firstChunk, secondChunk));

        Optional<DocumentRead> read = service.read(1L, null, null, null, null, 100, true);

        assertThat(read).isPresent();
        assertThat(read.get().sections()).hasSize(1);
        assertThat(read.get().truncated()).isTrue();
        assertThat(read.get().nextSectionOrdinal()).isEqualTo(2);
        assertThat(read.get().totalSections()).isEqualTo(2);
        assertThat(read.get().returnedChunks()).isEqualTo(1);
        assertThat(read.get().totalChunks()).isEqualTo(2);
        assertThat(read.get().focusChunk()).isNull();
        assertThat(read.get().standaloneChunks()).isEmpty();
    }

    @Test
    void readSetsNextChunkIdWhenTheNeighbourWindowIsTruncated() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 90);
        List<ChunkRecord> sectionChunks = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 5; ordinal++) {
            sectionChunks.add(chunk(100L + ordinal, 1, 10L, ordinal, "a".repeat(400),
                    ordinal * 10, ordinal * 10 + 8));
        }
        ChunkRecord target = sectionChunks.get(2);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(sectionChunks);
        when(chunks.findById(target.id())).thenReturn(Optional.of(target));

        DocumentRead first = service.read(1L, null, target.id(), null, null, 250, true)
                .orElseThrow();

        assertThat(first.truncated()).isTrue();
        assertThat(first.nextChunkId()).isEqualTo(105L);
        assertThat(first.sections().get(0).chunks())
                .extracting(ChunkRecord::id)
                .containsExactly(103L, 104L);

        ChunkRecord next = sectionChunks.get(4);
        when(chunks.findById(next.id())).thenReturn(Optional.of(next));
        DocumentRead chained = service.read(1L, null, first.nextChunkId(), null, null, 250, true)
                .orElseThrow();

        assertThat(chained.focusChunk()).isEqualTo(next);
        assertThat(chained.sections().get(0).chunks())
                .extracting(ChunkRecord::id)
                .contains(105L);
        assertThat(chained.focusChunk().ordinal()).isGreaterThan(target.ordinal());
    }

    @Test
    void readKeepsNextChunkIdNullWhenNothingWasTruncated() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 32);
        ChunkRecord before = chunk(100, 1, 10L, 1, "before", 10, 12);
        ChunkRecord target = chunk(101, 1, 10L, 2, "target", 20, 22);
        ChunkRecord after = chunk(102, 1, 10L, 3, "after", 30, 32);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(before, target, after));
        when(chunks.findById(101L)).thenReturn(Optional.of(target));

        DocumentRead read = service.read(1L, null, 101L, null, null, 2000, true).orElseThrow();

        assertThat(read.truncated()).isFalse();
        assertThat(read.nextChunkId()).isNull();
        assertThat(read.sections().get(0).chunks()).containsExactly(before, target, after);
    }

    @Test
    void readRejectsASectionOrdinalOutsideTheDocument() {
        DocumentRecord document = document(1);
        SectionRecord first = new SectionRecord(10, 1, null, 1, 1, "First", "first", 1, 1);
        SectionRecord second = new SectionRecord(11, 1, null, 2, 1, "Second", "second", 2, 2);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(first, second));
        when(chunks.findByDocId(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.read(1L, 999, null, null, null, 2000, true))
                .isInstanceOf(DocumentService.UnknownSectionException.class)
                .hasMessageContaining("Unknown section ordinal 999")
                .hasMessageContaining("valid range 1..2")
                .satisfies(error -> {
                    DocumentService.UnknownSectionException unknown =
                            (DocumentService.UnknownSectionException) error;
                    assertThat(unknown.requestedOrdinal()).isEqualTo(999);
                    assertThat(unknown.totalSections()).isEqualTo(2);
                    assertThat(unknown.docId()).isEqualTo(1L);
                    assertThat(unknown.availableOrdinals()).containsExactly(1, 2);
                });
        assertThatThrownBy(() -> service.read(1L, -1, null, null, null, 2000, true))
                .isInstanceOf(DocumentService.UnknownSectionException.class);
    }

    @Test
    void readRejectsASectionOrdinalWhenTheDocumentHasNoSections() {
        when(documents.findById(1L)).thenReturn(Optional.of(document(1)));
        when(sections.findByDocId(1L)).thenReturn(List.of());
        when(chunks.findByDocId(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.read(1L, 0, null, null, null, 2000, true))
                .isInstanceOf(DocumentService.UnknownSectionException.class)
                .hasMessageContaining("has no sections");
    }

    @Test
    void readReturnsAnExplicitEmptySectionInsteadOfSkippingIt() {
        DocumentRecord document = document(1);
        SectionRecord empty = new SectionRecord(10, 1, null, 1, 1, "Page 1", "page-1", 1, 1);
        SectionRecord filled = new SectionRecord(11, 1, null, 2, 1, "Real", "real", 2, 2);
        ChunkRecord body = chunk(100, 1, 11L, 1, "body", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(empty, filled));
        when(chunks.findByDocId(1L)).thenReturn(List.of(body));

        DocumentRead named = service.read(1L, 1, null, null, null, 2000, true).orElseThrow();

        assertThat(named.sections()).singleElement().satisfies(section -> {
            assertThat(section.section()).isEqualTo(empty);
            assertThat(section.chunks()).isEmpty();
        });
        assertThat(named.truncated()).isFalse();
        assertThat(named.returnedChunks()).isZero();
    }

    @Test
    void readSkipsEmptySectionsInTheDefaultRead() {
        DocumentRecord document = document(1);
        SectionRecord empty = new SectionRecord(10, 1, null, 1, 1, "Page 1", "page-1", 1, 1);
        SectionRecord filled = new SectionRecord(11, 1, null, 2, 1, "Real", "real", 2, 2);
        ChunkRecord body = chunk(100, 1, 11L, 1, "body", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(empty, filled));
        when(chunks.findByDocId(1L)).thenReturn(List.of(body));

        DocumentRead read = service.read(1L, null, null, null, null, 2000, true).orElseThrow();

        assertThat(read.sections()).singleElement()
                .satisfies(section -> assertThat(section.section()).isEqualTo(filled));
        assertThat(read.totalSections()).isEqualTo(2);
        assertThat(read.returnedChunks()).isEqualTo(1);
        assertThat(read.truncated()).isFalse();
    }

    @Test
    void neighbourWindowIsBounded() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 200);
        List<ChunkRecord> sectionChunks = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 20; ordinal++) {
            sectionChunks.add(chunk(100L + ordinal, 1, 10L, ordinal, "body " + ordinal,
                    ordinal * 10, ordinal * 10 + 8));
        }
        ChunkRecord focus = sectionChunks.get(9);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(sectionChunks);
        when(chunks.findById(focus.id())).thenReturn(Optional.of(focus));

        DocumentRead read = service.read(1L, null, focus.id(), null, null, 20000, true)
                .orElseThrow();

        assertThat(read.focusChunk()).isEqualTo(focus);
        assertThat(read.sections()).singleElement().satisfies(detail -> {
            assertThat(detail.chunks()).hasSizeLessThanOrEqualTo(5);
            assertThat(detail.chunks()).allSatisfy(candidate ->
                    assertThat(Math.abs(candidate.ordinal() - focus.ordinal()))
                            .isLessThanOrEqualTo(2));
        });
        assertThat(read.returnedChunks()).isLessThanOrEqualTo(5);
        assertThat(read.truncated()).isFalse();
    }

    @Test
    void neighboursKeepTheirOwnSection() {
        DocumentRecord document = document(1);
        SectionRecord first = new SectionRecord(10, 1, null, 1, 1, "First", "first", 1, 20);
        SectionRecord second = new SectionRecord(11, 1, null, 2, 1, "Second", "second", 21, 40);
        SectionRecord third = new SectionRecord(12, 1, null, 3, 1, "Third", "third", 41, 60);
        ChunkRecord firstA = chunk(100, 1, 10L, 1, "first a", 1, 9);
        ChunkRecord firstB = chunk(101, 1, 10L, 2, "first b", 10, 19);
        ChunkRecord secondA = chunk(102, 1, 11L, 3, "second a", 21, 29);
        ChunkRecord focus = chunk(103, 1, 11L, 4, "second b", 30, 39);
        ChunkRecord thirdA = chunk(104, 1, 12L, 5, "third a", 41, 49);
        ChunkRecord thirdB = chunk(105, 1, 12L, 6, "third b", 50, 59);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(first, second, third));
        when(chunks.findByDocId(1L)).thenReturn(
                List.of(firstA, firstB, secondA, focus, thirdA, thirdB));
        when(chunks.findById(focus.id())).thenReturn(Optional.of(focus));

        DocumentRead read = service.read(1L, null, focus.id(), null, null, 20000, true)
                .orElseThrow();

        assertThat(read.sections()).hasSize(3);
        assertThat(read.sections()).extracting(detail -> detail.section().ordinal())
                .containsExactly(1, 2, 3);
        assertThat(read.sections().get(0).chunks()).containsExactly(firstB);
        assertThat(read.sections().get(1).section()).isEqualTo(second);
        assertThat(read.sections().get(1).chunks()).containsExactly(secondA, focus);
        assertThat(read.sections().get(2).chunks()).containsExactly(thirdA, thirdB);
        assertThat(read.standaloneChunks()).isEmpty();
    }

    @Test
    void sectionTruncationHasContinuation() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 90);
        List<ChunkRecord> sectionChunks = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 10; ordinal++) {
            sectionChunks.add(chunk(100L + ordinal, 1, 10L, ordinal, "a".repeat(400),
                    ordinal * 10, ordinal * 10 + 8));
        }

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(sectionChunks);

        DocumentRead read = service.read(1L, 1, null, null, null, 250, false).orElseThrow();

        assertThat(read.truncated()).isTrue();
        assertThat(read.nextChunkId()).isNotNull();
        List<Long> returned = read.sections().stream()
                .flatMap(detail -> detail.chunks().stream())
                .map(ChunkRecord::id)
                .toList();
        assertThat(returned).doesNotContain(read.nextChunkId());
        assertThat(read.returnedChunks()).isLessThan(sectionChunks.size());

        when(chunks.findById(read.nextChunkId())).thenReturn(Optional.of(sectionChunks.get(3)));
        DocumentRead chained = service.read(1L, 1, read.nextChunkId(), null, null, 250, false)
                .orElseThrow();

        assertThat(chained.focusChunk().id()).isEqualTo(read.nextChunkId());
    }

    @Test
    void getStillFallsBackForAnUnknownSectionOrdinal() {
        DocumentRecord document = document(1);
        SectionRecord first = new SectionRecord(10, 1, null, 1, 1, "First", "first", 1, 1);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(first));
        when(chunks.findByDocId(1L)).thenReturn(List.of());

        Optional<DocumentDetail> detail = service.get(1L, 999, 2000);

        assertThat(detail).isPresent();
        assertThat(detail.get().sections()).isEmpty();
    }

    @Test
    void readRejectsAForeignChunkAndAnUnknownDocument() {
        DocumentRecord document = document(1);
        ChunkRecord foreign = chunk(101, 2, null, 1, "other doc", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findByDocId(1L)).thenReturn(List.of());
        when(chunks.findById(101L)).thenReturn(Optional.of(foreign));
        when(chunks.findById(999L)).thenReturn(Optional.empty());

        assertThat(service.read(1L, null, 101L, null, null, 2000, true)).isEmpty();
        assertThat(service.read(1L, null, 999L, null, null, 2000, true)).isEmpty();
        assertThat(service.read(99L, null, null, null, null, 2000, true)).isEmpty();
    }

    @Test
    void getKeepsTheWebReaderShape() {
        DocumentRecord document = document(1);
        SectionRecord first = new SectionRecord(10, 1, null, 1, 1, "First", "first", 1, 1);
        SectionRecord second = new SectionRecord(11, 1, null, 2, 1, "Second", "second", 2, 2);
        ChunkRecord firstChunk = chunk(100, 1, 10L, 1, "x ".repeat(2000), 10, 12);
        ChunkRecord secondChunk = chunk(101, 1, 11L, 2, "y ".repeat(2000), 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(first, second));
        when(chunks.findByDocId(1L)).thenReturn(List.of(firstChunk, secondChunk));

        Optional<DocumentDetail> detail = service.get(1L, null, 100);

        assertThat(detail).isPresent();
        assertThat(detail.get().document()).isEqualTo(document);
        assertThat(detail.get().sections()).hasSize(1);
        assertThat(detail.get().sections().get(0).section()).isEqualTo(first);
        assertThat(detail.get().sections().get(0).chunks()).containsExactly(firstChunk);
        assertThat(service.get(1L, 2, 100).orElseThrow().sections()).singleElement()
                .satisfies(sectionDetail -> assertThat(sectionDetail.section()).isEqualTo(second));
    }

    @Test
    void readForToolRejectsALineRangeBeyondTheEnd() {
        DocumentRecord document = document(1);
        ChunkRecord first = chunk(100, 1, 10L, 1, "first", 10, 12);
        ChunkRecord last = chunk(101, 1, 10L, 2, "last", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findByDocId(1L)).thenReturn(List.of(first, last));
        stubLineBounds(1L, 10, 22, 0);

        assertThatThrownBy(() -> service.readForTool(1L, null, null, 90, 95, 2000, false))
                .isInstanceOf(DocumentService.LinesOutOfRangeException.class)
                .hasMessageContaining("Line range L90-L95")
                .hasMessageContaining("valid range is 10..22")
                .satisfies(error -> assertThat(
                        ((DocumentService.LinesOutOfRangeException) error).maxLine())
                        .isEqualTo(22));
    }

    @Test
    void readForToolRejectsALineRangeBeforeTheStart() {
        DocumentRecord document = document(1);
        ChunkRecord first = chunk(100, 1, 10L, 1, "first", 10, 12);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findByDocId(1L)).thenReturn(List.of(first));
        stubLineBounds(1L, 10, 12, 0);

        assertThatThrownBy(() -> service.readForTool(1L, null, null, 1, 5, 2000, false))
                .isInstanceOf(DocumentService.LinesOutOfRangeException.class)
                .hasMessageContaining("valid range is 10..12");
    }

    @Test
    void readForToolRejectsALineRangeThatIntersectsNoChunk() {
        DocumentRecord document = document(1);
        ChunkRecord first = chunk(100, 1, 10L, 1, "first", 10, 12);
        ChunkRecord last = chunk(101, 1, 10L, 2, "last", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(chunks.findByDocId(1L)).thenReturn(List.of(first, last));
        stubLineBounds(1L, 10, 22, 0);

        assertThatThrownBy(() -> service.readForTool(1L, null, null, 13, 19, 2000, false))
                .isInstanceOf(DocumentService.LinesOutOfRangeException.class)
                .hasMessageContaining("valid range is 10..22");
    }

    @Test
    void readForToolKeepsAValidLineRange() {
        DocumentRecord document = document(1);
        SectionRecord section = new SectionRecord(10, 1, null, 1, 1, "Section", "section", 1, 30);
        ChunkRecord small = chunk(100, 1, 10L, 1, "small", 10, 12);
        ChunkRecord best = chunk(101, 1, 10L, 2, "best", 14, 30);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(sections.findByDocId(1L)).thenReturn(List.of(section));
        when(chunks.findByDocId(1L)).thenReturn(List.of(small, best));
        stubLineBounds(1L, 10, 30, 1);

        DocumentRead read = service.readForTool(1L, null, null, 18, 25, 2000, false)
                .orElseThrow();

        assertThat(read.focusChunk()).isEqualTo(best);
        assertThat(read.sections().get(0).chunks()).containsExactly(best);
    }

    @Test
    void readForToolNamesAnUnknownDocumentOrChunk() {
        DocumentRecord document = document(1);
        ChunkRecord foreign = chunk(101, 2, null, 1, "other doc", 20, 22);

        when(documents.findById(1L)).thenReturn(Optional.of(document));
        when(documents.findById(99L)).thenReturn(Optional.empty());
        when(chunks.findByDocId(1L)).thenReturn(List.of());
        when(chunks.findById(101L)).thenReturn(Optional.of(foreign));
        when(chunks.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.readForTool(99L, null, null, null, null, 2000, true))
                .isInstanceOf(DocumentService.UnknownDocumentException.class)
                .hasMessageContaining("No document 99 found");
        assertThatThrownBy(() -> service.readForTool(1L, null, 101L, null, null, 2000, true))
                .isInstanceOf(DocumentService.UnknownChunkException.class)
                .hasMessageContaining("No chunk 101 found in document 1")
                .satisfies(error -> assertThat(
                        ((DocumentService.UnknownChunkException) error).chunkId())
                        .isEqualTo(101L));
        assertThatThrownBy(() -> service.readForTool(1L, null, 999L, null, null, 2000, true))
                .isInstanceOf(DocumentService.UnknownChunkException.class);
    }

    @Test
    void sectionContextListsTheOrderedSectionRemainderAndAdjacentSections() {
        SectionRecord first = new SectionRecord(10, 1, null, 0, 1, "Intro", "intro", 1, 2);
        SectionRecord second = new SectionRecord(11, 1, null, 1, 1, "Transactions", "tx", 3, 9);
        SectionRecord third = new SectionRecord(12, 1, null, 2, 1, "Limits", "limits", 10, 12);
        List<ChunkRecord> documentChunks = List.of(
                chunk(101L, 1L, 10L, 1, "intro", 1, 2),
                chunk(102L, 1L, 11L, 2, "first tx", 3, 4),
                chunk(103L, 1L, 11L, 3, "second tx", 5, 6),
                chunk(104L, 1L, 11L, 4, "third tx", 7, 8),
                chunk(105L, 1L, 12L, 5, "limits", 10, 12));
        when(sections.findByDocId(1L)).thenReturn(List.of(first, second, third));
        when(chunks.findByDocId(1L)).thenReturn(documentChunks);

        DocumentService.SectionContext context =
                service.sectionContext(1L, 1, List.of(102L), 10);

        assertThat(context.alsoIn()).containsExactly(103L, 104L);
        assertThat(context.sectionChunkCount()).isEqualTo(3);
        assertThat(context.neighbours())
                .extracting(DocumentService.NeighbourSection::ordinal)
                .containsExactly(0, 2);
    }

    @Test
    void sectionContextOfAnUnknownSectionIsEmpty() {
        when(sections.findByDocId(1L)).thenReturn(List.of(
                new SectionRecord(10, 1, null, 0, 1, "Intro", "intro", 1, 2)));

        assertThat(service.sectionContext(1L, 9, List.of(), 10).alsoIn()).isEmpty();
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
