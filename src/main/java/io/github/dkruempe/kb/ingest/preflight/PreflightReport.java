package io.github.dkruempe.kb.ingest.preflight;

import java.util.List;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.SourceKind;

/**
 * Read-only result of a preflight run. Nothing in this report implies a Derby,
 * Lucene or blob write; it only describes what fetch -> parse -> chunk would
 * produce.
 */
public record PreflightReport(
        int limit,
        int previewChunks,
        List<SourcePreflight> sources) {

    public PreflightReport {
        sources = List.copyOf(sources);
    }

    public int candidatesDiscovered() {
        return sources.stream().mapToInt(SourcePreflight::candidatesDiscovered).sum();
    }

    public int candidatesInspected() {
        return sources.stream().mapToInt(SourcePreflight::candidatesInspected).sum();
    }

    public int documentsOk() {
        return sources.stream().mapToInt(SourcePreflight::ok).sum();
    }

    public int documentsErrors() {
        return sources.stream().mapToInt(SourcePreflight::errors).sum();
    }

    public int chunks() {
        return sources.stream().mapToInt(SourcePreflight::chunks).sum();
    }

    public int sections() {
        return sources.stream().mapToInt(SourcePreflight::sections).sum();
    }

    public record SourcePreflight(
            SourceKind kind,
            String name,
            int candidatesDiscovered,
            int candidatesInspected,
            int ok,
            int errors,
            int chunks,
            int sections,
            List<DocumentPreflight> documents) {

        public SourcePreflight {
            documents = List.copyOf(documents);
        }
    }

    public record DocumentPreflight(
            String title,
            String externalId,
            String mime,
            boolean ok,
            String error,
            int chunks,
            int sections,
            int tokens,
            List<ChunkPreview> previews) {

        public DocumentPreflight {
            previews = List.copyOf(previews);
        }
    }

    public record ChunkPreview(
            int ordinal,
            int lineStart,
            int lineEnd,
            ChunkKind kind,
            int tokens,
            String headingPath,
            String text) {
    }
}
