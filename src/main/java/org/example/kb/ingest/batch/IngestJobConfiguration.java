package org.example.kb.ingest.batch;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.index.IndexMaintenanceService;
import org.example.kb.ingest.IngestOutcome;
import org.example.kb.ingest.MalformedDocumentException;
import org.example.kb.ingest.chunk.StructureAwareChunker;
import org.example.kb.ingest.connector.ConnectorException;
import org.example.kb.ingest.connector.ConnectorRegistry;
import org.example.kb.ingest.connector.TransientConnectorException;
import org.example.kb.ingest.fetch.BlobStore;
import org.example.kb.ingest.parse.ParserRegistry;
import org.example.kb.ingest.SourceConfigCodec;
import org.example.kb.ops.IngestMetricsListener;
import org.example.kb.ops.IngestProgressListener;
import org.example.kb.ops.KbMetrics;
import org.example.kb.progress.IngestProgressTracker;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SectionRepository;
import org.example.kb.store.SkippedItemRepository;
import org.example.kb.store.SourceRepository;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.RunIdIncrementer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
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
            org.example.kb.store.DocumentAssetRepository assets,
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
            org.example.kb.ingest.present.SourceAssetService assets,
            org.example.kb.ingest.present.AsciiDocPresentationRenderer presentation,
            org.example.kb.ingest.present.PdfImageExtractor pdfImages,
            org.example.kb.ingest.diagram.PdfDiagramExtractor pdfDiagrams,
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
            org.example.kb.store.DocumentAssetRepository assets, KbProperties properties,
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
