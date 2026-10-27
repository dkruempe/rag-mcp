package org.example.kb.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SectionRecord;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SectionRepository;
import org.springframework.stereotype.Service;

@Service
public class DocumentService {

    private final DocumentRepository documents;
    private final SectionRepository sections;
    private final ChunkRepository chunks;

    public DocumentService(DocumentRepository documents, SectionRepository sections, ChunkRepository chunks) {
        this.documents = documents;
        this.sections = sections;
        this.chunks = chunks;
    }

    public Optional<DocumentDetail> get(long docId, Integer sectionOrdinal, int maxTokens) {
        Optional<DocumentRecord> document = documents.findById(docId);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        List<SectionRecord> sectionRecords = sections.findByDocId(docId);
        List<ChunkRecord> chunkRecords = chunks.findByDocId(docId);
        Map<Long, List<ChunkRecord>> chunksBySection = chunkRecords.stream()
                .filter(chunk -> chunk.sectionId() != null)
                .collect(Collectors.groupingBy(ChunkRecord::sectionId));

        List<SectionDetail> details = new ArrayList<>();
        int budget = Math.max(100, maxTokens);
        for (SectionRecord section : sectionRecords) {
            if (sectionOrdinal != null && section.ordinal() != sectionOrdinal) {
                continue;
            }
            List<ChunkRecord> sectionChunks = chunksBySection.getOrDefault(section.id(), List.of());
            List<ChunkRecord> selected = new ArrayList<>();
            for (ChunkRecord chunk : sectionChunks) {
                if (budget <= 0) {
                    break;
                }
                selected.add(chunk);
                budget -= approxTokens(chunk.text());
            }
            details.add(new SectionDetail(section, List.copyOf(selected)));
            if (budget <= 0) {
                break;
            }
        }
        return Optional.of(new DocumentDetail(document.get(), List.copyOf(details)));
    }

    /**
     * Section ordinal that contains the given line range. Used by deep links
     * from search hits so the document view can jump to a section that lies
     * beyond the default token budget.
     */
    public Optional<Integer> sectionForLines(long docId, int lineStart, int lineEnd) {
        List<SectionRecord> sectionRecords = sections.findByDocId(docId);
        java.util.Map<Long, Integer> ordinalBySection = new java.util.HashMap<>();
        for (SectionRecord section : sectionRecords) {
            ordinalBySection.put(section.id(), section.ordinal());
        }
        for (ChunkRecord chunk : chunks.findByDocId(docId)) {
            if (chunk.sectionId() == null) {
                continue;
            }
            boolean overlaps = chunk.lineStart() <= lineEnd && chunk.lineEnd() >= lineStart;
            if (overlaps) {
                Integer ordinal = ordinalBySection.get(chunk.sectionId());
                if (ordinal != null) {
                    return Optional.of(ordinal);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves a cited chunk so the reader can render it even when it sits far
     * beyond the token budget of a huge section. The returned section always
     * contains the target chunk; {@code section} is {@code null} when the chunk
     * has no section, in which case the renderer shows a standalone passage.
     */
    public Optional<ChunkFocus> getChunkFocus(long docId, long chunkId, int maxTokens) {
        Optional<DocumentRecord> document = documents.findById(docId);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        Optional<ChunkRecord> found = chunks.findById(chunkId);
        if (found.isEmpty() || found.get().docId() != docId) {
            return Optional.empty();
        }
        ChunkRecord target = found.get();
        SectionRecord section = target.sectionId() == null
                ? null
                : sections.findByDocId(docId).stream()
                        .filter(candidate -> candidate.id() == target.sectionId())
                        .findFirst()
                        .orElse(null);
        if (section == null) {
            return Optional.of(new ChunkFocus(document.get(), null, target));
        }

        List<ChunkRecord> sectionChunks = chunks.findByDocId(docId).stream()
                .filter(chunk -> chunk.sectionId() != null && chunk.sectionId() == section.id())
                .sorted(Comparator.comparingInt(ChunkRecord::ordinal)
                        .thenComparingLong(ChunkRecord::id))
                .toList();
        int targetIndex = indexOf(sectionChunks, target);

        int budget = Math.max(100, maxTokens);
        List<ChunkRecord> selected = new ArrayList<>();
        selected.add(target);
        budget -= approxTokens(target.text());
        for (int i = targetIndex + 1;
                targetIndex >= 0 && i < sectionChunks.size() && budget > 0; i++) {
            ChunkRecord chunk = sectionChunks.get(i);
            int cost = approxTokens(chunk.text());
            if (cost > budget) {
                break;
            }
            selected.add(chunk);
            budget -= cost;
        }
        for (int i = targetIndex - 1; i >= 0 && budget > 0; i--) {
            ChunkRecord chunk = sectionChunks.get(i);
            int cost = approxTokens(chunk.text());
            if (cost > budget) {
                continue;
            }
            selected.add(chunk);
            budget -= cost;
        }
        selected.sort(Comparator.comparingInt(ChunkRecord::ordinal)
                .thenComparingLong(ChunkRecord::id));
        return Optional.of(new ChunkFocus(document.get(),
                new SectionDetail(section, List.copyOf(selected)), target));
    }

    /**
     * Legacy {@code ?lines=Lx-Ly} deep links carry no chunk id. Resolve the
     * cited chunk by an exact line match first and then by the greatest
     * overlap, with a deterministic ordinal/id tie-break.
     */
    public Optional<ChunkRecord> chunkForLines(long docId, int lineStart, int lineEnd) {
        List<ChunkRecord> chunkRecords = chunks.findByDocId(docId);
        Optional<ChunkRecord> exact = chunkRecords.stream()
                .filter(chunk -> chunk.lineStart() == lineStart && chunk.lineEnd() == lineEnd)
                .min(Comparator.comparingInt(ChunkRecord::ordinal)
                        .thenComparingLong(ChunkRecord::id));
        if (exact.isPresent()) {
            return exact;
        }
        return chunkRecords.stream()
                .filter(chunk -> overlap(chunk, lineStart, lineEnd) > 0)
                .min(Comparator.<ChunkRecord>comparingInt(
                                chunk -> overlap(chunk, lineStart, lineEnd))
                        .reversed()
                        .thenComparingInt(ChunkRecord::ordinal)
                        .thenComparingLong(ChunkRecord::id));
    }

    private static int indexOf(List<ChunkRecord> chunkRecords, ChunkRecord target) {
        for (int i = 0; i < chunkRecords.size(); i++) {
            if (chunkRecords.get(i).id() == target.id()) {
                return i;
            }
        }
        return -1;
    }

    private static int overlap(ChunkRecord chunk, int lineStart, int lineEnd) {
        int start = Math.max(chunk.lineStart(), lineStart);
        int end = Math.min(chunk.lineEnd(), lineEnd);
        return end >= start ? end - start + 1 : 0;
    }

    private static int approxTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(text.replaceAll("\\s+", "").length() / 4.0));
    }

    public record DocumentDetail(DocumentRecord document, List<SectionDetail> sections) {
    }

    public record SectionDetail(SectionRecord section, List<ChunkRecord> chunks) {
    }

    /** Cited chunk plus the section body rendered around it; section may be null. */
    public record ChunkFocus(DocumentRecord document, SectionDetail section, ChunkRecord chunk) {
    }
}
