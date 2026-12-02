package org.example.kb.ingest.batch;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SectionRecord;
import org.example.kb.domain.norm.NormSection;
import org.example.kb.ingest.ChangedDocument;
import org.example.kb.ingest.ChunkDraft;
import org.example.kb.ingest.IngestOutcome;
import org.example.kb.ingest.UnchangedDocument;
import org.example.kb.progress.IngestProgressTracker;
import org.example.kb.ingest.chunk.HeadingPaths;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentAssetRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SectionRepository;
import org.example.kb.util.Hashes;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.item.ItemWriter;

/**
 * Single transactional write per document: update the document row, replace its
 * sections and chunks. Derby commits first; the index step catches up later.
 *
 * <p>Counts the changed/unchanged outcomes into the step execution context so
 * the post-job digest reports what this run really wrote.
 */
public class DocumentIngestWriter implements ItemWriter<IngestOutcome>, StepExecutionListener {

    private final DocumentRepository documents;
    private final SectionRepository sections;
    private final ChunkRepository chunks;
    private final DocumentAssetRepository assets;
    private final long writePauseMs;
    private final IngestProgressTracker progress;
    private StepExecution stepExecution;

    public DocumentIngestWriter(DocumentRepository documents, SectionRepository sections,
            ChunkRepository chunks, long writePauseMs) {
        this(documents, sections, chunks, null, writePauseMs, null);
    }

    public DocumentIngestWriter(DocumentRepository documents, SectionRepository sections,
            ChunkRepository chunks, long writePauseMs, IngestProgressTracker progress) {
        this(documents, sections, chunks, null, writePauseMs, progress);
    }

    public DocumentIngestWriter(DocumentRepository documents, SectionRepository sections,
            ChunkRepository chunks, DocumentAssetRepository assets, long writePauseMs,
            IngestProgressTracker progress) {
        this.documents = documents;
        this.sections = sections;
        this.chunks = chunks;
        this.assets = assets;
        this.writePauseMs = Math.max(0, writePauseMs);
        this.progress = progress;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        this.stepExecution = stepExecution;
    }

    @Override
    public void write(org.springframework.batch.item.Chunk<? extends IngestOutcome> items) throws Exception {
        for (IngestOutcome item : items) {
            if (item instanceof UnchangedDocument unchanged) {
                documents.markUnchanged(unchanged.document().id(), Instant.now());
                increment(IngestDigest.UNCHANGED_KEY);
                advance(unchanged.document().title());
            } else if (item instanceof ChangedDocument changed) {
                writeChanged(changed);
                increment(IngestDigest.CHANGED_KEY);
                advance(changed.document().title());
                pause();
            }
        }
    }

    private void advance(String title) {
        if (progress != null) {
            progress.message(title == null ? "" : "Processed " + title);
            progress.advance(1);
        }
    }

    private void increment(String key) {
        if (stepExecution == null) {
            return;
        }
        var context = stepExecution.getExecutionContext();
        Object value = context.get(key);
        int current = value instanceof Number number ? number.intValue() : 0;
        context.putInt(key, current + 1);
    }

    private void writeChanged(ChangedDocument changed) throws InterruptedException {
        DocumentRecord document = changed.document();
        long docId = document.id();
        Instant now = Instant.now();
        long rev = documents.nextRev();
        documents.replaceContent(
                docId,
                changed.normDoc().title(),
                changed.normDoc().product(),
                changed.normDoc().productVersion(),
                changed.normDoc().lang(),
                changed.mime(),
                changed.contentHash(),
                changed.etag(),
                changed.lastModified(),
                changed.rawPath(),
                rev,
                now);

        chunks.deleteByDocId(docId);
        sections.deleteByDocId(docId);
        if (assets != null) {
            assets.replaceForDoc(docId, changed.assets());
        }
        List<String> headingPaths = HeadingPaths.compute(changed.normDoc());
        Map<Integer, Long> sectionIds = insertSections(docId, changed.normDoc().sections(),
                headingPaths, sectionOrdinalsWithChunks(changed.chunks()));

        for (ChunkDraft draft : changed.chunks()) {
            String chunkHash = Hashes.sha256Hex(
                    draft.text() + "\n" + draft.headingPath() + "\n" + changed.normDoc().product());
            chunks.insert(new ChunkRecord(
                    0L,
                    docId,
                    sectionIds.get(draft.sectionOrdinal()),
                    draft.ordinal(),
                    draft.text(),
                    draft.tokenCount(),
                    chunkHash,
                    draft.kind(),
                    draft.lineStart(),
                    draft.lineEnd(),
                    draft.pageFrom(),
                    draft.pageTo(),
                    draft.sourceLineStart(),
                    draft.sourceLineEnd(),
                    draft.presentation()));
        }
    }

    private static Set<Integer> sectionOrdinalsWithChunks(List<ChunkDraft> chunks) {
        Set<Integer> ordinals = new HashSet<>();
        for (ChunkDraft chunk : chunks) {
            ordinals.add(chunk.sectionOrdinal());
        }
        return ordinals;
    }

    /**
     * Persists only sections that own at least one chunk.
     *
     * <p>A section without chunks cannot be retrieved and renders as an empty
     * heading in the reader (document 113 had a chunkless section 0 "Page 1").
     * The stored {@code ordinal} stays the original index in
     * {@link org.example.kb.domain.norm.NormDoc#sections()} so existing citations
     * and {@code section_ordinal} links remain valid. A skipped section is not
     * pushed onto the parent stack, so its children attach to the nearest
     * persisted ancestor instead of disappearing.
     */
    private Map<Integer, Long> insertSections(long docId, List<NormSection> normSections,
            List<String> headingPaths, Set<Integer> populated) {
        Map<Integer, Long> ids = new HashMap<>();
        Deque<SectionRecord> stack = new ArrayDeque<>();
        for (int ordinal = 0; ordinal < normSections.size(); ordinal++) {
            NormSection section = normSections.get(ordinal);
            while (!stack.isEmpty() && stack.peek().level() >= section.level()) {
                stack.pop();
            }
            if (!populated.contains(ordinal)) {
                continue;
            }
            Long parentId = stack.isEmpty() ? null : stack.peek().id();
            String headingPath = headingPaths.get(ordinal);
            if (headingPath.length() > 2000) {
                headingPath = headingPath.substring(0, 2000);
            }
            SectionRecord stored = new SectionRecord(
                    0L,
                    docId,
                    parentId,
                    ordinal,
                    section.level(),
                    headingPath,
                    section.anchor(),
                    section.pageFrom(),
                    section.pageTo());
            long id = sections.insert(stored);
            ids.put(ordinal, id);
            stack.push(new SectionRecord(id, docId, parentId, ordinal, section.level(), headingPath,
                    section.anchor(), section.pageFrom(), section.pageTo()));
        }
        return ids;
    }

    private void pause() throws InterruptedException {
        if (writePauseMs > 0) {
            Thread.sleep(writePauseMs);
        }
    }
}
