package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import org.springframework.stereotype.Service;

@Service
public class DocumentService {

    /**
     * Hard bound for a focus read: at most this many chunks on each side of the
     * cited chunk, in ordinal order. The token budget can only shrink the window.
     */
    private static final int NEIGHBOR_WINDOW = 2;

    private static final Comparator<ChunkRecord> CHUNK_ORDER = Comparator
            .comparingInt(ChunkRecord::ordinal)
            .thenComparingLong(ChunkRecord::id);

    private final DocumentRepository documents;
    private final SectionRepository sections;
    private final ChunkRepository chunks;

    public DocumentService(DocumentRepository documents, SectionRepository sections, ChunkRepository chunks) {
        this.documents = documents;
        this.sections = sections;
        this.chunks = chunks;
    }

    /**
     * Web-reader outline: every section is kept, including sections that carry
     * no chunks, so the navigation can still show the heading hierarchy. An
     * unknown {@code sectionOrdinal} yields an empty section list instead of an
     * error because deep links must fall back rather than 404.
     */
    public Optional<DocumentDetail> get(long docId, Integer sectionOrdinal, int maxTokens) {
        return read(docId, sectionOrdinal, null, null, null, maxTokens, true, false, false)
                .map(read -> new DocumentDetail(read.document(), read.sections()));
    }

    /**
     * Read a whole section range or a single cited chunk with explicit truncation
     * metadata.
     *
     * <p>Focus resolution order: {@code chunkId} (it must belong to {@code docId},
     * otherwise the result is empty), then {@code lineStart}/{@code lineEnd} via
     * {@link #chunkForLines}, then {@code sectionOrdinal}, then the document start.
     * The MCP entry point {@link #readForTool} rejects a line range that matches no
     * chunk instead of falling back to the document start.
     * With a resolved focus chunk the focus chunk is always returned even when it
     * alone exceeds the budget; neighbours are added only while the budget allows.
     * The neighbour window is bounded to {@link #NEIGHBOR_WINDOW} chunks on each
     * side of the focus in ordinal order, so a large budget cannot pull chunks
     * from distant sections into the read. Each returned chunk is grouped under
     * its own section rather than the focus section.
     *
     * <p>When a focus read is truncated, {@link DocumentRead#nextChunkId()} names
     * the first chunk after the focus in ordinal order that the budget dropped (or
     * the first omitted chunk when nothing follows the focus), so a chained read
     * with that chunk id always has somewhere to continue. A section read reports
     * {@link DocumentRead#nextSectionOrdinal()} for a section that was not started
     * and {@link DocumentRead#nextChunkId()} for the first chunk inside the
     * candidate sections that the budget dropped. An explicit
     * {@code sectionOrdinal} outside the document's sections raises
     * {@link UnknownSectionException}; sections without chunks are skipped by the
     * default read but returned (with zero chunks) when named explicitly.
     *
     * @param maxTokens       approximate token budget (chars/4), minimum 100
     * @param includeNeighbors add up to {@link #NEIGHBOR_WINDOW} adjacent chunks on
     *                        each side in ordinal order, interleaved before and
     *                        after the focus chunk, while the budget allows
     */
    public Optional<DocumentRead> read(long docId, Integer sectionOrdinal, Long chunkId,
            Integer lineStart, Integer lineEnd, int maxTokens, boolean includeNeighbors) {
        return read(docId, sectionOrdinal, chunkId, lineStart, lineEnd, maxTokens,
                includeNeighbors, true, true);
    }

    /**
     * MCP read with explicit selector validation. Unlike {@link #read}, an
     * unknown document, an unknown/foreign chunk or a line range that cannot
     * match any chunk is an error instead of an empty result. A line range that
     * lies outside {@code 1..maxLine} or intersects no chunk never falls back to
     * the document start, because a caller that trusts the line citation would
     * then quote the wrong passage.
     */
    public Optional<DocumentRead> readForTool(long docId, Integer sectionOrdinal, Long chunkId,
            Integer lineStart, Integer lineEnd, int maxTokens, boolean includeNeighbors) {
        if (documents.findById(docId).isEmpty()) {
            throw new UnknownDocumentException(docId);
        }
        if (chunkId != null) {
            Optional<ChunkRecord> found = chunks.findById(chunkId);
            if (found.isEmpty() || found.get().docId() != docId) {
                throw new UnknownChunkException(docId, chunkId);
            }
        } else if (lineStart != null && lineEnd != null) {
            validateLineRange(docId, lineStart, lineEnd);
        }
        return read(docId, sectionOrdinal, chunkId, lineStart, lineEnd, maxTokens,
                includeNeighbors, true, true);
    }

    private void validateLineRange(long docId, int lineStart, int lineEnd) {
        // Bounds only, no chunk bodies: the full read below still loads them once.
        ChunkRepository.LineBounds bounds = chunks.lineBounds(docId, lineStart, lineEnd);
        if (bounds.maxLine() == 0 || lineStart < 1 || lineEnd > bounds.maxLine()
                || bounds.overlappingChunks() == 0) {
            throw new LinesOutOfRangeException(docId, lineStart, lineEnd, bounds.minLine(),
                    bounds.maxLine());
        }
    }

    private Optional<DocumentRead> read(long docId, Integer sectionOrdinal, Long chunkId,
            Integer lineStart, Integer lineEnd, int maxTokens, boolean includeNeighbors,
            boolean validateSection, boolean skipEmptySections) {
        Optional<DocumentRecord> document = documents.findById(docId);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        List<SectionRecord> sectionRecords = sections.findByDocId(docId);
        List<ChunkRecord> chunkRecords = chunks.findByDocId(docId);
        int totalSections = sectionRecords.size();
        int totalChunks = chunkRecords.size();
        int budget = Math.max(100, maxTokens);
        List<SectionInfo> overview = sectionOverview(sectionRecords, chunkRecords);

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
                    budget, includeNeighbors, totalSections, totalChunks, overview));
        }
        if (validateSection && sectionOrdinal != null
                && sectionRecords.stream().noneMatch(section -> section.ordinal() == sectionOrdinal)) {
            throw new UnknownSectionException(docId, sectionOrdinal, totalSections,
                    sectionRecords.stream().map(SectionRecord::ordinal).toList());
        }
        return Optional.of(sectionRead(document.get(), sectionRecords, chunkRecords,
                sectionOrdinal, budget, totalSections, totalChunks, skipEmptySections, overview));
    }

    private DocumentRead focusRead(DocumentRecord document, List<SectionRecord> sectionRecords,
            List<ChunkRecord> chunkRecords, ChunkRecord focus, int budget,
            boolean includeNeighbors, int totalSections, int totalChunks,
            List<SectionInfo> overview) {
        List<ChunkRecord> ordered = new ArrayList<>(chunkRecords);
        ordered.sort(CHUNK_ORDER);
        int index = indexOf(ordered, focus);
        List<ChunkRecord> selected = new ArrayList<>();
        selected.add(focus);
        int remaining = budget - approxTokens(focus.text());
        boolean truncated = includeNeighbors && index >= 0
                && addNeighbours(ordered, index, remaining, selected);
        Long nextChunkId = truncated ? firstOmittedAfter(ordered, index, selected) : null;
        selected.sort(CHUNK_ORDER);
        List<SectionDetail> sectionsOut = new ArrayList<>();
        List<ChunkRecord> standalone = new ArrayList<>();
        groupBySection(sectionRecords, selected, sectionsOut, standalone);
        return new DocumentRead(document, List.copyOf(sectionsOut), truncated, null, totalSections,
                selected.size(), totalChunks, focus, List.copyOf(standalone), nextChunkId, overview);
    }

    /**
     * Adds at most {@link #NEIGHBOR_WINDOW} chunks on each side of the focus,
     * alternately after and before it, while the token budget allows. The window
     * is a hard bound; the budget can only remove chunks from it.
     *
     * @return {@code true} when the budget dropped a chunk inside the window
     */
    private static boolean addNeighbours(List<ChunkRecord> ordered, int focusIndex, int budget,
            List<ChunkRecord> selected) {
        int after = focusIndex + 1;
        int before = focusIndex - 1;
        int takenAfter = 0;
        int takenBefore = 0;
        int remaining = budget;
        boolean takeAfter = true;
        boolean truncated = false;
        while (takenAfter < NEIGHBOR_WINDOW || takenBefore < NEIGHBOR_WINDOW) {
            boolean canTakeAfter = takenAfter < NEIGHBOR_WINDOW && after < ordered.size();
            boolean canTakeBefore = takenBefore < NEIGHBOR_WINDOW && before >= 0;
            if (!canTakeAfter && !canTakeBefore) {
                break;
            }
            ChunkRecord candidate;
            if ((takeAfter && canTakeAfter) || !canTakeBefore) {
                candidate = ordered.get(after++);
                takenAfter++;
            } else {
                candidate = ordered.get(before--);
                takenBefore++;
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
        return truncated;
    }

    /**
     * Groups the selected chunks under their own sections, ordered by section
     * ordinal and then by chunk ordinal. Chunks without a section (or whose
     * section row is missing) become standalone passages so nothing is rendered
     * under a foreign heading.
     */
    private static void groupBySection(List<SectionRecord> sectionRecords,
            List<ChunkRecord> selected, List<SectionDetail> sectionsOut,
            List<ChunkRecord> standalone) {
        Map<Long, SectionRecord> sectionById = new HashMap<>();
        for (SectionRecord section : sectionRecords) {
            sectionById.putIfAbsent(section.id(), section);
        }
        Map<Long, List<ChunkRecord>> chunksBySection = new LinkedHashMap<>();
        for (ChunkRecord chunk : selected) {
            Long sectionId = chunk.sectionId();
            if (sectionId == null || !sectionById.containsKey(sectionId)) {
                standalone.add(chunk);
            } else {
                chunksBySection.computeIfAbsent(sectionId, key -> new ArrayList<>()).add(chunk);
            }
        }
        chunksBySection.entrySet().stream()
                .sorted(Comparator
                        .comparingInt((Map.Entry<Long, List<ChunkRecord>> entry) ->
                                sectionById.get(entry.getKey()).ordinal())
                        .thenComparingLong(entry -> entry.getKey()))
                .forEach(entry -> sectionsOut.add(new SectionDetail(
                        sectionById.get(entry.getKey()), List.copyOf(entry.getValue()))));
    }

    /**
     * First omitted chunk after the focus in ordinal order, so paging continues
     * strictly forward. When nothing after the focus was dropped (the focus is the
     * document's last chunk), fall back to the first omitted chunk in ordinal
     * order; a truncated window then still has a continuation instead of ending in
     * a dead end.
     */
    private static Long firstOmittedAfter(List<ChunkRecord> ordered, int focusIndex,
            List<ChunkRecord> selected) {
        Set<Long> selectedIds = selected.stream().map(ChunkRecord::id).collect(Collectors.toSet());
        if (focusIndex < 0) {
            return null;
        }
        for (int i = focusIndex + 1; i < ordered.size(); i++) {
            ChunkRecord candidate = ordered.get(i);
            if (!selectedIds.contains(candidate.id())) {
                return candidate.id();
            }
        }
        for (int i = 0; i < ordered.size(); i++) {
            ChunkRecord candidate = ordered.get(i);
            if (!selectedIds.contains(candidate.id())) {
                return candidate.id();
            }
        }
        return null;
    }

    private DocumentRead sectionRead(DocumentRecord document, List<SectionRecord> sectionRecords,
            List<ChunkRecord> chunkRecords, Integer sectionOrdinal, int budget,
            int totalSections, int totalChunks, boolean skipEmptySections,
            List<SectionInfo> overview) {
        Map<Long, List<ChunkRecord>> chunksBySection = chunkRecords.stream()
                .filter(chunk -> chunk.sectionId() != null)
                .collect(Collectors.groupingBy(ChunkRecord::sectionId));
        chunksBySection.values().forEach(sectionChunks -> sectionChunks.sort(CHUNK_ORDER));
        List<SectionRecord> candidates = sectionOrdinal == null
                ? sectionRecords.stream()
                        .filter(section -> !skipEmptySections
                                || !chunksBySection.getOrDefault(section.id(), List.of()).isEmpty())
                        .toList()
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
                    break;
                }
                selected.add(chunk);
                remaining -= approxTokens(chunk.text());
            }
            details.add(new SectionDetail(section, List.copyOf(selected)));
            if (selected.size() < sectionChunks.size()) {
                truncated = true;
            }
            if (remaining <= 0) {
                if (i + 1 < candidates.size()) {
                    truncated = true;
                    nextSectionOrdinal = candidates.get(i + 1).ordinal();
                }
                break;
            }
        }
        int returnedChunks = details.stream().mapToInt(detail -> detail.chunks().size()).sum();
        Long nextChunkId = truncated
                ? firstUnselected(candidates, chunksBySection, details)
                : null;
        return new DocumentRead(document, List.copyOf(details), truncated, nextSectionOrdinal,
                totalSections, returnedChunks, totalChunks, null, List.of(), nextChunkId, overview);
    }

    /**
     * Discoverable section list: ordinal, heading and chunk count for every
     * stored section, ordered by ordinal (the stored ordinal is the original
     * document ordinal, so gaps are real and must stay visible).
     */
    private static List<SectionInfo> sectionOverview(List<SectionRecord> sectionRecords,
            List<ChunkRecord> chunkRecords) {
        Map<Long, Integer> chunksBySection = new HashMap<>();
        for (ChunkRecord chunk : chunkRecords) {
            if (chunk.sectionId() != null) {
                chunksBySection.merge(chunk.sectionId(), 1, Integer::sum);
            }
        }
        return sectionRecords.stream()
                .sorted(Comparator.comparingInt(SectionRecord::ordinal)
                        .thenComparingLong(SectionRecord::id))
                .map(section -> {
                    int chunks = chunksBySection.getOrDefault(section.id(), 0);
                    return new SectionInfo(section.ordinal(), section.level(),
                            section.headingPath(), chunks, chunks == 0);
                })
                .toList();
    }

    /**
     * First chunk in document order (candidate section order, then chunk
     * ordinal) that the read did not return, so a section read truncated by the
     * budget always has a continuation instead of ending in a dead end.
     */
    private static Long firstUnselected(List<SectionRecord> candidates,
            Map<Long, List<ChunkRecord>> chunksBySection, List<SectionDetail> details) {
        Set<Long> returned = new HashSet<>();
        for (SectionDetail detail : details) {
            for (ChunkRecord chunk : detail.chunks()) {
                returned.add(chunk.id());
            }
        }
        for (SectionRecord section : candidates) {
            for (ChunkRecord chunk : chunksBySection.getOrDefault(section.id(), List.of())) {
                if (!returned.contains(chunk.id())) {
                    return chunk.id();
                }
            }
        }
        return null;
    }

    /**
     * Section ordinal that contains the given line range. Used by deep links
     * from search hits so the document view can jump to a section that lies
     * beyond the default token budget.
     */
    /**
     * "More from this section" plus the adjacent sections of a document.
     *
     * <p>{@code alsoIn} is the ordered remainder of the requested section
     * (chunks not already returned), so a caller can continue reading the same
     * section without paging the whole document. {@code neighbours} are the
     * sections immediately before and after it; empty sections are included so
     * the caller sees the gap instead of a silently skipped ordinal.</p>
     */
    public SectionContext sectionContext(long docId, Integer sectionOrdinal,
            Collection<Long> returnedChunkIds, int limit) {
        if (sectionOrdinal == null) {
            return SectionContext.EMPTY;
        }
        int max = Math.max(1, limit);
        Set<Long> returned = returnedChunkIds == null ? Set.of()
                : new HashSet<>(returnedChunkIds);
        List<ChunkRecord> documentChunks = chunks.findByDocId(docId);
        List<SectionRecord> ordered = new ArrayList<>(sections.findByDocId(docId));
        ordered.sort(Comparator.comparingInt(SectionRecord::ordinal));
        SectionRecord requested = null;
        for (SectionRecord section : ordered) {
            if (section.ordinal() == sectionOrdinal) {
                requested = section;
                break;
            }
        }
        if (requested == null) {
            return SectionContext.EMPTY;
        }
        Long sectionId = requested.id();
        List<ChunkRecord> sameSection = documentChunks.stream()
                .filter(chunk -> sectionId.equals(chunk.sectionId()))
                .sorted(CHUNK_ORDER)
                .toList();
        List<Long> alsoIn = new ArrayList<>();
        for (ChunkRecord chunk : sameSection) {
            if (alsoIn.size() >= max) {
                break;
            }
            if (!returned.contains(chunk.id())) {
                alsoIn.add(chunk.id());
            }
        }
        List<NeighbourSection> neighbours = new ArrayList<>(2);
        for (SectionRecord section : ordered) {
            if (section.ordinal() == sectionOrdinal - 1 || section.ordinal() == sectionOrdinal + 1) {
                long chunkCount = documentChunks.stream()
                        .filter(chunk -> chunk.sectionId() != null
                                && chunk.sectionId() == section.id())
                        .count();
                neighbours.add(new NeighbourSection(section.ordinal(), section.level(),
                        section.headingPath(), chunkCount == 0));
            }
        }
        return new SectionContext(sectionOrdinal, List.copyOf(alsoIn), List.copyOf(neighbours),
                sameSection.size());
    }

    /** Ordered remainder of one section plus its adjacent sections. */
    public record SectionContext(Integer sectionOrdinal, List<Long> alsoIn,
            List<NeighbourSection> neighbours, int sectionChunkCount) {

        public static final SectionContext EMPTY =
                new SectionContext(null, List.of(), List.of(), 0);

        public SectionContext {
            alsoIn = alsoIn == null ? List.of() : List.copyOf(alsoIn);
            neighbours = neighbours == null ? List.of() : List.copyOf(neighbours);
        }
    }

    /** One adjacent section; {@code empty} marks a stored section without chunks. */
    public record NeighbourSection(int ordinal, int level, String headingPath, boolean empty) {
    }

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
     * sectionless focus chunks and sectionless neighbours arrive through
     * {@code standaloneChunks} instead because {@link SectionDetail} needs a
     * section. Each chunk is grouped under its own section. {@code truncated} is
     * true when the budget dropped content; {@code nextSectionOrdinal} names the
     * first section that did not start (section mode) and {@code nextChunkId}
     * names the first chunk in document order that was not returned, so a
     * truncated read always has a continuation.
     */
    public record DocumentRead(DocumentRecord document, List<SectionDetail> sections,
            boolean truncated, Integer nextSectionOrdinal, int totalSections,
            int returnedChunks, int totalChunks, ChunkRecord focusChunk,
            List<ChunkRecord> standaloneChunks, Long nextChunkId,
            List<SectionInfo> sectionOverview) {

        /** Compatibility constructor for reads without a chunk continuation. */
        public DocumentRead(DocumentRecord document, List<SectionDetail> sections,
                boolean truncated, Integer nextSectionOrdinal, int totalSections,
                int returnedChunks, int totalChunks, ChunkRecord focusChunk,
                List<ChunkRecord> standaloneChunks) {
            this(document, sections, truncated, nextSectionOrdinal, totalSections, returnedChunks,
                    totalChunks, focusChunk, standaloneChunks, null, null);
        }

        /**
         * Compatibility constructor for reads that predate the full section
         * overview: the overview is derived from the sections that were read.
         */
        public DocumentRead(DocumentRecord document, List<SectionDetail> sections,
                boolean truncated, Integer nextSectionOrdinal, int totalSections,
                int returnedChunks, int totalChunks, ChunkRecord focusChunk,
                List<ChunkRecord> standaloneChunks, Long nextChunkId) {
            this(document, sections, truncated, nextSectionOrdinal, totalSections, returnedChunks,
                    totalChunks, focusChunk, standaloneChunks, nextChunkId,
                    sections == null ? List.of() : sections.stream()
                            .filter(section -> section.section() != null)
                            .map(section -> new SectionInfo(section.section().ordinal(),
                                    section.section().level(), section.section().headingPath(),
                                    section.chunks().size(), section.chunks().isEmpty()))
                            .toList());
        }

        public DocumentRead {
            sections = sections == null ? List.of() : List.copyOf(sections);
            standaloneChunks = standaloneChunks == null ? List.of() : List.copyOf(standaloneChunks);
            sectionOverview = sectionOverview == null ? List.of() : List.copyOf(sectionOverview);
        }
    }

    /**
     * One row of the discoverable section list. {@code empty} mirrors a stored
     * section without chunks; sections that were never stored are not inventable
     * and simply absent.
     */
    public record SectionInfo(int ordinal, int level, String headingPath, int chunks,
            boolean empty) {
    }

    /**
     * Requested document does not exist. The MCP tool turns this into an
     * {@code unknown_document} error instead of conflating it with a missing
     * chunk.
     */
    public static final class UnknownDocumentException extends RuntimeException {

        private final long docId;

        public UnknownDocumentException(long docId) {
            super("No document " + docId + " found");
            this.docId = docId;
        }

        public long docId() {
            return docId;
        }
    }

    /**
     * Document exists but the requested chunk does not, or it belongs to another
     * document. The MCP tool turns this into an {@code unknown_chunk} error.
     */
    public static final class UnknownChunkException extends RuntimeException {

        private final long docId;
        private final long chunkId;

        public UnknownChunkException(long docId, long chunkId) {
            super("No chunk " + chunkId + " found in document " + docId
                    + " (the chunk does not exist or belongs to another document)");
            this.docId = docId;
            this.chunkId = chunkId;
        }

        public long docId() {
            return docId;
        }

        public long chunkId() {
            return chunkId;
        }
    }

    /**
     * Requested line range lies outside the document's indexed lines or
     * intersects no chunk. The MCP tool turns this into a
     * {@code lines_out_of_range} error that names the valid range.
     */
    public static final class LinesOutOfRangeException extends RuntimeException {

        private final long docId;
        private final int requestedStart;
        private final int requestedEnd;
        private final int minLine;
        private final int maxLine;

        public LinesOutOfRangeException(long docId, int requestedStart, int requestedEnd,
                int minLine, int maxLine) {
            super(maxLine == 0
                    ? "Line range L" + requestedStart + "-L" + requestedEnd
                            + " does not match document " + docId
                            + ": the document has no indexed lines"
                    : "Line range L" + requestedStart + "-L" + requestedEnd
                            + " does not match document " + docId
                            + ": valid range is " + minLine + ".." + maxLine);
            this.docId = docId;
            this.requestedStart = requestedStart;
            this.requestedEnd = requestedEnd;
            this.minLine = minLine;
            this.maxLine = maxLine;
        }

        public long docId() {
            return docId;
        }

        public int requestedStart() {
            return requestedStart;
        }

        public int requestedEnd() {
            return requestedEnd;
        }

        public int minLine() {
            return minLine;
        }

        public int maxLine() {
            return maxLine;
        }
    }

    /**
     * Requested section ordinal does not exist in the document. The MCP tool turns
     * this into an {@code unknown_section} error instead of pretending an empty
     * read was content.
     */
    public static final class UnknownSectionException extends RuntimeException {

        private final long docId;
        private final int requestedOrdinal;
        private final int totalSections;
        private final Integer minOrdinal;
        private final Integer maxOrdinal;
        private final List<Integer> availableOrdinals;

        /**
         * Compatibility constructor for callers that only know the count: the
         * older message assumed dense ordinals 0..n-1.
         */
        public UnknownSectionException(long docId, int requestedOrdinal, int totalSections) {
            this(docId, requestedOrdinal, totalSections, denseOrdinals(totalSections));
        }

        private static List<Integer> denseOrdinals(int totalSections) {
            List<Integer> ordinals = new ArrayList<>(Math.max(0, totalSections));
            for (int ordinal = 0; ordinal < totalSections; ordinal++) {
                ordinals.add(ordinal);
            }
            return List.copyOf(ordinals);
        }

        /**
         * Names the ordinals that really exist. Stored ordinals are original
         * document ordinals, so front-matter or empty sections can leave gaps;
         * claiming "0..n-1" sends a caller into a retry loop.
         */
        public UnknownSectionException(long docId, int requestedOrdinal, int totalSections,
                List<Integer> existingOrdinals) {
            super(message(docId, requestedOrdinal, totalSections, existingOrdinals));
            this.docId = docId;
            this.requestedOrdinal = requestedOrdinal;
            this.totalSections = totalSections;
            List<Integer> sorted = existingOrdinals == null ? List.of()
                    : existingOrdinals.stream().sorted().distinct().toList();
            this.availableOrdinals = sorted;
            this.minOrdinal = sorted.isEmpty() ? null : sorted.get(0);
            this.maxOrdinal = sorted.isEmpty() ? null : sorted.get(sorted.size() - 1);
        }

        private static String message(long docId, int requestedOrdinal, int totalSections,
                List<Integer> existingOrdinals) {
            if (totalSections == 0) {
                return "Unknown section ordinal " + requestedOrdinal + ": document " + docId
                        + " has no sections";
            }
            if (existingOrdinals == null || existingOrdinals.isEmpty()) {
                return "Unknown section ordinal " + requestedOrdinal + ": document " + docId
                        + " has " + totalSections + " sections (valid range 0.."
                        + (totalSections - 1) + ")";
            }
            int min = existingOrdinals.stream().min(Integer::compareTo).orElse(0);
            int max = existingOrdinals.stream().max(Integer::compareTo).orElse(0);
            return "Unknown section ordinal " + requestedOrdinal + ": document " + docId
                    + " has " + totalSections + " stored sections (valid range " + min
                    + ".." + max + "; use available_section_ordinals for the exact list)";
        }

        public long docId() {
            return docId;
        }

        public int requestedOrdinal() {
            return requestedOrdinal;
        }

        public int totalSections() {
            return totalSections;
        }

        public Integer minOrdinal() {
            return minOrdinal;
        }

        public Integer maxOrdinal() {
            return maxOrdinal;
        }

        public List<Integer> availableOrdinals() {
            return availableOrdinals;
        }
    }

    public record SectionDetail(SectionRecord section, List<ChunkRecord> chunks) {
    }

    /** Cited chunk plus the section body rendered around it; section may be null. */
    public record ChunkFocus(DocumentRecord document, SectionDetail section, ChunkRecord chunk) {
    }
}
