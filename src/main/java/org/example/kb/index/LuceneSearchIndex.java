package org.example.kb.index;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.core.LowerCaseFilterFactory;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilterFactory;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.analysis.standard.StandardTokenizerFactory;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.example.kb.config.KbProperties;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Lucene 10 adapter. BM25 only in v1: the index is a derived store, never the
 * source of truth. All writes come from the ingest job or a rebuild from Derby.
 */
@Component
public class LuceneSearchIndex implements SearchIndex {

    private static final Logger log = LoggerFactory.getLogger(LuceneSearchIndex.class);

    private final Path path;
    private final KbProperties properties;
    private final Analyzer analyzer;
    private final int commitIntervalDocs;

    private Directory directory;
    private IndexWriter writer;
    private SearcherManager searcherManager;
    private int uncommittedWrites;

    public LuceneSearchIndex(KbProperties properties) {
        this.properties = properties;
        this.path = Path.of(properties.getIndex().getPath()).toAbsolutePath().normalize();
        this.analyzer = createAnalyzer();
        this.commitIntervalDocs = Math.max(100, properties.getIndex().getCommitIntervalDocs());
        try {
            open();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot open Lucene index at " + path, e);
        }
        log.info("Lucene index opened at {}", path);
    }

    @Override
    public synchronized void indexChunks(List<IndexedChunk> chunks) throws IOException {
        for (IndexedChunk chunk : chunks) {
            writer.updateDocument(new Term(LuceneFields.ID, Long.toString(chunk.chunkId())),
                    LuceneDocumentFactory.toDocument(chunk));
        }
        uncommittedWrites += chunks.size();
        if (uncommittedWrites >= commitIntervalDocs) {
            commitAndRefresh();
        }
    }

    @Override
    public synchronized void deleteDocument(long docId) throws IOException {
        writer.deleteDocuments(new Term(LuceneFields.DOC_ID, Long.toString(docId)));
        uncommittedWrites++;
    }

    @Override
    public synchronized void commitAndRefresh() throws IOException {
        if (writer == null) {
            return;
        }
        writer.commit();
        searcherManager.maybeRefreshBlocking();
        uncommittedWrites = 0;
    }

    @Override
    public synchronized void refresh() throws IOException {
        if (searcherManager != null) {
            searcherManager.maybeRefresh();
        }
    }

    @Override
    public SearchOutcome search(SearchRequest request) throws IOException {
        IndexSearcher searcher = searcherManager.acquire();
        try {
            LuceneQueryFactory queryFactory = new LuceneQueryFactory(analyzer, properties);
            Query query = queryFactory.build(request, QueryParser.Operator.AND);
            TopDocs topDocs = searcher.search(query, candidatePool(request));
            if (topDocs.scoreDocs.length == 0) {
                query = queryFactory.build(request, QueryParser.Operator.OR);
                topDocs = searcher.search(query, candidatePool(request));
            }

            SnippetExtractor snippets = new SnippetExtractor(searcher, analyzer,
                    request.maxSnippetTokens());
            StoredFields storedFields = searcher.storedFields();

            Map<Long, Integer> perDocument = new HashMap<>();
            List<SearchHit> hits = new ArrayList<>();
            for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
                if (hits.size() >= request.topK()) {
                    break;
                }
                Document doc = storedFields.document(scoreDoc.doc);
                long docId = Long.parseLong(doc.get(LuceneFields.DOC_ID));
                int seen = perDocument.getOrDefault(docId, 0);
                if (seen >= Math.max(1, properties.getSearch().getMaxChunksPerDoc())) {
                    continue;
                }
                perDocument.put(docId, seen + 1);
                hits.add(toHit(doc, scoreDoc, snippets, query));
            }
            return new SearchOutcome(hits, topDocs.totalHits.value());
        } finally {
            searcherManager.release(searcher);
        }
    }

    private SearchHit toHit(Document doc, ScoreDoc scoreDoc, SnippetExtractor snippets, Query query)
            throws IOException {
        String snippet = snippets.extract(doc, scoreDoc, query);
        return new SearchHit(
                Long.parseLong(doc.get(LuceneFields.ID)),
                Long.parseLong(doc.get(LuceneFields.DOC_ID)),
                doc.get(LuceneFields.TITLE),
                doc.get(LuceneFields.URI),
                doc.get(LuceneFields.PRODUCT),
                doc.get(LuceneFields.PRODUCT_VERSION),
                doc.get(LuceneFields.SOURCE_KIND),
                doc.get(LuceneFields.LICENSE_TAG),
                doc.get(LuceneFields.LANG),
                doc.get(LuceneFields.HEADING_PATH),
                scoreDoc.score,
                snippet,
                intField(doc, LuceneFields.LINE_START),
                intField(doc, LuceneFields.LINE_END));
    }

    private int candidatePool(SearchRequest request) {
        return Math.min(200, Math.max(request.topK() * 6, properties.getSearch().getBm25TopK()));
    }

    @Override
    public IndexStats stats() throws IOException {
        IndexSearcher searcher = searcherManager.acquire();
        try {
            return new IndexStats(
                    searcher.getIndexReader().numDocs(),
                    searcher.getIndexReader().leaves().size());
        } finally {
            searcherManager.release(searcher);
        }
    }

    @Override
    public synchronized void rebuild(BatchChunkSource source) throws IOException {
        Path newPath = path.resolveSibling(path.getFileName() + ".new");
        Path oldPath = path.resolveSibling(path.getFileName() + ".old");
        deleteRecursively(newPath);
        deleteRecursively(oldPath);
        Files.createDirectories(newPath);

        log.info("Rebuilding Lucene index at {}", newPath);
        try (Directory tempDirectory = FSDirectory.open(newPath);
                IndexWriter tempWriter = new IndexWriter(tempDirectory, writerConfig())) {
            source.forEachBatch(chunks -> {
                for (IndexedChunk chunk : chunks) {
                    tempWriter.updateDocument(new Term(LuceneFields.ID, Long.toString(chunk.chunkId())),
                            LuceneDocumentFactory.toDocument(chunk));
                }
            });
            tempWriter.commit();
        }

        closeInternal();
        move(path, oldPath);
        move(newPath, path);
        deleteRecursively(oldPath);
        open();
        log.info("Lucene index rebuild complete ({} chunks)", stats().chunkCount());
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to);
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }

    private void open() throws IOException {
        Files.createDirectories(path);
        directory = FSDirectory.open(path);
        writer = new IndexWriter(directory, writerConfig());
        searcherManager = new SearcherManager(writer, null);
        searcherManager.maybeRefreshBlocking();
        uncommittedWrites = 0;
    }

    private void closeInternal() throws IOException {
        if (searcherManager != null) {
            searcherManager.close();
            searcherManager = null;
        }
        if (writer != null) {
            writer.close();
            writer = null;
        }
        if (directory != null) {
            directory.close();
            directory = null;
        }
    }

    private IndexWriterConfig writerConfig() {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        config.setRAMBufferSizeMB(256);
        return config;
    }

    private static Analyzer createAnalyzer() {
        try {
            Analyzer standard = CustomAnalyzer.builder()
                    .withTokenizer(StandardTokenizerFactory.class)
                    .addTokenFilter(LowerCaseFilterFactory.class)
                    .addTokenFilter(ASCIIFoldingFilterFactory.class)
                    .build();
            return new PerFieldAnalyzerWrapper(standard,
                    Map.of(LuceneFields.BODY_STEMMED, new EnglishAnalyzer()));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create analyzer", e);
        }
    }

    private static int intField(Document doc, String field) {
        var number = doc.getField(field);
        return number == null || number.numericValue() == null ? 0 : number.numericValue().intValue();
    }

    @Override
    public synchronized void close() throws IOException {
        closeInternal();
    }
}
