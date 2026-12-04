package io.github.dkruempe.kb.ingest.batch;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.IngestOutcome;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.ingest.connector.ConnectorException;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.TransientConnectorException;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.parse.ParserRegistry;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.ops.IngestMetricsListener;
import io.github.dkruempe.kb.ops.IngestProgressListener;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.RunIdIncrementer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class IngestJobConfiguration {

    @Bean
    public Job ingestJob(JobRepository jobRepository,
            @Qualifier("discoverStep") Step discoverStep,
            @Qualifier("ingestStep") Step ingestStep,
            @Qualifier("indexStep") Step indexStep,
            KbMetrics metrics, DocumentRepository documents, SkippedItemRepository skippedItems,
            IngestProgressTracker progressTracker) {
        return new JobBuilder("ingestJob", jobRepository)
                .incrementer(new RunIdIncrementer())
                .listener(new IngestMetricsListener(metrics))
                .listener(new IngestDigestListener(documents, skippedItems))
                .listener(new IngestProgressListener(progressTracker))
                .start(discoverStep)
                .next(ingestStep)
                .next(indexStep)
                .build();
    }

    @Bean
    @org.springframework.batch.core.configuration.annotation.StepScope
    public Tasklet discoverTasklet(SourceRepository sources, ConnectorRegistry connectors,
            DocumentRepository documents, ChunkRepository chunks, SectionRepository sections,
            io.github.dkruempe.kb.store.DocumentAssetRepository assets,
            @Value("#{jobParameters['source']}") String sourceName) {
        return new DiscoverTasklet(sources, connectors, documents, chunks, sections, assets,
                sourceName);
    }

    @Bean
    public Step discoverStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            @Qualifier("discoverTasklet") Tasklet discoverTasklet) {
        return new StepBuilder("discoverStep", jobRepository)
                .tasklet(discoverTasklet, transactionManager)
                .build();
    }

    @Bean
    @org.springframework.batch.core.configuration.annotation.StepScope
    public PendingDocumentReader pendingDocumentReader(DocumentRepository documents,
            IngestProgressTracker progressTracker) {
        return new PendingDocumentReader(documents, progressTracker);
    }

    @Bean
    @org.springframework.batch.core.configuration.annotation.StepScope
    public DocumentIngestProcessor documentIngestProcessor(SourceRepository sources,
            DocumentRepository documents, ConnectorRegistry connectors, ParserRegistry parsers,
            StructureAwareChunker chunker, BlobStore blobs, SourceConfigCodec configCodec,
            io.github.dkruempe.kb.ingest.present.SourceAssetService assets,
            io.github.dkruempe.kb.ingest.present.AsciiDocPresentationRenderer presentation,
            io.github.dkruempe.kb.ingest.present.PdfImageExtractor pdfImages,
            io.github.dkruempe.kb.ingest.diagram.PdfDiagramExtractor pdfDiagrams,
            @Value("#{jobParameters['fullRescan']}") String fullRescan) {
        DocumentIngestProcessor processor = new DocumentIngestProcessor(
                sources, documents, connectors, parsers, chunker, blobs, configCodec, assets,
                presentation, pdfImages, pdfDiagrams);
        processor.setFullRescan(Boolean.parseBoolean(fullRescan));
        return processor;
    }

    @Bean
    public DocumentIngestWriter documentIngestWriter(DocumentRepository documents,
            SectionRepository sections, ChunkRepository chunks,
            io.github.dkruempe.kb.store.DocumentAssetRepository assets, KbProperties properties,
            IngestProgressTracker progressTracker) {
        return new DocumentIngestWriter(documents, sections, chunks, assets,
                properties.getIngest().getWritePauseMs(), progressTracker);
    }

    @Bean
    public IngestSkipListener ingestSkipListener(DocumentRepository documents,
            SkippedItemRepository skippedItems) {
        return new IngestSkipListener(documents, skippedItems);
    }

    @Bean
    public Step ingestStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            PendingDocumentReader pendingDocumentReader, DocumentIngestProcessor documentIngestProcessor,
            DocumentIngestWriter documentIngestWriter, IngestSkipListener ingestSkipListener,
            KbProperties properties) {
        return new StepBuilder("ingestStep", jobRepository)
                .<DocumentRecord, IngestOutcome>chunk(properties.getIngest().getCommitInterval(),
                        transactionManager)
                .reader(pendingDocumentReader)
                .processor(documentIngestProcessor)
                .writer(documentIngestWriter)
                .faultTolerant()
                .skipLimit(50)
                .skip(MalformedDocumentException.class)
                .skip(ConnectorException.class)
                .skip(UnsupportedOperationException.class)
                .retryLimit(3)
                .retry(TransientConnectorException.class)
                .retry(java.io.IOException.class)
                .backOffPolicy(exponentialBackOff())
                .listener(ingestSkipListener)
                .listener(documentIngestWriter)
                .build();
    }

    private static ExponentialBackOffPolicy exponentialBackOff() {
        ExponentialBackOffPolicy policy = new ExponentialBackOffPolicy();
        policy.setInitialInterval(1000L);
        policy.setMultiplier(2.0);
        policy.setMaxInterval(10_000L);
        return policy;
    }

    @Bean
    public Step indexStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            IndexMaintenanceService maintenance) {
        return new StepBuilder("indexStep", jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    maintenance.catchUp();
                    return RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
    }
}
