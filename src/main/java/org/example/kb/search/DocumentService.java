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
        return read(docId, sectionOrdinal, null, null, null, maxTokens, true)
                .map(read -> new DocumentDetail(read.document(), read.sections()));
    }

    /**
     * Read a whole section range or a single cited chunk with explicit truncation
     * metadata.
     *
     * <p>Focus resolution order: {@code chunkId} (it must belong to {@code docId},
     * otherwise the result is empty), then {@code lineStart}/{@code lineEnd} via
     * {@link #chunkForLines}, then {@code sectionOrdinal}, then the document start.
     * With a resolved focus chunk the focus chunk is always returned even when it
     * alone exceeds the budget; neighbours are added only while the budget allows.
     * Sectionless focus chunks are returned through {@code standaloneChunks}
     * because {@link SectionDetail} requires a section.
     *
     * @param maxTokens       approximate token budget (chars/4), minimum 100
     * @param includeNeighbors add adjacent chunks in ordinal order around the focus
     */
    public Optional<DocumentRead> read(long docId, Integer sectionOrdinal, Long chunkId,
            Integer lineStart, Integer lineEnd, int maxTokens, boolean includeNeighbors) {
        Optional<DocumentRecord> document = documents.findById(docId);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        List<SectionRecord> sectionRecords = sections.findByDocId(docId);
        List<ChunkRecord> chunkRecords = chunks.findByDocId(docId);
        int totalSections = sectionRecords.size();
        int totalChunks = chunkRecords.size();
        int budget = Math.max(100, maxTokens);

        ChunkRecord focus = null;
        if (chunkId != null) {
            Optional<ChunkRecord> found = chunks.findById(chunkId);
            if (found.isEmpty() || found.get().docId() != docId) {
                return Optional.empty();
            }
            focus = found.get();
        } else if (lineStart != null && lineEnd != null) {
            focus = chunkForLines(docId, lineStart, lineEnd).orElse(null);
        }

        if (focus != null) {
            return Optional.of(focusRead(document.get(), sectionRecords, chunkRecords, focus,
                    budget, includeNeighbors, totalSections, totalChunks));
        }
        return Optional.of(sectionRead(document.get(), sectionRecords, chunkRecords,
                sectionOrdinal, budget, totalSections, totalChunks));
    }

    private DocumentRead focusRead(DocumentRecord document, List<SectionRecord> sectionRecords,
            List<ChunkRecord> chunkRecords, ChunkRecord focus, int budget,
            boolean includeNeighbors, int totalSections, int totalChunks) {
        List<ChunkRecord> selected = new ArrayList<>();
        selected.add(focus);
        int remaining = budget - approxTokens(focus.text());
        boolean truncated = false;
        if (includeNeighbors) {
            List<ChunkRecord> ordered = new ArrayList<>(chunkRecords);
            ordered.sort(Comparator.comparingInt(ChunkRecord::ordinal)
                    .thenComparingLong(ChunkRecord::id));
            int index = indexOf(ordered, focus);
            if (index >= 0) {
                int after = index + 1;
                int before = index - 1;
                boolean takeAfter = true;
                while (after < ordered.size() || before >= 0) {
                    ChunkRecord candidate;
                    if (takeAfter && after < ordered.size()) {
                        candidate = ordered.get(after++);
                    } else if (!takeAfter && before >= 0) {
                        candidate = ordered.get(before--);
                    } else if (after < ordered.size()) {
                        candidate = ordered.get(after++);
                    } else {
                        candidate = ordered.get(before--);
                    }
                    takeAfter = !takeAfter;
                    int cost = approxTokens(candidate.text());
                    if (cost > remaining) {
                        truncated = true;
                        continue;
                    }
                    selected.add(candidate);
                    remaining -= cost;
                }
            }
        }
        selected.sort(Comparator.comparingInt(ChunkRecord::ordinal)
                .thenComparingLong(ChunkRecord::id));
        SectionRecord focusSection = focus.sectionId() == null ? null
                : sectionRecords.stream()
                        .filter(candidate -> candidate.id() == focus.sectionId())
                        .findFirst()
                        .orElse(null);
        List<SectionDetail> sectionsOut;
        List<ChunkRecord> standalone;
        if (focusSection == null) {
            sectionsOut = List.of();
            standalone = List.copyOf(selected);
        } else {
            sectionsOut = List.of(new SectionDetail(focusSection, List.copyOf(selected)));
            standalone = List.of();
        }
        return new DocumentRead(document, sectionsOut, truncated, null, totalSections,
                selected.size(), totalChunks, focus, standalone);
    }

    private DocumentRead sectionRead(DocumentRecord document, List<SectionRecord> sectionRecords,
            List<ChunkRecord> chunkRecords, Integer sectionOrdinal, int budget,
            int totalSections, int totalChunks) {
        Map<Long, List<ChunkRecord>> chunksBySection = chunkRecords.stream()
                .filter(chunk -> chunk.sectionId() != null)
                .collect(Collectors.groupingBy(ChunkRecord::sectionId));
        List<SectionRecord> candidates = sectionOrdinal == null
                ? sectionRecords
                : sectionRecords.stream()
                        .filter(section -> section.ordinal() == sectionOrdinal)
                        .toList();

        List<SectionDetail> details = new ArrayList<>();
        boolean truncated = false;
        Integer nextSectionOrdinal = null;
        int remaining = budget;
        for (int i = 0; i < candidates.size(); i++) {
            SectionRecord section = candidates.get(i);
            List<ChunkRecord> sectionChunks = chunksBySection.getOrDefault(section.id(), List.of());
            List<ChunkRecord> selected = new ArrayList<>();
            for (ChunkRecord chunk : sectionChunks) {
                if (remaining <= 0) {
                    truncated = true;
                    break;
                }
                selected.add(chunk);
                remaining -= approxTokens(chunk.text());
            }
            details.add(new SectionDetail(section, List.copyOf(selected)));
            if (remaining <= 0) {
                if (i + 1 < candidates.size()) {
                    truncated = true;
                    nextSectionOrdinal = candidates.get(i + 1).ordinal();
                }
                break;
            }
        }
        int returnedChunks = details.stream().mapToInt(detail -> detail.chunks().size()).sum();
        return new DocumentRead(document, List.copyOf(details), truncated, nextSectionOrdinal,
                totalSections, returnedChunks, totalChunks, null, List.of());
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

    /**
     * A token-budgeted document read. {@code sections} is the web-reader shape;
     * sectionless focus chunks arrive through {@code standaloneChunks} instead
     * because {@link SectionDetail} needs a section. {@code truncated} is true
     * when the budget dropped content, and {@code nextSectionOrdinal} names the
     * first section that did not fit (section mode only).
     */
    public record DocumentRead(DocumentRecord document, List<SectionDetail> sections,
            boolean truncated, Integer nextSectionOrdinal, int totalSections,
            int returnedChunks, int totalChunks, ChunkRecord focusChunk,
            List<ChunkRecord> standaloneChunks) {
    }

    public record SectionDetail(SectionRecord section, List<ChunkRecord> chunks) {
    }

    /** Cited chunk plus the section body rendered around it; section may be null. */
    public record ChunkFocus(DocumentRecord document, SectionDetail section, ChunkRecord chunk) {
    }
}
