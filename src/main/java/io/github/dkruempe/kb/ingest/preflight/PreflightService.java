package io.github.dkruempe.kb.ingest.preflight;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.ingest.connector.ConnectorException;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.Discovery;
import io.github.dkruempe.kb.ingest.connector.SourceConnector;
import io.github.dkruempe.kb.ingest.parse.DocumentParser;
import io.github.dkruempe.kb.ingest.parse.ParserRegistry;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.stereotype.Service;

/**
 * Fetch -> parse -> chunk without writing anything. It deliberately uses the
 * unconditional {@link SourceConnector#fetch(SourceRecord, IngestCandidate)}
 * overload: there is no previous document row and no conditional request, so a
 * preflight always shows what the connector would return today.
 *
 * <p>This service must never depend on {@code BlobStore} or the document,
 * section or chunk repositories. Its only repository is the read side of
 * {@link SourceRepository}.</p>
 */
@Service
public class PreflightService {

    static final int MIN_LIMIT = 1;
    static final int MAX_LIMIT = 100;
    static final int MIN_PREVIEW_CHUNKS = 0;
    static final int MAX_PREVIEW_CHUNKS = 20;

    private final SourceRepository sources;
    private final ConnectorRegistry connectors;
    private final ParserRegistry parsers;
    private final StructureAwareChunker chunker;
    private final SourceConfigCodec configCodec;

    public PreflightService(SourceRepository sources, ConnectorRegistry connectors,
            ParserRegistry parsers, StructureAwareChunker chunker,
            SourceConfigCodec configCodec) {
        this.sources = sources;
        this.connectors = connectors;
        this.parsers = parsers;
        this.chunker = chunker;
        this.configCodec = configCodec;
    }

    /**
     * Inspects up to {@code limit} candidates per selected source.
     *
     * @param sourceName blank/null selects all enabled sources
     * @param limit      requested candidates per source, clamped to 1..100
     * @param previewChunks requested previews per document, clamped to 0..20;
     *        callers that only want the summary pass {@code 0}
     */
    public PreflightReport inspect(String sourceName, int limit, int previewChunks) {
        int effectiveLimit = clamp(limit, MIN_LIMIT, MAX_LIMIT);
        int effectivePreviewChunks = clamp(previewChunks, MIN_PREVIEW_CHUNKS,
                MAX_PREVIEW_CHUNKS);
        List<SourceRecord> selected = selectSources(sourceName);

        List<PreflightReport.SourcePreflight> reports = new ArrayList<>(selected.size());
        for (SourceRecord source : selected) {
            reports.add(inspectSource(source, effectiveLimit, effectivePreviewChunks));
        }
        return new PreflightReport(effectiveLimit, effectivePreviewChunks, reports);
    }

    private List<SourceRecord> selectSources(String sourceName) {
        if (sourceName == null || sourceName.isBlank()) {
            List<SourceRecord> enabled = sources.findEnabled();
            if (enabled == null || enabled.isEmpty()) {
                throw new PreflightSourceException(
                        "No enabled sources found (kb.sources is empty or every source is disabled).");
            }
            return enabled;
        }

        Optional<SourceRecord> source = sources.findByName(sourceName);
        if (source.isEmpty()) {
            throw new PreflightSourceException("Unknown source '" + sourceName
                    + "'. Check kb.sources or run --kb.mode=status.");
        }
        if (!source.get().enabled()) {
            throw new PreflightSourceException("Source '" + sourceName
                    + "' is disabled; preflight only inspects enabled sources.");
        }
        return List.of(source.get());
    }

    private PreflightReport.SourcePreflight inspectSource(SourceRecord source, int limit,
            int previewChunks) {
        SourceConnector connector = connectors.connectorFor(source.kind());
        Discovery discovery = connector.discover(source);
        if (discovery == null) {
            throw new ConnectorException("Connector " + source.kind()
                    + " returned no discovery result for source '" + source.name() + "'");
        }
        List<IngestCandidate> candidates = discovery.candidates();
        if (candidates == null) {
            throw new ConnectorException("Connector " + source.kind()
                    + " returned a null candidate list for source '" + source.name() + "'");
        }

        SourceConfig config = configCodec.parse(source.configJson());
        int inspected = Math.min(limit, candidates.size());
        List<PreflightReport.DocumentPreflight> documents = new ArrayList<>(inspected);
        int ok = 0;
        int errors = 0;
        int chunks = 0;
        int sections = 0;

        for (int i = 0; i < inspected; i++) {
            PreflightReport.DocumentPreflight document = inspectCandidate(
                    connector, source, candidates.get(i), config, previewChunks);
            documents.add(document);
            if (document.ok()) {
                ok++;
            } else {
                errors++;
            }
            chunks += document.chunks();
            sections += document.sections();
        }

        return new PreflightReport.SourcePreflight(source.kind(), source.name(),
                candidates.size(), inspected, ok, errors, chunks, sections, documents);
    }

    private PreflightReport.DocumentPreflight inspectCandidate(SourceConnector connector,
            SourceRecord source, IngestCandidate candidate, SourceConfig config,
            int previewChunks) {
        String title = titleOf(candidate);
        String externalId = PreflightText.oneLine(candidate.externalId(),
                PreflightText.MAX_EXTERNAL_ID);
        String mime = PreflightText.oneLine(candidate.mime(), PreflightText.MAX_MIME);

        RawDocument raw;
        try {
            // Unconditional overload on purpose: a preflight has no previous
            // document state and must never take the 304 fast path.
            raw = connector.fetch(source, candidate);
            if (raw == null) {
                throw new IllegalStateException("connector returned no document");
            }
        } catch (Exception e) {
            return failed(title, externalId, mime, "fetch", e);
        }

        String effectiveMime = PreflightText.oneLine(
                raw.mime() == null ? candidate.mime() : raw.mime(), PreflightText.MAX_MIME);
        if (!effectiveMime.isBlank()) {
            mime = effectiveMime;
        }

        NormDoc normDoc;
        try {
            DocumentParser parser = parsers.forDocument(raw, candidate);
            normDoc = parser.parse(raw, candidate, config);
            if (normDoc == null) {
                throw new IllegalStateException("parser returned no document");
            }
        } catch (Exception e) {
            return failed(title, externalId, mime, "parse", e);
        }

        List<ChunkDraft> chunks;
        try {
            chunks = chunker.chunk(normDoc);
            if (chunks == null) {
                throw new IllegalStateException("chunker returned no chunk list");
            }
        } catch (Exception e) {
            return failed(title, externalId, mime, "chunk", e);
        }

        int sections = normDoc.sections() == null ? 0 : normDoc.sections().size();
        int tokens = chunks.stream().mapToInt(ChunkDraft::tokenCount).sum();
        List<PreflightReport.ChunkPreview> previews = previews(chunks, previewChunks);

        return new PreflightReport.DocumentPreflight(title, externalId, mime, true, null,
                chunks.size(), sections, tokens, previews);
    }

    private static List<PreflightReport.ChunkPreview> previews(List<ChunkDraft> chunks,
            int previewChunks) {
        if (previewChunks <= 0 || chunks.isEmpty()) {
            return List.of();
        }
        int count = Math.min(previewChunks, chunks.size());
        List<PreflightReport.ChunkPreview> previews = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ChunkDraft chunk = chunks.get(i);
            previews.add(new PreflightReport.ChunkPreview(
                    chunk.ordinal(),
                    chunk.lineStart(),
                    chunk.lineEnd(),
                    chunk.kind(),
                    chunk.tokenCount(),
                    PreflightText.oneLine(chunk.headingPath(), PreflightText.MAX_HEADING),
                    PreflightText.oneLine(chunk.text(), PreflightText.MAX_BODY)));
        }
        return previews;
    }

    private static PreflightReport.DocumentPreflight failed(String title, String externalId,
            String mime, String stage, Exception failure) {
        String message = failure.getMessage();
        String detail = message == null || message.isBlank()
                ? failure.getClass().getSimpleName()
                : failure.getClass().getSimpleName() + ": " + message;
        String error = PreflightText.oneLine(stage + " failed: " + detail,
                PreflightText.MAX_ERROR);
        return new PreflightReport.DocumentPreflight(title, externalId, mime, false, error,
                0, 0, 0, List.of());
    }

    private static String titleOf(IngestCandidate candidate) {
        String title = candidate.title();
        if (title == null || title.isBlank()) {
            title = candidate.externalId();
        }
        return PreflightText.oneLine(title, PreflightText.MAX_TITLE);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
