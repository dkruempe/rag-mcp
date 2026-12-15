package io.github.dkruempe.kb.ingest.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChangedDocument;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.infrastructure.item.Chunk;

class DocumentIngestWriterTest {

    @Test
    void persistsPageCountAndOutlineWhenTheParserSuppliedThem() throws Exception {
        DocumentRepository documents = mock(DocumentRepository.class);
        SectionRepository sections = mock(SectionRepository.class);
        ChunkRepository chunks = mock(ChunkRepository.class);
        when(documents.nextRev()).thenReturn(2L);
        when(sections.insert(any())).thenReturn(500L);
        io.github.dkruempe.kb.domain.norm.NormDoc normDoc = new io.github.dkruempe.kb.domain.norm
                .NormDoc("pdf", "https://example.test/pdf", "PDF", "db2", "12", "en",
                        "TEST", "application/pdf", List.of(
                                proseSection(1, "Chapter", "alpha body")));
        List<ChunkDraft> drafts = List.of(new ChunkDraft(0, 0, "alpha body", 3,
                ChunkKind.PROSE, "PDF > Chapter", 1, 1, 1, 1));
        io.github.dkruempe.kb.domain.DocumentPageInfo pageInfo =
                new io.github.dkruempe.kb.domain.DocumentPageInfo(42,
                        List.of(new io.github.dkruempe.kb.domain.DocumentOutlineEntry(0, 1,
                                "Chapter", 3)));
        ChangedDocument changed = new ChangedDocument(document(), "hash", "application/pdf",
                "raw/x", null, null, normDoc, drafts, List.of(), pageInfo);

        new DocumentIngestWriter(documents, sections, chunks, 0L)
                .write(new Chunk<>(List.of(changed)));

        verify(documents).updatePageInfo(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq(42),
                org.mockito.ArgumentMatchers.argThat(outline -> outline.size() == 1
                        && outline.get(0).title().equals("Chapter")
                        && outline.get(0).page() == 3));
    }

    @Test
    void doesNotPersistSectionsWithoutChunks() throws Exception {
        DocumentRepository documents = mock(DocumentRepository.class);
        SectionRepository sections = mock(SectionRepository.class);
        ChunkRepository chunks = mock(ChunkRepository.class);
        when(documents.nextRev()).thenReturn(2L);

        AtomicLong sectionIds = new AtomicLong(100);
        when(sections.insert(any())).thenAnswer(invocation -> sectionIds.incrementAndGet());

        // Section 0 and 2 are empty (the "Page 1" row from document 113).
        NormDoc normDoc = new NormDoc("db2-codes", "https://example.test/codes",
                "Db2 12 for z/OS: Codes", "db2", "12", "en", "IBM_COPYRIGHT",
                "application/pdf", List.of(
                        new NormSection(1, "Page 1", "page-1", 1, 1, List.of()),
                        proseSection(1, "Chapter", "alpha body"),
                        new NormSection(1, "Page 2", "page-2", 2, 2, List.of()),
                        proseSection(1, "Codes", "beta body")));
        List<ChunkDraft> drafts = List.of(
                new ChunkDraft(0, 1, "alpha body", 3, ChunkKind.PROSE,
                        "Db2 12 for z/OS: Codes > Chapter", 1, 1, 1, 1),
                new ChunkDraft(1, 3, "beta body", 2, ChunkKind.PROSE,
                        "Db2 12 for z/OS: Codes > Codes", 2, 2, 2, 2));
        ChangedDocument changed = new ChangedDocument(document(), "hash", "application/pdf",
                "raw/x", normDoc, drafts);

        new DocumentIngestWriter(documents, sections, chunks, 0L)
                .write(new Chunk<>(List.of(changed)));

        ArgumentCaptor<SectionRecord> storedSections =
                ArgumentCaptor.forClass(SectionRecord.class);
        verify(sections, times(2)).insert(storedSections.capture());
        assertThat(storedSections.getAllValues()).extracting(SectionRecord::ordinal)
                .containsExactly(1, 3);
        assertThat(storedSections.getAllValues()).extracting(SectionRecord::headingPath)
                .containsExactly("Db2 12 for z/OS: Codes > Chapter",
                        "Db2 12 for z/OS: Codes > Codes");

        ArgumentCaptor<ChunkRecord> storedChunks = ArgumentCaptor.forClass(ChunkRecord.class);
        verify(chunks, times(2)).insert(storedChunks.capture());
        assertThat(storedChunks.getAllValues()).extracting(ChunkRecord::sectionId)
                .containsExactly(101L, 102L);
    }

    @Test
    void attachesChildrenOfASkippedSectionToTheNearestPersistedAncestor() throws Exception {
        DocumentRepository documents = mock(DocumentRepository.class);
        SectionRepository sections = mock(SectionRepository.class);
        ChunkRepository chunks = mock(ChunkRepository.class);
        when(documents.nextRev()).thenReturn(2L);

        AtomicLong sectionIds = new AtomicLong(500);
        when(sections.insert(any())).thenAnswer(invocation -> sectionIds.incrementAndGet());

        NormDoc normDoc = new NormDoc("doc-1", "https://example.test/doc", "Manual", "db2",
                "12", "en", "TEST", "application/pdf", List.of(
                        proseSection(1, "Chapter", "chapter body"),
                        // Empty intermediate section between parent and child.
                        new NormSection(2, "Page 1", "page-1", 1, 1, List.of()),
                        proseSection(3, "Leaf", "leaf body")));
        List<ChunkDraft> drafts = List.of(
                new ChunkDraft(0, 0, "chapter body", 3, ChunkKind.PROSE, "Manual > Chapter",
                        1, 1),
                new ChunkDraft(1, 2, "leaf body", 2, ChunkKind.PROSE, "Manual > Chapter > Leaf",
                        2, 2));
        ChangedDocument changed = new ChangedDocument(document(), "hash", "application/pdf",
                "raw/x", normDoc, drafts);

        new DocumentIngestWriter(documents, sections, chunks, 0L)
                .write(new Chunk<>(List.of(changed)));

        ArgumentCaptor<SectionRecord> storedSections =
                ArgumentCaptor.forClass(SectionRecord.class);
        verify(sections, times(2)).insert(storedSections.capture());
        assertThat(storedSections.getAllValues()).extracting(SectionRecord::ordinal)
                .containsExactly(0, 2);
        assertThat(storedSections.getAllValues()).extracting(SectionRecord::parentId)
                .containsExactly(null, 501L);
    }

    @Test
    void clearsStaleSectionsAndChunksForAZeroChunkChangedDocument() throws Exception {
        DocumentRepository documents = mock(DocumentRepository.class);
        SectionRepository sections = mock(SectionRepository.class);
        ChunkRepository chunks = mock(ChunkRepository.class);
        when(documents.nextRev()).thenReturn(2L);

        NormDoc empty = new NormDoc("db2-codes", "https://example.test/codes",
                "Db2 12 for z/OS: Codes", "db2", "12", "en", null,
                "text/markdown", List.of());
        // A valid stub page stores the new hash with no chunks so the next run
        // takes the unchanged fast path; stale chunks from an earlier version
        // must still be deleted.
        ChangedDocument changed = new ChangedDocument(document(), "hash", "text/markdown",
                "raw/x", empty, List.of());

        new DocumentIngestWriter(documents, sections, chunks, 0L)
                .write(new Chunk<>(List.of(changed)));

        verify(chunks).deleteByDocId(7L);
        verify(sections).deleteByDocId(7L);
        verify(chunks, never()).insert(any());
        verify(sections, never()).insert(any());
    }

    private static NormSection proseSection(int level, String heading, String text) {
        return new NormSection(level, heading, "anchor-" + heading, null, null,
                List.of(new NormBlock.Prose(text)));
    }

    private static DocumentRecord document() {
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        return new DocumentRecord(7L, 1L, "db2-codes", "https://example.test/codes",
                "Db2 12 for z/OS: Codes", "db2", "12", "en", "application/pdf",
                "IBM_COPYRIGHT", "old-hash", null, null, "raw/old", 1L,
                DocumentStatus.PENDING, now, now);
    }
}
