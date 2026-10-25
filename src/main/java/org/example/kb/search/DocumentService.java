package org.example.kb.search;

import java.util.ArrayList;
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
}
