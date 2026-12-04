package io.github.dkruempe.kb.ingest.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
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
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

class DiscoverTaskletTest {

    private final SourceRepository sources = mock(SourceRepository.class);
    private final ConnectorRegistry connectors = mock(ConnectorRegistry.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final SectionRepository sections = mock(SectionRepository.class);
    private final SourceConnector connector = mock(SourceConnector.class);
    private final StepExecution stepExecution = new StepExecution("discoverStep", new JobExecution(1L, new JobInstance(1L, "ingestJob"), new JobParameters()));
    private final ChunkContext chunkContext = chunkContext(stepExecution);

    private final SourceRecord source = new SourceRecord(1L, SourceKind.CONFLUENCE, "confluence",
            "https://confluence.test", "COMPANY_INTERNAL", "{}", true, null);

    @Test
    void partialDiscoveryOnlyMarksChangedDocumentsPendingAndSweepsDeletions() {
        when(sources.findByName("confluence")).thenReturn(Optional.of(source));
        when(connectors.connectorFor(SourceKind.CONFLUENCE)).thenReturn(connector);
        when(connector.discover(source)).thenReturn(Discovery.partial(
                List.of(candidate("101")), Set.of("101", "102")));

        DocumentRecord changed = document(10L, "101");
        DocumentRecord unchanged = document(11L, "102");
        DocumentRecord deleted = document(12L, "103");
        when(documents.findBySourceAndExternalId(1L, "101")).thenReturn(Optional.of(changed));
        when(documents.findBySourceAndExternalId(1L, "102")).thenReturn(Optional.of(unchanged));
        when(documents.findBySourceAndExternalId(1L, "103")).thenReturn(Optional.of(deleted));
        when(documents.findExternalIdsBySource(1L)).thenReturn(List.of("101", "102", "103"));
        when(documents.nextRev()).thenReturn(42L);
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);

        new DiscoverTasklet(sources, connectors, documents, chunks, sections, assets,
                "confluence").execute(null, chunkContext);

        verify(documents, never()).markPendingForSource(anyLong());
        verify(documents).markPending(10L);
        verify(documents, never()).markPending(11L);
        verify(documents).markDeleted(eq(12L), eq(42L), any());
        verify(chunks).deleteByDocId(12L);
        verify(sections).deleteByDocId(12L);
        verify(assets).deleteByDocId(12L);
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.CANDIDATES_KEY))
                .isEqualTo(1);
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.DELETED_KEY))
                .isEqualTo(1);
    }

    @Test
    void completeDiscoveryMarksAllActiveDocumentsPending() {
        when(sources.findByName("confluence")).thenReturn(Optional.of(source));
        when(connectors.connectorFor(SourceKind.CONFLUENCE)).thenReturn(connector);
        IngestCandidate candidate = candidate("101");
        when(connector.discover(source)).thenReturn(Discovery.complete(List.of(candidate)));
        when(documents.findBySourceAndExternalId(1L, "101")).thenReturn(Optional.empty());
        when(documents.findExternalIdsBySource(1L)).thenReturn(List.of());
        when(documents.nextRev()).thenReturn(7L);

        new DiscoverTasklet(sources, connectors, documents, chunks, sections, "confluence")
                .execute(null, chunkContext);

        verify(documents).markPendingForSource(1L);
        verify(documents).createPending(any());
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.CANDIDATES_KEY))
                .isEqualTo(1);
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.DELETED_KEY))
                .isZero();
    }

    @Test
    void adminDisabledDocumentsStayDisabledAcrossIngest() {
        when(sources.findByName("confluence")).thenReturn(Optional.of(source));
        when(connectors.connectorFor(SourceKind.CONFLUENCE)).thenReturn(connector);
        when(connector.discover(source)).thenReturn(Discovery.partial(
                List.of(candidate("101")), Set.of("101")));
        DocumentRecord disabled = document(10L, "101").withStatus(DocumentStatus.DISABLED);
        when(documents.findBySourceAndExternalId(1L, "101")).thenReturn(Optional.of(disabled));
        when(documents.findExternalIdsBySource(1L)).thenReturn(List.of("101"));

        new DiscoverTasklet(sources, connectors, documents, chunks, sections, "confluence")
                .execute(null, chunkContext);

        verify(documents, never()).markPending(10L);
        verify(documents, never()).markPendingForSource(anyLong());
        verify(documents, never()).markDeleted(anyLong(), anyLong(), any());
    }

    @Test
    void zeroEnabledSourcesFailsTheJob() {
        when(sources.findEnabled()).thenReturn(List.of());

        DiscoverTasklet tasklet = new DiscoverTasklet(sources, connectors, documents, chunks, sections, null);

        assertThatThrownBy(() -> tasklet.execute(null, chunkContext))
                .isInstanceOf(NoWorkException.class)
                .hasMessageContaining("No enabled sources");
    }

    @Test
    void zeroCandidatesFailsTheJobWhenKnowledgeBaseIsEmpty() {
        when(sources.findByName("confluence")).thenReturn(Optional.of(source));
        when(connectors.connectorFor(SourceKind.CONFLUENCE)).thenReturn(connector);
        when(connector.discover(source)).thenReturn(Discovery.complete(List.of()));
        when(documents.findExternalIdsBySource(1L)).thenReturn(List.of());
        when(documents.count()).thenReturn(0L);

        DiscoverTasklet tasklet = new DiscoverTasklet(
                sources, connectors, documents, chunks, sections, "confluence");

        assertThatThrownBy(() -> tasklet.execute(null, chunkContext))
                .isInstanceOf(NoWorkException.class)
                .hasMessageContaining("0 candidates");
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.CANDIDATES_KEY))
                .isZero();
    }

    @Test
    void zeroCandidatesIsNoOpWhenKnowledgeBaseAlreadyHasDocuments() {
        when(sources.findByName("confluence")).thenReturn(Optional.of(source));
        when(connectors.connectorFor(SourceKind.CONFLUENCE)).thenReturn(connector);
        when(connector.discover(source)).thenReturn(Discovery.complete(List.of()));
        when(documents.findExternalIdsBySource(1L)).thenReturn(List.of());
        when(documents.count()).thenReturn(12L);

        DiscoverTasklet tasklet = new DiscoverTasklet(
                sources, connectors, documents, chunks, sections, "confluence");

        assertThat(tasklet.execute(null, chunkContext)).isEqualTo(RepeatStatus.FINISHED);
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.CANDIDATES_KEY))
                .isZero();
        assertThat(stepExecution.getExecutionContext().getInt(IngestDigest.DELETED_KEY))
                .isZero();
    }

    private static ChunkContext chunkContext(StepExecution stepExecution) {
        ChunkContext chunkContext = mock(ChunkContext.class);
        StepContext stepContext = mock(StepContext.class);
        when(chunkContext.getStepContext()).thenReturn(stepContext);
        when(stepContext.getStepExecution()).thenReturn(stepExecution);
        return chunkContext;
    }

    private static IngestCandidate candidate(String id) {
        return new IngestCandidate(id, "https://confluence.test/pages/" + id, "Page " + id,
                "internal", null, "de", "application/vnd.confluence.storage+xml");
    }

    private static DocumentRecord document(long id, String externalId) {
        return new DocumentRecord(id, 1L, externalId, "uri", "Page " + externalId, "internal",
                null, "de", "application/vnd.confluence.storage+xml", "COMPANY_INTERNAL",
                "hash", null, null, null, 1L, DocumentStatus.ACTIVE, Instant.EPOCH, Instant.EPOCH);
    }
}
