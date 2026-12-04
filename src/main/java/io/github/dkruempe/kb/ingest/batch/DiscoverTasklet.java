package io.github.dkruempe.kb.ingest.batch;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.NoWorkException;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.Discovery;
import io.github.dkruempe.kb.ingest.connector.SourceConnector;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

/**
 * Enumerates all candidates of the selected source(s). Every active document is
 * marked PENDING so the next step re-fetches it and compares its content hash;
 * documents that disappeared upstream are marked DELETED and their chunks are
 * removed from Derby.
 */
public class DiscoverTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(DiscoverTasklet.class);
    private static final String ZERO_HASH = "0".repeat(64);

    private final SourceRepository sources;
    private final ConnectorRegistry connectors;
    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final SectionRepository sections;
    private final DocumentAssetRepository assets;
    private final String sourceName;

    public DiscoverTasklet(SourceRepository sources, ConnectorRegistry connectors,
            DocumentRepository documents, ChunkRepository chunks, SectionRepository sections,
            String sourceName) {
        this(sources, connectors, documents, chunks, sections, null, sourceName);
    }

    public DiscoverTasklet(SourceRepository sources, ConnectorRegistry connectors,
            DocumentRepository documents, ChunkRepository chunks, SectionRepository sections,
            DocumentAssetRepository assets, String sourceName) {
        this.sources = sources;
        this.connectors = connectors;
        this.documents = documents;
        this.chunks = chunks;
        this.sections = sections;
        this.assets = assets;
        this.sourceName = sourceName;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        List<SourceRecord> selected = selectSources();
        if (selected.isEmpty()) {
            log.warn("No enabled sources found (source filter: {})", sourceName);
            throw new NoWorkException("No enabled sources found (source filter: "
                    + filterDescription() + "). Add or enable a source in kb.sources before ingesting.");
        }
        int candidates = 0;
        int deleted = 0;
        for (SourceRecord source : selected) {
            SourceDiscovery result = discoverSource(source);
            candidates += result.candidates();
            deleted += result.deleted();
        }
        recordCounts(chunkContext, candidates, deleted);
        if (candidates == 0) {
            if (documents.count() == 0) {
                log.warn("No candidates found in {} selected source(s) (source filter: {})",
                        selected.size(), sourceName);
                throw new NoWorkException("Discovery found 0 candidates in " + selected.size()
                        + " selected source(s) (source filter: " + filterDescription()
                        + ") and the knowledge base is empty. Check the source connector "
                        + "configuration and whether upstream is reachable.");
            }
            log.info("No candidates changed in {} selected source(s) (source filter: {}); "
                    + "existing documents remain ACTIVE", selected.size(), sourceName);
        }
        return RepeatStatus.FINISHED;
    }

    private String filterDescription() {
        return sourceName == null || sourceName.isBlank() ? "<all enabled sources>" : sourceName;
    }

    private void recordCounts(ChunkContext chunkContext, int candidates, int deleted) {
        if (chunkContext == null) {
            return;
        }
        var context = chunkContext.getStepContext().getStepExecution().getExecutionContext();
        context.putInt(IngestDigest.CANDIDATES_KEY, candidates);
        context.putInt(IngestDigest.DELETED_KEY, deleted);
    }

    private List<SourceRecord> selectSources() {
        if (sourceName == null || sourceName.isBlank()) {
            return sources.findEnabled();
        }
        Optional<SourceRecord> source = sources.findByName(sourceName);
        if (source.isEmpty()) {
            throw new IllegalArgumentException("Unknown source: " + sourceName);
        }
        return List.of(source.get());
    }

    private SourceDiscovery discoverSource(SourceRecord source) {
        SourceConnector connector = connectors.connectorFor(source.kind());
        Discovery discovery = connector.discover(source);
        List<IngestCandidate> candidates = discovery.candidates();
        log.info("Source '{}': {} candidates (complete={}, upstream={})", source.name(),
                candidates.size(), discovery.complete(),
                discovery.allExternalIds() == null ? "unknown" : discovery.allExternalIds().size());

        if (discovery.complete()) {
            documents.markPendingForSource(source.id());
        }
        Set<String> seen = new HashSet<>();
        Instant now = Instant.now();

        for (IngestCandidate candidate : candidates) {
            seen.add(candidate.externalId());
            Optional<DocumentRecord> existing = documents.findBySourceAndExternalId(
                    source.id(), candidate.externalId());
            if (existing.isPresent()) {
                // An admin-disabled document stays disabled across ingest runs;
                // only the admin UI can re-enable it.
                if (existing.get().status() == DocumentStatus.DISABLED) {
                    continue;
                }
                if (metadataChanged(existing.get(), candidate)) {
                    documents.updateMetadata(existing.get().id(), candidate.title(),
                            candidate.product(), candidate.productVersion(), candidate.lang(),
                            candidate.mime(), documents.nextRev(), now);
                }
                if (existing.get().status() == DocumentStatus.DELETED || !discovery.complete()) {
                    documents.markPending(existing.get().id());
                }
                continue;
            }
            documents.createPending(new DocumentRecord(
                    0L,
                    source.id(),
                    candidate.externalId(),
                    candidate.uri(),
                    candidate.title(),
                    candidate.product(),
                    candidate.productVersion(),
                    candidate.lang(),
                    candidate.mime(),
                    source.licenseTag(),
                    ZERO_HASH,
                    null,
                    null,
                    null,
                    documents.nextRev(),
                    DocumentStatus.PENDING,
                    now,
                    now));
        }

        Set<String> upstream = discovery.allExternalIds() == null ? seen : discovery.allExternalIds();
        if (discovery.allExternalIds() == null && !discovery.complete()) {
            log.warn("Source '{}': partial discovery without id sweep; deletions are not propagated",
                    source.name());
            sources.touchSync(source.id(), now);
            return new SourceDiscovery(candidates.size(), 0);
        }
        int deleted = 0;
        for (String externalId : documents.findExternalIdsBySource(source.id())) {
            if (upstream.contains(externalId)) {
                continue;
            }
            Optional<DocumentRecord> stale = documents.findBySourceAndExternalId(source.id(), externalId);
            if (stale.isEmpty() || stale.get().status() == DocumentStatus.DELETED) {
                continue;
            }
            long docId = stale.get().id();
            documents.markDeleted(docId, documents.nextRev(), now);
            chunks.deleteByDocId(docId);
            sections.deleteByDocId(docId);
            if (assets != null) {
                assets.deleteByDocId(docId);
            }
            deleted++;
            log.info("Source '{}': document {} ({}) disappeared, marked DELETED",
                    source.name(), docId, externalId);
        }
        sources.touchSync(source.id(), now);
        return new SourceDiscovery(candidates.size(), deleted);
    }

    private static boolean metadataChanged(DocumentRecord existing, IngestCandidate candidate) {
        return !Objects.equals(existing.product(), candidate.product())
                || !Objects.equals(existing.productVersion(), candidate.productVersion())
                || !Objects.equals(existing.lang(), candidate.lang())
                || !Objects.equals(existing.mime(), candidate.mime());
    }

    private record SourceDiscovery(int candidates, int deleted) {
    }
}
