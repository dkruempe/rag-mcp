package io.github.dkruempe.kb.index;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Stream;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.core.LowerCaseFilterFactory;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilterFactory;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.analysis.standard.StandardTokenizerFactory;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.FloatVectorValues;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.MultiTerms;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause.Occur;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchStages;
import io.github.dkruempe.kb.embed.VectorCodec;
import io.github.dkruempe.kb.search.Answerability;
import io.github.dkruempe.kb.search.ProductProfiles;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.search.SearchWeights;
import io.github.dkruempe.kb.search.TableBranchPolicy;
import io.github.dkruempe.kb.search.TableIntent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Lucene 10 adapter. Derby remains the source of truth; the index holds BM25
 * fields plus an optional HNSW vector per chunk. Modes:
 *
 * <ul>
 *   <li>{@code keyword}: BM25 with identifier boost (v1 behaviour)</li>
 *   <li>{@code vector}: cosine KNN only</li>
 *   <li>{@code hybrid}: BM25 top-N + KNN top-N fused with RRF, then a
 *       per-document heading-vector rerank for IBM products and MMR
 *       ({@code kb.search.mmr-lambda}) for diversity</li>
 * </ul>
 *
 * MMR is intentionally hybrid-only: keyword and pure vector modes keep their
 * rank order and only apply the per-document chunk cap. A missing query vector
 * degrades hybrid/vector to keyword.
 */
@Component
public class LuceneSearchIndex implements SearchIndex, TermVocabulary {

    private static final Logger log = LoggerFactory.getLogger(LuceneSearchIndex.class);
    private static final Set<String> IBM_PRODUCTS = Set.of(
            "db2", "db2-luw", "db2-zos", "cics", "cobol", "zos", "hlasm");

    /**
     * Number of ranked chunks whose full text feeds the answerability gate.
     * Answerability documents "the first five hits"; the evidence window must
     * therefore not shrink with a small {@code top_k}.
     */
    private static final int EVIDENCE_WINDOW = 5;

    /**
     * Fixed head window for multi-product coverage. A named product missing
     * from the first ten reachable hits is promoted into the fixed early slot,
     * independent of the caller's requested offset/page size.
     */
    private static final int MULTI_PRODUCT_HEAD_WINDOW = 10;

    /**
     * Self-recall asks whether a chunk's own vector returns that chunk. Exact
     * cosine ranks the chunk first (score 1.0); near-duplicate chunk text can
     * tie, so the failure mode we care about is an approximate graph miss, not
     * a tie. K=3 tolerates up to two identical vectors.
     */
    /**
     * Self-recall must be measured at the width production actually uses, not
     * at k=1: Lucene's HNSW beam follows k, so a k=3 probe reports 0.835 on an
     * index whose k=50 recall is 0.99. The probe therefore queries with the
     * configured vector branch width.
     */

    /**
     * Wall-clock cap for one probe. A 200-sample probe on 35k chunks finishes
     * well inside this; a slow disk or huge index truncates the sample and the
     * reported n makes the shorter measurement explicit.
     */
    private static final long ANN_RECALL_BUDGET_MS = 1_500;

    private final Path path;
    private final KbProperties properties;
    private final Analyzer analyzer;
    private final int commitIntervalDocs;
    private final int vectorDim;
    private final LuceneBoostPolicy boostPolicy;
    /**
     * Guards searcher acquire/use/release against the rebuild/close swap. Read
     * operations hold the read lock for the whole searcher lifetime; rebuild
     * and close hold the write lock while closing/swapping the index.
     */
    private final ReentrantReadWriteLock lifecycleLock = new ReentrantReadWriteLock();
    private final IndexOpenCheck openCheck;
    private volatile io.github.dkruempe.kb.search.RankingProfileResolver rankingProfiles;

    private Directory directory;
    private IndexWriter writer;
    private SearcherManager searcherManager;
    private int uncommittedWrites;
    /**
     * Bumped only when a new searcher becomes visible, never per document: an
     * uncommitted write is not part of the generation a search can see.
     */
    private final AtomicLong generation = new AtomicLong();
    private volatile boolean vectorFallbackLogged;

    /**
     * Product document frequencies are computed on demand (one posting-list
     * intersection per token/product) and cached per index generation. The
     * cache is small and bounded: a query usually repeats a handful of content
     * tokens, and the whole structure must never grow with the corpus
     * vocabulary.
     */
    private static final int PRODUCT_STATS_CACHE_MAX_TERMS = 4_096;
    private static final int PRODUCT_STATS_MAX_TOKENS = 16;
    private final Object productStatsLock = new Object();
    private long productStatsGeneration = -1;
    private Map<String, Integer> productDocCountCache = Map.of();
    private final Map<String, Map<String, Integer>> productDocFreqCache =
            new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> productHeadingDfCache =
            new LinkedHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRankingProfiles(io.github.dkruempe.kb.search.RankingProfileResolver resolver) {
        this.rankingProfiles = resolver;
    }

    /** Package-private test seam for deterministic open-failure simulation. */
    @FunctionalInterface
    interface IndexOpenCheck {
        void beforeOpen(Path directory) throws IOException;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public LuceneSearchIndex(KbProperties properties) {
        this(properties, directory -> { });
    }

    LuceneSearchIndex(KbProperties properties, IndexOpenCheck openCheck) {
        this.properties = properties;
        this.path = Path.of(properties.getIndex().getPath()).toAbsolutePath().normalize();
        this.analyzer = createAnalyzer();
        this.commitIntervalDocs = Math.max(100, properties.getIndex().getCommitIntervalDocs());
        this.vectorDim = Math.max(1, properties.getEmbedding().getDim());
        this.boostPolicy = new LuceneBoostPolicy(properties);
        this.openCheck = openCheck == null ? directory -> { } : openCheck;
        try {
            open();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot open Lucene index at " + path, e);
        }
        log.info("Lucene index opened at {}", path);
    }

    @Override
    public synchronized void indexChunks(List<IndexedChunk> chunks) throws IOException {
        if (writer == null) {
            throw new IOException("Lucene index is closed");
        }
        for (IndexedChunk chunk : chunks) {
            validateVectors(chunk);
            writer.updateDocument(new Term(LuceneFields.ID, Long.toString(chunk.chunkId())),
                    LuceneDocumentFactory.toDocument(chunk, halfPrecisionHeadingVector()));
        }
        uncommittedWrites += chunks.size();
        if (uncommittedWrites >= commitIntervalDocs) {
            commitAndRefresh();
        }
    }

    private void validateVectors(IndexedChunk chunk) {
        if (chunk.hasVector() && chunk.vector().length != vectorDim) {
            throw new IllegalArgumentException("Chunk " + chunk.chunkId() + " has vector dim "
                    + chunk.vector().length + " but kb.embedding.dim=" + vectorDim
                    + "; run --kb.mode=rebuild-index");
        }
        if (chunk.hasHeadingVector() && chunk.headingVector().length != vectorDim) {
            throw new IllegalArgumentException("Chunk " + chunk.chunkId()
                    + " has heading vector dim " + chunk.headingVector().length
                    + " but kb.embedding.dim=" + vectorDim
                    + "; run --kb.mode=rebuild-index");
        }
    }

    @Override
    public synchronized void deleteDocument(long docId) throws IOException {
        if (writer == null) {
            throw new IOException("Lucene index is closed");
        }
        writer.deleteDocuments(new Term(LuceneFields.DOC_ID, Long.toString(docId)));
        uncommittedWrites++;
    }

    @Override
    public long generation() {
        return generation.get();
    }

    @Override
    public synchronized void commitAndRefresh() throws IOException {
        if (writer == null) {
            return;
        }
        writer.commit();
        if (searcherManager != null) {
            searcherManager.maybeRefreshBlocking();
            generation.incrementAndGet();
        }
        uncommittedWrites = 0;
    }

    @Override
    public synchronized void refresh() throws IOException {
        if (searcherManager != null && searcherManager.maybeRefresh()) {
            generation.incrementAndGet();
        }
    }

    @Override
    public SearchOutcome search(SearchRequest request) throws IOException {
        return search(request, null);
    }

    @Override
    public SearchOutcome search(SearchRequest request, float[] queryVector) throws IOException {
        return search(request, queryVector, null);
    }

    @Override
    public SearchOutcome search(SearchRequest request, float[] queryVector,
            io.github.dkruempe.kb.search.TableIntent.Decision tableIntent) throws IOException {
        return search(request, queryVector, tableIntent, null);
    }

    @Override
    public SearchOutcome search(SearchRequest request, float[] queryVector,
            io.github.dkruempe.kb.search.TableIntent.Decision tableIntent,
            io.github.dkruempe.kb.search.EffectiveProductProfile override) throws IOException {
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                throw new IOException("Lucene index is closed");
            }
            IndexSearcher searcher = manager.acquire();
            try {
                io.github.dkruempe.kb.search.EffectiveProductProfile effective = override != null
                        ? override
                        : rankingProfiles == null ? null : rankingProfiles.resolve(request.product());
                LuceneQueryFactory queries = new LuceneQueryFactory(analyzer, properties, effective);
                boolean vectorUsable = queryVector != null && queryVector.length == vectorDim;
                String mode = effectiveMode(request.mode(), vectorUsable);
                String requestedMode = request.mode() == null
                        ? "keyword"
                        : request.mode().strip().toLowerCase(Locale.ROOT);
                if (!vectorUsable && ("hybrid".equals(requestedMode) || "deep".equals(requestedMode)
                        || "vector".equals(requestedMode))
                        && !vectorFallbackLogged) {
                    vectorFallbackLogged = true;
                    log.warn("Search mode '{}' requested but no query vector is available "
                            + "(embedding model missing or not loaded); using keyword", requestedMode);
                }
                try {
                    return switch (mode) {
                        case "vector" -> vectorOnly(searcher, request, queryVector, queries);
                        case "hybrid" -> hybrid(searcher, request, queryVector, queries,
                                tableIntent);
                        default -> keywordOnly(searcher, request, queries);
                    };
                } catch (IllegalArgumentException e) {
                    // Upgrade path: an index built before vectors existed, or a model
                    // with a different dimension. Keyword still works; rebuild fixes it.
                    log.warn("Vector search unavailable ({}); falling back to keyword", e.getMessage());
                    return keywordOnly(searcher, request, queries);
                }
            } finally {
                manager.release(searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    private static String effectiveMode(String requested, boolean vectorUsable) {
        String mode = requested == null ? "keyword" : requested.strip().toLowerCase(Locale.ROOT);
        if (!vectorUsable) {
            return "keyword";
        }
        return switch (mode) {
            // `deep` is a caller-facing opt-in for the passage cascade; retrieval
            // itself is hybrid. SearchService adds the cascade on top.
            case "vector" -> "vector";
            case "hybrid", "deep" -> "hybrid";
            default -> "keyword";
        };
    }

    /**
     * IBM PDFs are long, flat text where natural-language questions need OR
     * semantics plus phrase boosts; Spring AsciiDoc pages are short and benefit
     * from the precision of AND. This is deliberately product-scoped.
     */
    /**
     * The operator for this request: a {@code kb.products.<name>.bm25-operator}
     * override wins, otherwise the built-in product default applies.
     */
    QueryParser.Operator operatorFor(SearchRequest request) {
        return operatorFor(request, null);
    }

    private QueryParser.Operator operatorFor(SearchRequest request,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        return (effective == null
                ? ProductProfiles.operator(properties, request.product())
                : ProductProfiles.operator(effective.profile()))
                .orElseGet(() -> bm25Operator(request));
    }

    static QueryParser.Operator bm25Operator(SearchRequest request) {
        String product = request.product() == null
                ? ""
                : request.product().strip().toLowerCase(Locale.ROOT);
        return Set.of("db2", "db2-luw", "db2-zos", "cics", "cobol", "zos", "hlasm")
                .contains(product)
                || "home-assistant".equals(product)
                ? QueryParser.Operator.OR
                : QueryParser.Operator.AND;
    }

    /**
     * BM25 with the product-specific operator and two independent safety nets:
     * an identifier the corpus never spells exactly (skip the MUST clause once)
     * and an empty AND result (retry with OR). Both preserve the operator unless
     * the retry is the documented operator fallback.
     */
    private Bm25Hits bm25Search(IndexSearcher searcher, SearchRequest request,
            LuceneQueryFactory queries) throws IOException {
        QueryParser.Operator primary = operatorFor(request, queries.effectiveProfile());
        QueryParser.Operator fallback = primary == QueryParser.Operator.AND
                ? QueryParser.Operator.OR
                : QueryParser.Operator.AND;
        Set<String> identifiers = IdentifierExtractor.extractQuery(request.query());
        boolean hasIdentifiers = !identifiers.isEmpty();

        Query query = queries.build(request, primary);
        TopDocs topDocs = searcher.search(query, candidatePool());
        if (topDocs.scoreDocs.length == 0 && hasIdentifiers) {
            log.debug("BM25 found no postings for identifier(s) {} in '{}'; "
                    + "retrying without the identifier restriction", identifiers, request.query());
            query = queries.build(request, primary, false);
            topDocs = searcher.search(query, candidatePool());
        }
        if (topDocs.scoreDocs.length == 0) {
            query = queries.build(request, fallback);
            topDocs = searcher.search(query, candidatePool());
            if (topDocs.scoreDocs.length == 0 && hasIdentifiers) {
                log.debug("BM25 fallback operator still empty for identifier(s) {} in '{}'; "
                        + "retrying without the identifier restriction", identifiers,
                        request.query());
                query = queries.build(request, fallback, false);
                topDocs = searcher.search(query, candidatePool());
            }
        }
        return new Bm25Hits(query, topDocs);
    }

    private SearchOutcome keywordOnly(IndexSearcher searcher, SearchRequest request,
            LuceneQueryFactory queries) throws IOException {
        Bm25Hits bm25 = bm25Search(searcher, request, queries);
        ReachableHits reachable = bm25Reachable(searcher, request, bm25.query(), bm25.topDocs(), queries.effectiveProfile());
        return new SearchOutcome(reachable.hits(), reachable.totalMatches(),
                bm25.topDocs().totalHits.value(), "keyword", reachable.evidence(), Map.of(),
                new SearchStages(ranks(searcher, bm25.topDocs()), Map.of(), Map.of(), Map.of(),
                        Map.of(), List.of(), false, false, false, false));
    }

    private SearchOutcome vectorOnly(IndexSearcher searcher, SearchRequest request,
            float[] queryVector, LuceneQueryFactory queries) throws IOException {
        int k = vectorK();
        KnnFloatVectorQuery knn = new KnnFloatVectorQuery(
                LuceneFields.VECTOR, queryVector, k, queries.filter(request));
        TopDocs topDocs = searcher.search(knn, k);
        if (topDocs.scoreDocs.length == 0) {
            return keywordOnly(searcher, request, queries);
        }

        SnippetExtractor snippets = new SnippetExtractor(searcher, analyzer, request.maxSnippetTokens());
        StoredFields storedFields = searcher.storedFields();
        Map<Long, Integer> perDocument = new HashMap<>();
        // Count every hit that survives the cap, up to MAX_RESULTS, and keep the
        // reachable order before cutting the requested page. Both the total and
        // the evidence therefore stay independent of top_k/offset.
        List<RankedDoc> reachableOrder = new ArrayList<>();
        int rank = 0;
        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            rank++;
            if (reachableOrder.size() >= SearchRequest.MAX_RESULTS) {
                break;
            }
            Document doc = storedFields.document(scoreDoc.doc);
            if (!LuceneDocumentFactory.hasVectorWorthyText(doc.get(LuceneFields.BODY))) {
                continue;
            }
            long docId = Long.parseLong(doc.get(LuceneFields.DOC_ID));
            if (capReached(perDocument, docId, request, queries.effectiveProfile())) {
                continue;
            }
            reachableOrder.add(new RankedDoc(doc, scoreDoc, rank));
        }
        int window = (int) Math.min(reachableOrder.size(), request.retrievalSize());
        List<SearchHit> hits = new ArrayList<>(window);
        Map<Long, Double> vectorScores = new HashMap<>();
        for (int index = 0; index < window; index++) {
            RankedDoc ranked = reachableOrder.get(index);
            hits.add(toHit(ranked.document(), ranked.scoreDoc(),
                    snippets.fallback(ranked.document()), ranked.scoreDoc().score,
                    null, ranked.rank()));
            vectorScores.put(
                    Long.parseLong(ranked.document().get(LuceneFields.ID)),
                    (double) ranked.scoreDoc().score);
        }
        return new SearchOutcome(hits, reachableOrder.size(), topDocs.totalHits.value(), "vector",
                evidence(headBodies(reachableOrder)), vectorScores,
                new SearchStages(Map.of(), ranks(searcher, topDocs), Map.of(), Map.of(),
                        Map.of(), List.of(), false, false, false, false));
    }

    private SearchOutcome hybrid(IndexSearcher searcher, SearchRequest request, float[] queryVector,
            LuceneQueryFactory queries, io.github.dkruempe.kb.search.TableIntent.Decision tableIntent)
            throws IOException {
        Bm25Hits bm25Hits = bm25Search(searcher, request, queries);
        Query bm25Query = bm25Hits.query();
        TopDocs bm25 = bm25Hits.topDocs();

        int vectorK = vectorK();
        Set<String> identifiers = IdentifierExtractor.extractQuery(request.query());
        Query vectorFilter = queries.vectorFilter(request, identifiers);
        KnnFloatVectorQuery knn = new KnnFloatVectorQuery(
                LuceneFields.VECTOR, queryVector, vectorK, vectorFilter);
        TopDocs vector = searcher.search(knn, vectorK);
        if (vector.scoreDocs.length == 0 && !identifiers.isEmpty()) {
            // Identifier terms are rare in prose. Never lose the vector branch
            // just because the corpus does not spell the code exactly like the
            // question does; retry once with only the product/lang filter.
            log.debug("Identifier-filtered KNN returned no hits for '{}'; "
                    + "retrying without the identifier restriction", request.query());
            knn = new KnnFloatVectorQuery(
                    LuceneFields.VECTOR, queryVector, vectorK, queries.filter(request));
            vector = searcher.search(knn, vectorK);
        }
        if (vector.scoreDocs.length == 0) {
            ReachableHits reachable = bm25Reachable(searcher, request, bm25Query, bm25, queries.effectiveProfile());
            return new SearchOutcome(reachable.hits(), reachable.totalMatches(),
                    bm25.totalHits.value(), "keyword", reachable.evidence(), Map.of(),
                    new SearchStages(ranks(searcher, bm25), Map.of(), Map.of(), Map.of(),
                            Map.of(), List.of(), false, false, false, false));
        }

        StoredFields storedFields = searcher.storedFields();
        Map<Long, Candidate> byChunkId = new LinkedHashMap<>();
        List<Long> bm25Order = new ArrayList<>();
        Map<Long, Integer> bm25Ranks = new HashMap<>();
        int bm25Rank = 0;
        for (ScoreDoc scoreDoc : bm25.scoreDocs) {
            bm25Rank++;
            Candidate candidate = candidate(storedFields, scoreDoc, bm25Query);
            if (byChunkId.putIfAbsent(candidate.chunkId(), candidate) == null) {
                bm25Order.add(candidate.chunkId());
            }
            bm25Ranks.putIfAbsent(candidate.chunkId(), bm25Rank);
        }
        Set<Long> bm25ChunkIds = new HashSet<>(bm25Order);
        int minOverlap = properties.getSearch().getMinLexicalOverlap();
        Set<String> queryTokens = minOverlap > 0
                ? Answerability.contentTokens(request.query())
                : Set.of();
        List<Long> vectorOrder = new ArrayList<>();
        Map<Long, Integer> vectorRanks = new HashMap<>();
        Map<Long, Double> vectorScores = new HashMap<>();
        int vectorRank = 0;
        for (ScoreDoc scoreDoc : vector.scoreDocs) {
            vectorRank++;
            Candidate candidate = candidate(storedFields, scoreDoc, null);
            // A handful of PDF layout artefacts are one character long ("©") or
            // contain only a date/number. Their tiny embedding is close to every
            // query and would otherwise flood the fused ranking. They stay in
            // BM25 (and in the citation store), but not in the vector branch.
            if (!LuceneDocumentFactory.hasVectorWorthyText(
                    candidate.document().get(LuceneFields.BODY))) {
                continue;
            }
            // Explainability gate: a vector-only hit whose passage shares no
            // vocabulary with the question cannot be justified to the caller.
            // BM25 candidates are never removed here: the lexical branch is
            // itself the evidence.
            if (minOverlap > 0 && !bm25ChunkIds.contains(candidate.chunkId())
                    && lexicalOverlap(candidate.document().get(LuceneFields.BODY), queryTokens)
                            < minOverlap) {
                continue;
            }
            // Keep the BM25 candidate for snippets (it has query terms).
            byChunkId.putIfAbsent(candidate.chunkId(), candidate);
            vectorOrder.add(candidate.chunkId());
            vectorRanks.putIfAbsent(candidate.chunkId(), vectorRank);
            vectorScores.put(candidate.chunkId(), (double) candidate.scoreDoc().score);
        }
        if (vectorOrder.isEmpty()) {
            // The lexical-overlap gate removed every vector candidate. There is
            // no semantic evidence left to fuse, so answer with BM25 instead of
            // an empty hybrid result.
            ReachableHits reachable = bm25Reachable(searcher, request, bm25Query, bm25, queries.effectiveProfile());
            return new SearchOutcome(reachable.hits(), reachable.totalMatches(),
                    bm25.totalHits.value(), "keyword", reachable.evidence(), Map.of(),
                    new SearchStages(ranks(searcher, bm25), Map.of(), Map.of(), Map.of(),
                            Map.of(), List.of(), false,
                            tableIntent != null && tableIntent.prefilter(), false, false));
        }

        // Table branch: a second BM25 query restricted to chunk_kind=table.
        // It is fused as a third RRF list so exact table evidence is not
        // dependent on the heading prior or the per-document cap.
        java.util.List<Long> tableOrder = new ArrayList<>();
        Map<Long, Integer> tableRanks = new HashMap<>();
        TableBranchPolicy tablePolicy = TableBranchPolicy.evaluate(
                request, tableIntent, queryVector != null, properties,
                queries.effectiveProfile());
        if (tablePolicy.active()) {
            TopDocs tableDocs = searcher.search(queries.tableBranch(request),
                    Math.max(1, properties.getSearch().getTableBranchTopK()));
            StoredFields tableFields = searcher.storedFields();
            int tableRank = 0;
            for (ScoreDoc scoreDoc : tableDocs.scoreDocs) {
                tableRank++;
                Candidate candidate = candidate(tableFields, scoreDoc, null);
                tableOrder.add(candidate.chunkId());
                tableRanks.putIfAbsent(candidate.chunkId(), tableRank);
                byChunkId.putIfAbsent(candidate.chunkId(), candidate);
            }
        }
        double tableCoverage = -1.0;
        if (tablePolicy.active() && !tableOrder.isEmpty()) {
            Set<String> tableQueryTokens = Answerability.contentTokens(request.query());
            Candidate bestTable = byChunkId.get(tableOrder.get(0));
            if (bestTable != null && !tableQueryTokens.isEmpty()) {
                tableCoverage = (double) lexicalOverlap(
                        bestTable.document().get(LuceneFields.BODY), tableQueryTokens)
                        / tableQueryTokens.size();
            }
        }
        boolean tableBranchActive = tablePolicy.active() && !tableOrder.isEmpty()
                && (tableIntent.explicitTable() || tableCoverage >= 0.3);

        // Lexical anchor: the strongest BM25 chunk that the vector branch does
        // not corroborate. Such a chunk is exactly the one RRF under-rates (it
        // collects only the BM25 term) and the per-document cap then evicts, so
        // the lexically best evidence of a query disappears from hybrid. A BM25
        // top-1 that the vector branch also found needs no protection, and
        // anchoring every document displaces section hits (chunking 1.000 ->
        // 0.966), so only this single unconfirmed hit is exempt from the cap.
        boolean unscoped = request.product() == null || request.product().isBlank();
        Set<Long> vectorChunks = new HashSet<>(vectorOrder);
        Set<Long> anchorChunks = unscoped && !bm25Order.isEmpty()
                && !vectorChunks.contains(bm25Order.get(0))
                        ? Set.of(bm25Order.get(0))
                        : Set.of();
        if (tableBranchActive && !tableOrder.isEmpty()) {
            Set<Long> withTable = new HashSet<>(anchorChunks);
            withTable.add(tableOrder.get(0));
            anchorChunks = Set.copyOf(withTable);
        }

        // The heading signals were tuned on IBM manuals. Applying them to a
        // mixed-product query gives IBM candidates a boost that Spring pages
        // never receive, so "Spring Batch" could rank a z/OS batch chapter
        // above the Spring Batch section. Restrict them to explicit IBM scope.
        boolean ibmScope = LuceneQueryFactory.isIbmProduct(request.product())
                || (unscoped && properties.getSearch().isUnscopedHeadingRerank()
                        && !hasNonIbmSignal(request.query()));
        boolean unscopedHeadingTokenRerank = unscoped
                && properties.getSearch().isUnscopedHeadingTokenRerankEnabled()
                && !io.github.dkruempe.kb.search.ZeroHitDiagnosis.looksGerman(
                        request.query());
        boolean postgresHeadingTokenRerank =
                properties.getSearch().isPostgresHeadingTokenRerankEnabled()
                && unscoped
                && !io.github.dkruempe.kb.search.ZeroHitDiagnosis.looksGerman(
                        request.query());
        boolean postgresScopedHeadingTokenRerank =
                properties.getSearch().isPostgresScopedHeadingTokenRerankEnabled()
                && !unscoped
                && "postgresql".equals(io.github.dkruempe.kb.search.ProductScope.normalize(request.product()))
                && !io.github.dkruempe.kb.search.ZeroHitDiagnosis.looksGerman(
                        request.query());
        boolean headingTokenIbm = ibmScope || unscopedHeadingTokenRerank;
        io.github.dkruempe.kb.search.EffectiveProductProfile effective =
                queries.effectiveProfile();
        boolean headingTokens = effective == null
                || effective.profile().getHeadingTokenRerank() == null
                || effective.profile().getHeadingTokenRerank();
        // Query tokenisation, stemming and identifier detection are the same for
        // every candidate; do them once, not ~93 times.
        HeadingTokenRerank.QueryContext headingQuery =
                (headingTokenIbm || postgresHeadingTokenRerank || postgresScopedHeadingTokenRerank) && headingTokens
                ? HeadingTokenRerank.prepareQuery(request.query(), !identifiers.isEmpty())
                : null;
        // Heading signal: exact cosine between the query and the stored heading
        // vector of every fused candidate. Storing the vector instead
        // of a KNN field avoids the global top-K cut, which would silently
        // withhold the heading score from candidates outside that cut.
        // Identifier queries stay on the exact-match path.
        Map<Long, Double> headingSimilarity = Map.of();
        int tableQueryTokens = Answerability.contentTokens(request.query()).size();
        boolean tableHeadingOff = tableBranchActive
                && (tableIntent.explicitTable() || tableCoverage >= 0.5
                        || (tableCoverage >= 0.33 && tableQueryTokens <= 4));
        if (ibmScope && headingBranchEnabled(effective) && identifiers.isEmpty()
                && !tableHeadingOff) {
            Map<Long, Double> scores = new HashMap<>();
            for (Map.Entry<Long, Candidate> entry : byChunkId.entrySet()) {
                if (!isIbmProduct(entry.getValue().document().get(LuceneFields.PRODUCT))) {
                    continue;
                }
                BytesRef bytes = entry.getValue().document()
                        .getBinaryValue(LuceneFields.HEADING_VECTOR);
                if (bytes == null) {
                    continue;
                }
                float[] headingVector = VectorCodec.decodeAny(
                        Arrays.copyOfRange(bytes.bytes, bytes.offset, bytes.offset + bytes.length),
                        vectorDim);
                double cosine = 0.0;
                for (int i = 0; i < vectorDim; i++) {
                    cosine += (double) queryVector[i] * headingVector[i];
                }
                if (cosine > 0.0) {
                    scores.put(entry.getKey(), cosine);
                }
            }
            headingSimilarity = scores;
        }

        int rrfK = Math.max(1, properties.getSearch().getRrfK());
        Map<Long, Double> fused = tableBranchActive
                ? RrfFusion.fuse(bm25Order, vectorOrder, tableOrder, rrfK,
                        bm25Weight(request, effective), vectorWeight(request, effective),
                        tablePolicy.weight())
                : RrfFusion.fuse(bm25Order, vectorOrder, rrfK,
                        bm25Weight(request, effective), vectorWeight(request, effective));
        // RRF only sees ranks, so an IBM section whose heading repeats the
        // question can lose to prose. Lift by heading token overlap before MMR;
        // scores only grow, so the candidate set and the per-doc cap are intact.
        Map<Long, Double> reranked = new LinkedHashMap<>(fused.size());
        Map<Long, Double> headingScores = headingSimilarity;
        boolean applyHeadingBoost = ibmScope && !headingScores.isEmpty()
                && headingWeight(effective) > 0.0;
        // Heading similarity is only trustworthy within one document: across
        // manuals the manual title dominates the embedding, within a manual the
        // heading path separates sibling sections. Normalising per document
        // therefore improves "right document, wrong section" misses without
        // disturbing the cross-document order that BM25 already gets right.
        Map<Long, double[]> headingRangeByDoc = new HashMap<>();
        if (applyHeadingBoost) {
            for (Map.Entry<Long, Double> entry : fused.entrySet()) {
                Candidate candidate = byChunkId.get(entry.getKey());
                double similarity = headingScores.getOrDefault(entry.getKey(), 0.0);
                if (candidate == null
                        || !isIbmProduct(candidate.document().get(LuceneFields.PRODUCT))) {
                    continue;
                }
                double[] range = headingRangeByDoc.computeIfAbsent(candidate.docId(),
                        ignored -> new double[] {Double.MAX_VALUE, -Double.MAX_VALUE});
                range[0] = Math.min(range[0], similarity);
                range[1] = Math.max(range[1], similarity);
            }
        }
        for (Map.Entry<Long, Double> entry : fused.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            // Keep the unboosted fusion value: the UI/MCP expose it as score_raw
            // so a boosted IBM hit is not mistaken for a different scale.
            double rawScore = entry.getValue();
            double score = rawScore;
            if (headingQuery != null && candidate != null) {
                boolean includePostgres = postgresHeadingTokenRerank || postgresScopedHeadingTokenRerank;
                double coefficient = includePostgres
                        ? properties.getSearch().getPostgresHeadingTokenBoost()
                        : properties.getSearch().getHeadingTokenBoost();
                score = HeadingTokenRerank.adjust(score,
                        candidate.document().get(LuceneFields.PRODUCT),
                        headingQuery,
                        candidate.document().get(LuceneFields.HEADING_PATH),
                        properties.getSearch().isIdentifierBoost(),
                        coefficient,
                        properties.getSearch().isHeadingTokenLeafOnly(),
                        includePostgres,
                        properties.getSearch().isCicsIdentifierHeadingRerankEnabled(),
                        headingTokenIbm);
            }
            if (applyHeadingBoost && candidate != null
                    && isIbmProduct(candidate.document().get(LuceneFields.PRODUCT))) {
                double similarity = headingScores.getOrDefault(entry.getKey(), 0.0);
                double[] range = headingRangeByDoc.get(candidate.docId());
                double normalized = 0.0;
                if (range != null && range[1] > range[0] && similarity > 0.0) {
                    normalized = (similarity - range[0]) / (range[1] - range[0]);
                }
                score *= 1.0 + headingWeight(effective) * normalized;
            }
            reranked.put(entry.getKey(), score);
        }
        boostPolicy.apply(reranked, chunkId -> {
            Candidate candidate = byChunkId.get(chunkId);
            return candidate == null ? null : candidate.document();
        }, request.query(), effective);
        applyUnscopedProductPrior(request, reranked, byChunkId);
        applyEvidenceSoftBoost(request, reranked, byChunkId);
        SnippetExtractor snippets = new SnippetExtractor(searcher, analyzer, request.maxSnippetTokens());
        List<MmrDiversifier.Candidate> mmrCandidates = new ArrayList<>(reranked.size());
        for (Map.Entry<Long, Double> entry : reranked.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate != null) {
                mmrCandidates.add(new MmrDiversifier.Candidate(candidate.chunkId(),
                        candidate.docId(), entry.getValue(),
                        candidate.document().get(LuceneFields.BODY),
                        anchorChunks.contains(candidate.chunkId())));
            }
        }
        // The page only needs max(retrievalSize, evidence window) selections,
        // except multi-product promotion which must see the full reachable
        // ranking so its head slot and duplicate removal do not depend on the
        // requested page. total_matches still reports the exact reachable
        // count (bounded by MAX_RESULTS).
        double mmrLambda = effective != null && effective.profile().getMmrLambda() != null
                ? effective.profile().getMmrLambda()
                : properties.getSearch().getMmrLambda();
        int maxChunksPerDoc = maxChunksPerDoc(request, queries.effectiveProfile());
        List<String> promotionProducts = multiProductHeadProducts(request);
        int selectionLimit = promotionProducts.size() > 1
                ? SearchRequest.MAX_RESULTS
                : Math.max(request.retrievalSize(), EVIDENCE_WINDOW);
        MmrDiversifier.Selection selection = MmrDiversifier.selectWithReachable(
                mmrCandidates, mmrLambda, maxChunksPerDoc, selectionLimit);
        List<Long> diversified = ensureMultiProductHead(promotionProducts,
                selection.chunkIds(), reranked, byChunkId);
        long totalMatches = selection.reachableCount();
        int window = (int) Math.min(diversified.size(), request.retrievalSize());
        List<SearchHit> hits = new ArrayList<>(window);
        for (int index = 0; index < window; index++) {
            Long chunkId = diversified.get(index);
            Candidate candidate = byChunkId.get(chunkId);
            String snippet = candidate.snippetQuery() == null
                    ? snippets.fallback(candidate.document())
                    : snippets.extract(candidate.document(), candidate.scoreDoc(),
                            candidate.snippetQuery(), identifiers);
            double finalScore = reranked.get(chunkId);
            double rawScore = fused.get(chunkId);
            double scoreBoost = rawScore > 0.0 ? finalScore / rawScore : 1.0;
            hits.add(toHit(candidate.document(), candidate.scoreDoc(), snippet,
                    finalScore, bm25Ranks.get(chunkId), vectorRanks.get(chunkId),
                    rawScore, scoreBoost, tableRanks.get(chunkId)));
        }
        return new SearchOutcome(hits, totalMatches, reranked.size(), "hybrid",
                evidence(headBodies(byChunkId, diversified)), vectorScores,
                new SearchStages(bm25Ranks, vectorRanks, tableRanks, fused, reranked,
                        diversified, tableBranchActive,
                        tableIntent != null && tableIntent.prefilter(),
                        tableIntent != null && tableIntent.lookup(), false, tableCoverage));
    }

    /**
     * Products whose coverage the head promotion must guarantee, or an empty
     * list when promotion is disabled, the request is explicitly scoped, or
     * fewer than two products are involved. Computing it before selection lets
     * the hybrid path select the full reachable ranking only when promotion can
     * actually reorder it.
     */
    private List<String> multiProductHeadProducts(SearchRequest request) {
        if (!properties.getSearch().isMultiProductScopeEnabled()
                || (request.product() != null && !request.product().isBlank())) {
            return List.of();
        }
        List<String> products = new ArrayList<>(
                ProductScope.detectProducts(request.query()));
        if (products.isEmpty() && properties.getSearch().isEvidenceProductDiversityEnabled()) {
            io.github.dkruempe.kb.search.ProductEvidence.Decision decision =
                    evidenceDecision(request);
            if (decision != null && (decision.strength()
                    == io.github.dkruempe.kb.search.ProductEvidence.Strength.WEAK
                    || decision.strength()
                            == io.github.dkruempe.kb.search.ProductEvidence.Strength.AMBIGUOUS)) {
                int topN = Math.max(1,
                        properties.getSearch().getEvidenceProductDiversityTopN());
                int added = 0;
                for (io.github.dkruempe.kb.search.ProductEvidence.ProductScore score
                        : decision.scores()) {
                    if (added >= topN) {
                        break;
                    }
                    if (score.product() != null && !products.contains(score.product())) {
                        products.add(score.product());
                        added++;
                    }
                }
            }
        }
        return List.copyOf(products);
    }

    /**
     * When a query explicitly names several products, the fused head must not
     * be monopolised by one corpus. The full reachable ranking is stable across
     * offsets and top_k; promotion is applied to that full order before any
     * page is sliced. For every named product missing from the fixed top-10
     * head, its best-scoring reachable candidate is moved into a fixed early
     * slot (rank 3/4), removing its later occurrence so no duplicate or gap is
     * introduced. The selection already respects the per-document cap.
     */
    private List<Long> ensureMultiProductHead(List<String> products, List<Long> selected,
            Map<Long, Double> scores, Map<Long, Candidate> byChunkId) {
        if (products.size() <= 1 || selected.size() <= 1) {
            return selected;
        }
        List<Long> ordered = new ArrayList<>(selected);
        int insertionBase = Math.min(2, Math.max(0, ordered.size() - 1));
        int slot = 0;
        for (String product : products) {
            List<String> values = ProductScope.filterValues(product);
            int head = Math.min(MULTI_PRODUCT_HEAD_WINDOW, ordered.size());
            boolean present = false;
            for (int index = 0; index < head; index++) {
                Candidate candidate = byChunkId.get(ordered.get(index));
                if (candidate != null && values.contains(ProductScope.normalize(
                        candidate.document().get(LuceneFields.PRODUCT)))) {
                    present = true;
                    break;
                }
            }
            if (present) {
                continue;
            }
            Long bestChunk = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (Long chunkId : ordered) {
                Candidate candidate = byChunkId.get(chunkId);
                Double score = scores.get(chunkId);
                if (candidate == null || score == null || score <= bestScore
                        || !values.contains(ProductScope.normalize(
                                candidate.document().get(LuceneFields.PRODUCT)))) {
                    continue;
                }
                bestChunk = chunkId;
                bestScore = score;
            }
            if (bestChunk == null) {
                continue;
            }
            int existingIndex = ordered.indexOf(bestChunk);
            if (existingIndex < 0 || existingIndex < head) {
                continue;
            }
            ordered.remove(existingIndex);
            int position = Math.min(insertionBase + slot, head - 1);
            ordered.add(Math.min(position, ordered.size()), bestChunk);
            slot++;
        }
        return List.copyOf(ordered);
    }

    /**
     * Experimental soft product boost for unscoped WEAK/AMBIGUOUS evidence.
     * The top-N evidence products multiply candidate scores by
     * {@code 1 + weight * normalizedScore}; it never filters and defaults off.
     */
    private void applyEvidenceSoftBoost(SearchRequest request, Map<Long, Double> scores,
            Map<Long, Candidate> byChunkId) {
        double weight = properties.getSearch().getEvidenceSoftBoostWeight();
        if (!(weight > 0.0) || (request.product() != null && !request.product().isBlank())) {
            return;
        }
        io.github.dkruempe.kb.search.ProductEvidence.Decision decision =
                evidenceDecision(request);
        if (decision == null
                || (decision.strength()
                        != io.github.dkruempe.kb.search.ProductEvidence.Strength.WEAK
                    && decision.strength()
                            != io.github.dkruempe.kb.search.ProductEvidence.Strength.AMBIGUOUS)) {
            return;
        }
        int topN = Math.max(1, properties.getSearch().getEvidenceSoftBoostTopN());
        List<io.github.dkruempe.kb.search.ProductEvidence.ProductScore> top =
                decision.scores().stream().limit(topN).toList();
        if (top.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate == null) {
                continue;
            }
            String product = candidate.document().get(LuceneFields.PRODUCT);
            for (io.github.dkruempe.kb.search.ProductEvidence.ProductScore score : top) {
                if (ProductScope.appliesToScope(score.product(), product)) {
                    double multiplier = 1.0 + weight * score.score();
                    entry.setValue(entry.getValue() * multiplier);
                    break;
                }
            }
        }
    }

    /** ProductEvidence for the effective query, or null when unavailable. */
    private io.github.dkruempe.kb.search.ProductEvidence.Decision evidenceDecision(
            SearchRequest request) {
        List<String> tokens = new ArrayList<>(Answerability.contentTokens(request.query()));
        if (tokens.isEmpty()) {
            return null;
        }
        try {
            double headingWeight = properties.getSearch().getProductEvidenceHeadingWeight();
            ProductTermStats stats = headingWeight > 0.0
                    ? productTermStats(tokens, true)
                    : productTermStats(tokens);
            io.github.dkruempe.kb.search.ProductEvidence.Config config =
                    new io.github.dkruempe.kb.search.ProductEvidence.Config(
                            properties.getSearch().getProductEvidenceMinScore(),
                            properties.getSearch().getProductEvidenceClearMargin(),
                            properties.getSearch().getProductEvidenceAmbiguousMargin(),
                            properties.getSearch().getProductEvidenceMinCoverage(),
                            properties.getSearch().getProductEvidenceSmoothingDocs(),
                            properties.getSearch().getProductEvidenceMaxDocFreqRatio());
            return io.github.dkruempe.kb.search.ProductEvidence.analyze(null, tokens, stats,
                    config, headingWeight);
        } catch (IOException | RuntimeException e) {
            log.debug("Evidence decision unavailable: {}", e.getMessage());
            return null;
        }
    }

    /**
     * The unscoped heading rerank is not applied when the query carries a
     * non-IBM signal. Generic table/lock vocabulary is excluded too: it is
     * ambiguous across Db2 LUW, z/OS and PostgreSQL, and the mixed-set
     * measurement showed that lifting IBM candidates there demoted the correct
     * Db2 LUW hit.
     */
    private static boolean hasNonIbmSignal(String query) {
        for (String product : io.github.dkruempe.kb.search.ProductScope.detectProducts(query)) {
            String normalized = io.github.dkruempe.kb.search.ProductScope.normalize(product);
            boolean ibm = io.github.dkruempe.kb.search.ProductScope.isDb2(normalized)
                    || "cics".equals(normalized) || "cobol".equals(normalized)
                    || "hlasm".equals(normalized) || "zos".equals(normalized);
            if (!ibm) {
                return true;
            }
        }
        if (java.util.regex.Pattern.compile(
                "(?iu)\\b(?:spring|logback|actuator|hibernate|jpa|maven|gradle|junit|"
                        + "docker|kubernetes|kubectl|postgres|postgresql|oracle|redis|kafka|"
                        + "typescript|javascript|node|home\\s+assistant|prometheus|grafana|"
                        + "elastic)\\b").matcher(query).find()) {
            return true;
        }
        boolean genericTable = java.util.regex.Pattern.compile(
                "(?iu)\\b(?:lock|sperr\\w*|table|tabelle)\\b").matcher(query).find();
        return genericTable && !hasIbmSignal(query);
    }

    /**
     * The unscoped heading rerank is only safe when the query itself carries an
     * IBM-specific signal (identifier, product name or IBM term). Generic
     * "lock a table" questions are ambiguous across Db2 LUW, z/OS and
     * PostgreSQL; lifting IBM candidates there measurably demoted the correct
     * Db2 LUW hit in the mixed set.
     */
    private static boolean hasIbmSignal(String query) {
        if (!IdentifierExtractor.extractQuery(query).isEmpty()) {
            return true;
        }
        for (String product : io.github.dkruempe.kb.search.ProductScope.detectProducts(query)) {
            String normalized = io.github.dkruempe.kb.search.ProductScope.normalize(product);
            if (io.github.dkruempe.kb.search.ProductScope.isDb2(normalized)
                    || "cics".equals(normalized) || "cobol".equals(normalized)
                    || "hlasm".equals(normalized) || "zos".equals(normalized)) {
                return true;
            }
        }
        return java.util.regex.Pattern.compile(
                "(?iu)\\b(?:sqlcode|sqlstate|jcl|racf|smf|ispf|sdsf|idcams|dfsms|"
                        + "commarea|csect|dsect)\\b").matcher(query).find();
    }

    /**
     * Unscoped-only evidence prior. The candidate head already contains the
     * products the corpus considers plausible; when one of them clearly
     * dominates, its hits are lifted without filtering anything out. This is
     * deterministic, needs no new index structure and is disabled at weight 0
     * until the corpus measurement justifies it.
     */
    private void applyUnscopedProductPrior(SearchRequest request, Map<Long, Double> scores,
            Map<Long, Candidate> byChunkId) {
        double weight = properties.getSearch().getUnscopedProductPriorWeight();
        if (weight <= 0.0 || (request.product() != null && !request.product().isBlank())) {
            return;
        }
        int minHits = Math.max(1, properties.getSearch().getUnscopedProductPriorMinHits());
        double margin = Math.max(1.0, properties.getSearch().getUnscopedProductPriorMargin());
        List<Map.Entry<Long, Double>> head = scores.entrySet().stream()
                .sorted(Map.Entry.<Long, Double>comparingByValue().reversed())
                .limit(20)
                .toList();
        Map<String, Integer> counts = new HashMap<>();
        for (Map.Entry<Long, Double> entry : head) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate == null) {
                continue;
            }
            String product = candidate.document().get(LuceneFields.PRODUCT);
            if (product != null && !product.isBlank()) {
                counts.merge(product, 1, Integer::sum);
            }
        }
        String dominant = null;
        int best = 0;
        int second = 0;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > best) {
                second = best;
                best = entry.getValue();
                dominant = entry.getKey();
            } else if (entry.getValue() > second) {
                second = entry.getValue();
            }
        }
        if (dominant == null || best < minHits || best < margin * second) {
            return;
        }
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate != null && dominant.equals(candidate.document().get(LuceneFields.PRODUCT))) {
                entry.setValue(entry.getValue() * weight);
            }
        }
    }

    /**
     * Counts cap-passing candidates to produce a window-independent total, but
     * only extracts snippets for the requested window.
     */
    private ReachableHits bm25Reachable(IndexSearcher searcher, SearchRequest request, Query query,
            TopDocs topDocs, io.github.dkruempe.kb.search.EffectiveProductProfile effective)
            throws IOException {
        SnippetExtractor snippets = new SnippetExtractor(searcher, analyzer, request.maxSnippetTokens());
        Set<String> identifiers = IdentifierExtractor.extractQuery(request.query());
        StoredFields storedFields = searcher.storedFields();
        Map<Long, Integer> perDocument = new HashMap<>();
        // Resolve the reachable order first, then materialise the requested
        // page from it. The count and the evidence head are therefore fixed by
        // the query, not by top_k/offset.
        List<RankedDoc> reachableOrder = new ArrayList<>();
        int rank = 0;
        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            rank++;
            if (reachableOrder.size() >= SearchRequest.MAX_RESULTS) {
                break;
            }
            Document doc = storedFields.document(scoreDoc.doc);
            long docId = Long.parseLong(doc.get(LuceneFields.DOC_ID));
            if (capReached(perDocument, docId, request, effective)) {
                continue;
            }
            reachableOrder.add(new RankedDoc(doc, scoreDoc, rank));
        }
        int window = (int) Math.min(reachableOrder.size(), request.retrievalSize());
        List<SearchHit> hits = new ArrayList<>(window);
        for (int index = 0; index < window; index++) {
            RankedDoc ranked = reachableOrder.get(index);
            String snippet = snippets.extract(ranked.document(), ranked.scoreDoc(), query,
                    identifiers);
            hits.add(toHit(ranked.document(), ranked.scoreDoc(), snippet,
                    ranked.scoreDoc().score, ranked.rank(), null));
        }
        return new ReachableHits(hits, reachableOrder.size(), evidence(headBodies(reachableOrder)));
    }

    private boolean capReached(Map<Long, Integer> perDocument, long docId, SearchRequest request,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        int seen = perDocument.getOrDefault(docId, 0);
        if (seen >= Math.max(1, maxChunksPerDoc(request, effective))) {
            return true;
        }
        perDocument.put(docId, seen + 1);
        return false;
    }

    /** 1-based chunk-id ranks for one branch, used only by stage diagnostics. */
    private Map<Long, Integer> ranks(IndexSearcher searcher, TopDocs topDocs) throws IOException {
        Map<Long, Integer> ranks = new HashMap<>();
        StoredFields storedFields = searcher.storedFields();
        int rank = 0;
        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            rank++;
            ranks.putIfAbsent(Long.parseLong(
                    storedFields.document(scoreDoc.doc).get(LuceneFields.ID)), rank);
        }
        return ranks;
    }

    private Candidate candidate(StoredFields storedFields, ScoreDoc scoreDoc, Query snippetQuery)
            throws IOException {
        Document doc = storedFields.document(scoreDoc.doc);
        return new Candidate(
                Long.parseLong(doc.get(LuceneFields.ID)),
                Long.parseLong(doc.get(LuceneFields.DOC_ID)),
                doc, scoreDoc, snippetQuery);
    }

    private SearchHit toHit(Document doc, ScoreDoc scoreDoc, String snippet, double score) {
        return toHit(doc, scoreDoc, snippet, score, null, null);
    }

    private SearchHit toHit(Document doc, ScoreDoc scoreDoc, String snippet, double score,
            Integer keywordRank, Integer vectorRank) {
        // Keyword/vector scores are not boosted, so the final value is also the
        // raw value.
        return toHit(doc, scoreDoc, snippet, score, keywordRank, vectorRank, score, 1.0);
    }

    private SearchHit toHit(Document doc, ScoreDoc scoreDoc, String snippet, double score,
            Integer keywordRank, Integer vectorRank, double rawScore, double scoreBoost) {
        return toHit(doc, scoreDoc, snippet, score, keywordRank, vectorRank, rawScore,
                scoreBoost, null);
    }

    private SearchHit toHit(Document doc, ScoreDoc scoreDoc, String snippet, double score,
            Integer keywordRank, Integer vectorRank, double rawScore, double scoreBoost,
            Integer tableRank) {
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
                score,
                snippet,
                intField(doc, LuceneFields.LINE_START),
                intField(doc, LuceneFields.LINE_END),
                intOrNull(doc, LuceneFields.PAGE_FROM),
                intOrNull(doc, LuceneFields.PAGE_TO),
                keywordRank,
                vectorRank,
                doc.get(LuceneFields.CHUNK_KIND),
                intOrNull(doc, LuceneFields.SECTION_ORDINAL),
                rawScore,
                scoreBoost,
                intOrNull(doc, LuceneFields.SOURCE_LINE_START),
                intOrNull(doc, LuceneFields.SOURCE_LINE_END),
                tableRank);
    }

    /** Number of query content tokens that also occur in the passage body. */
    private static int lexicalOverlap(String body, Set<String> queryTokens) {
        if (body == null || body.isBlank() || queryTokens.isEmpty()) {
            return 0;
        }
        Set<String> bodyTokens = Answerability.contentTokens(body);
        int overlap = 0;
        for (String token : queryTokens) {
            if (bodyTokens.contains(token)) {
                overlap++;
            }
        }
        return overlap;
    }

    private static Integer intOrNull(Document doc, String field) {
        var number = doc.getField(field);
        return number == null || number.numericValue() == null
                ? null
                : number.numericValue().intValue();
    }

    /**
     * Fixed BM25 candidate pool, independent of {@code top_k}/{@code offset}.
     * The pool is the configured branch width, not the request window: a
     * request-dependent pool made {@code total_matches} a property of the page
     * and silently changed the fused ranking between two calls. 60 is the
     * historical 6x window at the default top_k=10, so the documented eval
     * baseline stays reproducible while the request window no longer matters.
     */
    private int candidatePool() {
        return Math.max(60, properties.getSearch().getBm25TopK());
    }

    /**
     * Fixed KNN candidate count, independent of {@code top_k}/{@code offset},
     * for the same reason: the vector branch keeps its configured width.
     */
    private int vectorK() {
        return Math.min(1000, Math.max(1, properties.getSearch().getVectorTopK()));
    }

    /** Profile cap first, then the per-product map, then the global default. */
    private int maxChunksPerDoc(SearchRequest request,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        Integer profileValue = effective == null
                ? ProductProfiles.maxChunksPerDoc(properties, request.product())
                : ProductProfiles.maxChunksPerDoc(effective.profile());
        return profileValue != null
                ? profileValue
                : properties.getSearch().maxChunksPerDoc(request.product());
    }

    private double bm25Weight(SearchRequest request,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        return SearchWeights.bm25Weight(request, properties, effective);
    }

    /**
     * Unscoped KNN is dominated by long, generic manual chunks whose
     * mean-pooled embeddings sit close to the corpus centroid. With a product
     * filter that neighbourhood disappears, so the vector branch keeps its full
     * weight there and is damped only when no product constrains the query.
     */
    private double vectorWeight(SearchRequest request,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        if (effective != null && effective.profile().getRrfVectorWeight() != null) {
            return effective.profile().getRrfVectorWeight();
        }
        if (request.product() == null || request.product().isBlank()) {
            return properties.getSearch().getRrfVectorWeightUnscoped();
        }
        return properties.getSearch().getRrfVectorWeight();
    }

    private boolean headingBranchEnabled(
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        return headingWeight(effective) > 0.0;
    }

    /**
     * The heading vector is tuned for the long, flat IBM PDFs; short Spring
     * pages already rank well and must not be perturbed by a noisy signal.
     */
    private static boolean isIbmProduct(String product) {
        return product != null && IBM_PRODUCTS.contains(product.toLowerCase(Locale.ROOT));
    }

    private double headingWeight(
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        if (effective != null && effective.profile().getHeadingVectorBoost() != null) {
            return effective.profile().getHeadingVectorBoost();
        }
        return properties.getSearch().getHeadingVectorBoost();
    }

    /**
     * The stored heading vector can be float16 instead of float32
     * ({@code kb.index.heading-vector-encoding}). The reader does not need this
     * flag; it detects the width per document from the stored byte length.
     */
    private boolean halfPrecisionHeadingVector() {
        return properties.getIndex().isHalfPrecisionHeadingVector();
    }

    /**
     * Cross-document authority prior, applied after fusion and the heading
     * reranks but before MMR picks the final order. The heading signals compare
     * sections within one manual; this multiplier is the only place where the
     * manual itself can weigh in ("right topic, wrong manual"). It is disabled
     * at the default boost 0.0, so the fused order and every score stay
     * byte-identical. Keyword/vector modes keep their branch order; there is no
     * fusion value to multiply there.
     */
    @Override
    public IndexStats stats() throws IOException {
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                throw new IOException("Lucene index is closed");
            }
            IndexSearcher searcher = manager.acquire();
            try {
                return new IndexStats(
                        searcher.getIndexReader().numDocs(),
                        searcher.getIndexReader().leaves().size());
            } finally {
                manager.release(searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    /**
     * Reads the vectors from the Lucene vector data rather than from the
     * embedding cache: the field is indexed, not stored, but the reader
     * exposes the exact values the HNSW graph was built from. That keeps the
     * probe independent of Derby/the cache and prevents a cache row that no
     * longer matches the index from inflating recall.
     *
     * <p>Samples are spread over the vector ordinals with a fixed stride, so
     * truncating at the time budget still yields an index-wide sample rather
     * than only the first leaf. No filter is applied: the question is whether
     * the chunk can be found at all, and a per-document filter would hide
     * graph-level misses behind a smaller search space.</p>
     */
    @Override
    public AnnRecall annSelfRecall(int samples) throws IOException {
        if (samples <= 0) {
            return AnnRecall.DISABLED;
        }
        long started = System.nanoTime();
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                throw new IOException("Lucene index is closed");
            }
            IndexSearcher searcher = manager.acquire();
            try {
                return annSelfRecall(searcher, samples, started);
            } finally {
                manager.release(searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    private AnnRecall annSelfRecall(IndexSearcher searcher, int samples, long started)
            throws IOException {
        {
            List<LeafReaderContext> leaves = searcher.getIndexReader().leaves();
            FloatVectorValues[] vectorLeaves = new FloatVectorValues[leaves.size()];
            org.apache.lucene.util.Bits[] liveDocsByLeaf =
                    new org.apache.lucene.util.Bits[leaves.size()];
            int[] leafDocBase = new int[leaves.size()];
            int[] leafOrdinalBase = new int[leaves.size()];
            int vectorLeavesCount = 0;
            int total = 0;
            for (LeafReaderContext leaf : leaves) {
                FloatVectorValues values = leaf.reader()
                        .getFloatVectorValues(LuceneFields.VECTOR);
                if (values == null || values.size() == 0) {
                    continue;
                }
                vectorLeaves[vectorLeavesCount] = values;
                liveDocsByLeaf[vectorLeavesCount] = leaf.reader().getLiveDocs();
                leafDocBase[vectorLeavesCount] = leaf.docBase;
                leafOrdinalBase[vectorLeavesCount] = total;
                total += values.size();
                vectorLeavesCount++;
            }
            if (total == 0) {
                return AnnRecall.UNAVAILABLE;
            }

            // A rescan deletes and re-inserts chunks, so the vector values still
            // contain deleted documents until a merge. Sampling those would count
            // a guaranteed miss: KNN filters deleted docs, so a deleted chunk can
            // never find itself. Build the live ordinals first.
            int[] liveOrdinals = new int[total];
            int liveCount = 0;
            for (int leaf = 0; leaf < vectorLeavesCount; leaf++) {
                FloatVectorValues values = vectorLeaves[leaf];
                org.apache.lucene.util.Bits liveDocs = liveDocsByLeaf[leaf];
                for (int local = 0; local < values.size(); local++) {
                    int docId = values.ordToDoc(local);
                    if (liveDocs == null || liveDocs.get(docId)) {
                        liveOrdinals[liveCount++] = leafOrdinalBase[leaf] + local;
                    }
                }
            }
            if (liveCount == 0) {
                return AnnRecall.UNAVAILABLE;
            }
            int requested = Math.min(samples, liveCount);
            long deadline = started + ANN_RECALL_BUDGET_MS * 1_000_000L;
            int completed = 0;
            int hits = 0;
            for (int sample = 0; sample < requested; sample++) {
                if (completed > 0 && System.nanoTime() >= deadline) {
                    break;
                }
                int ordinal = liveOrdinals[(int) ((long) sample * liveCount / requested)];
                int leaf = leafForOrdinal(leafOrdinalBase, vectorLeavesCount, ordinal);
                FloatVectorValues values = vectorLeaves[leaf];
                int local = ordinal - leafOrdinalBase[leaf];
                float[] vector = values.vectorValue(local);
                int doc = leafDocBase[leaf] + values.ordToDoc(local);
                int k = annRecallK();
                TopDocs top = searcher.search(
                        new KnnFloatVectorQuery(LuceneFields.VECTOR, vector, k), k);
                for (ScoreDoc scoreDoc : top.scoreDocs) {
                    if (scoreDoc.doc == doc) {
                        hits++;
                        break;
                    }
                }
                completed++;
            }
            long durationMs = (System.nanoTime() - started) / 1_000_000L;
            WilsonScore.Interval interval = WilsonScore.of(hits, completed);
            return new AnnRecall(completed, hits,
                    round4((double) hits / completed),
                    round4(interval.low()), round4(interval.high()), durationMs, "measured");
        }
    }

    /** KNN width used by production searches, which is what the probe mirrors. */
    private int annRecallK() {
        return Math.min(1000, Math.max(1, properties.getSearch().getVectorTopK()));
    }

    /** Last leaf whose ordinal base is at or below the sampled ordinal. */
    private static int leafForOrdinal(int[] ordinalBases, int count, int ordinal) {
        for (int index = count - 1; index >= 0; index--) {
            if (ordinal >= ordinalBases[index]) {
                return index;
            }
        }
        return 0;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }

    /**
     * Candidate terms from the indexed title and heading vocabulary. The scan
     * starts at the folded token's first two characters, so a query-time typo
     * in a later character still matches without walking the whole field.
     * Terms whose length differs by more than the two allowed edits are skipped.
     */
    @Override
    public List<String> suggest(List<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                return List.of();
            }
            IndexSearcher searcher;
            try {
                searcher = manager.acquire();
            } catch (IOException e) {
                log.debug("Vocabulary lookup unavailable: {}", e.getMessage());
                return List.of();
            }
            try {
                Map<String, Integer> frequencies = new LinkedHashMap<>();
                for (String token : tokens) {
                    if (token == null || token.isBlank()) {
                        continue;
                    }
                    String folded = bodyTerm(token);
                    if (folded.length() < 2) {
                        continue;
                    }
                    String prefix = folded.substring(0, 2);
                    collectVocabulary(searcher.getIndexReader(), LuceneFields.TITLE, prefix,
                            folded.length(), frequencies);
                    collectVocabulary(searcher.getIndexReader(), LuceneFields.HEADING_PATH, prefix,
                            folded.length(), frequencies);
                }
                return List.copyOf(frequencies.keySet());
            } catch (IOException e) {
                log.debug("Vocabulary lookup unavailable: {}", e.getMessage());
                return List.of();
            } finally {
                releaseQuietly(manager, searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    private static void collectVocabulary(IndexReader reader, String field, String prefix,
            int tokenLength, Map<String, Integer> frequencies) throws IOException {
        Terms terms = MultiTerms.getTerms(reader, field);
        if (terms == null) {
            return;
        }
        TermsEnum iterator = terms.iterator();
        if (iterator.seekCeil(new BytesRef(prefix)) == TermsEnum.SeekStatus.END) {
            return;
        }
        for (BytesRef term = iterator.term(); term != null; term = iterator.next()) {
            String value = term.utf8ToString();
            if (!value.startsWith(prefix)) {
                break;
            }
            if (Math.abs(value.length() - tokenLength) > 2) {
                continue;
            }
            frequencies.merge(value, iterator.docFreq(), Integer::sum);
        }
    }

    @Override
    public int docFreq(String term) {
        if (term == null || term.isBlank()) {
            return 0;
        }
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                return 0;
            }
            IndexSearcher searcher;
            try {
                searcher = manager.acquire();
            } catch (IOException e) {
                log.debug("Vocabulary frequency unavailable: {}", e.getMessage());
                return 0;
            }
            try {
                IndexReader reader = searcher.getIndexReader();
                String folded = bodyTerm(term);
                return reader.docFreq(new Term(LuceneFields.TITLE, folded))
                        + reader.docFreq(new Term(LuceneFields.HEADING_PATH, folded));
            } catch (IOException e) {
                log.debug("Vocabulary frequency unavailable: {}", e.getMessage());
                return 0;
            } finally {
                releaseQuietly(manager, searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    /**
     * True when title, heading or body already contains the exact term. A
     * failed lookup answers {@code true}: never correct on missing evidence.
     */
    @Override
    public boolean knows(String term) {
        if (term == null || term.isBlank()) {
            return true;
        }
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                return true;
            }
            IndexSearcher searcher;
            try {
                searcher = manager.acquire();
            } catch (IOException e) {
                log.debug("Vocabulary lookup unavailable: {}", e.getMessage());
                return true;
            }
            try {
                String folded = bodyTerm(term);
                IndexReader reader = searcher.getIndexReader();
                return reader.docFreq(new Term(LuceneFields.TITLE, folded)) > 0
                        || reader.docFreq(new Term(LuceneFields.HEADING_PATH, folded)) > 0
                        || reader.docFreq(new Term(LuceneFields.BODY, folded)) > 0;
            } catch (IOException e) {
                log.debug("Vocabulary lookup unavailable: {}", e.getMessage());
                return true;
            } finally {
                releaseQuietly(manager, searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    private void releaseQuietly(SearcherManager manager, IndexSearcher searcher) {
        try {
            manager.release(searcher);
        } catch (IOException e) {
            log.debug("Could not release vocabulary searcher: {}", e.getMessage());
        }
    }

    /**
     * Document frequency per token in the stored body field. The body analyzer
     * lowercases and ASCII-folds, so the term is folded the same way before the
     * lookup; a token that analyzer never produces has frequency 0.
     */
    @Override
    public TermStats termStats(java.util.Collection<String> tokens) throws IOException {
        if (tokens == null || tokens.isEmpty()) {
            return TermStats.UNAVAILABLE;
        }
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                throw new IOException("Lucene index is closed");
            }
            IndexSearcher searcher = manager.acquire();
            try {
                int docCount = searcher.getIndexReader().numDocs();
                Map<String, Integer> frequencies = new LinkedHashMap<>();
                for (String token : tokens) {
                    if (token == null || token.isBlank()) {
                        continue;
                    }
                    String term = bodyTerm(token);
                    if (term.isEmpty()
                            || term.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 255) {
                        frequencies.put(token, 0);
                        continue;
                    }
                    frequencies.put(token,
                            searcher.getIndexReader().docFreq(new Term(LuceneFields.BODY, term)));
                }
                return new TermStats(docCount, frequencies);
            } finally {
                manager.release(searcher);
            }
        } finally {
            readLock.unlock();
        }
    }

    /**
     * Per-product document frequency of the requested tokens. The counts are
     * exact posting-list intersections against the single-valued product
     * field, cached per index generation so a repeated token costs one map
     * lookup. The cache never holds more than
     * {@link #PRODUCT_STATS_CACHE_MAX_TERMS} tokens and is discarded when a
     * new searcher publishes a new generation, which keeps the statistics
     * consistent with the visible index (including after ingest/rebuild).
     */
    @Override
    public ProductTermStats productTermStats(java.util.Collection<String> tokens)
            throws IOException {
        return productTermStats(tokens, false);
    }

    @Override
    public ProductTermStats productTermStats(java.util.Collection<String> tokens,
            boolean includeHeading) throws IOException {
        if (tokens == null || tokens.isEmpty()) {
            return ProductTermStats.UNAVAILABLE;
        }
        // Capture the generation before acquiring the searcher and re-check it
        // while the searcher is held. A refresh that publishes a new searcher
        // between the two reads is retried, so stale statistics can never be
        // cached under a newer generation (or returned for a newer snapshot).
        Lock readLock = lifecycleLock.readLock();
        readLock.lock();
        try {
            SearcherManager manager = searcherManager;
            if (manager == null) {
                throw new IOException("Lucene index is closed");
            }
            return productTermStats(manager, tokens, includeHeading);
        } finally {
            readLock.unlock();
        }
    }

    private ProductTermStats productTermStats(SearcherManager manager,
            java.util.Collection<String> tokens, boolean includeHeading) throws IOException {
        for (int attempt = 0; attempt < 3; attempt++) {
            long current = generation.get();
            IndexSearcher searcher = manager.acquire();
            try {
                if (generation.get() != current) {
                    continue;
                }
                IndexReader reader = searcher.getIndexReader();
                Map<String, Integer> productDocs;
                synchronized (productStatsLock) {
                    if (productStatsGeneration != current) {
                        productStatsGeneration = current;
                        productDocCountCache = Map.of();
                        productDocFreqCache.clear();
                        productHeadingDfCache.clear();
                    }
                    productDocs = productDocCountCache;
                }
                if (productDocs.isEmpty()) {
                    productDocs = readProductDocCounts(reader);
                    synchronized (productStatsLock) {
                        if (productStatsGeneration == current) {
                            productDocCountCache = productDocs;
                        }
                    }
                }
                if (productDocs.isEmpty()) {
                    return ProductTermStats.UNAVAILABLE;
                }
                Map<String, Map<String, Integer>> frequencies = new LinkedHashMap<>();
                Map<String, Map<String, Integer>> headingFrequencies = new LinkedHashMap<>();
                int counted = 0;
                for (String token : tokens) {
                    if (token == null || token.isBlank() || counted >= PRODUCT_STATS_MAX_TOKENS) {
                        continue;
                    }
                    String term = bodyTerm(token);
                    if (term.isEmpty()
                            || term.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                                    > 255) {
                        continue;
                    }
                    Map<String, Integer> perProduct;
                    synchronized (productStatsLock) {
                        perProduct = productDocFreqCache.get(term);
                    }
                    if (perProduct == null) {
                        perProduct = countPerProduct(searcher, term, productDocs.keySet());
                        synchronized (productStatsLock) {
                            if (productStatsGeneration == current) {
                                if (productDocFreqCache.size()
                                        >= PRODUCT_STATS_CACHE_MAX_TERMS) {
                                    productDocFreqCache.clear();
                                }
                                productDocFreqCache.put(term, perProduct);
                            }
                        }
                    }
                    frequencies.put(term, perProduct);
                    if (includeHeading) {
                        Map<String, Integer> perProductHeading;
                        synchronized (productStatsLock) {
                            perProductHeading = productHeadingDfCache.get(term);
                        }
                        if (perProductHeading == null) {
                            perProductHeading = countPerProductHeading(searcher, term,
                                    productDocs.keySet());
                            synchronized (productStatsLock) {
                                if (productStatsGeneration == current) {
                                    if (productHeadingDfCache.size()
                                            >= PRODUCT_STATS_CACHE_MAX_TERMS) {
                                        productHeadingDfCache.clear();
                                    }
                                    productHeadingDfCache.put(term, perProductHeading);
                                }
                            }
                        }
                        headingFrequencies.put(term, perProductHeading);
                    }
                    counted++;
                }
                if (frequencies.isEmpty()) {
                    return ProductTermStats.UNAVAILABLE;
                }
                if (generation.get() != current) {
                    continue;
                }
                return new ProductTermStats(reader.numDocs(), productDocs, frequencies,
                        headingFrequencies);
            } finally {
                manager.release(searcher);
            }
        }
        return ProductTermStats.UNAVAILABLE;
    }

    /** Document count per product value, read from the single-valued field. */
    private static Map<String, Integer> readProductDocCounts(IndexReader reader)
            throws IOException {
        Terms terms = MultiTerms.getTerms(reader, LuceneFields.PRODUCT);
        if (terms == null) {
            return Map.of();
        }
        TermsEnum iterator = terms.iterator();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (BytesRef term = iterator.next(); term != null; term = iterator.next()) {
            if (term.length > 0) {
                counts.put(term.utf8ToString(), iterator.docFreq());
            }
        }
        return Map.copyOf(counts);
    }

    /**
     * One filter-only posting-list intersection per product. The product field
     * is single-valued, so these counts partition the token's global document
     * frequency for a plain analyzed term.
     *
     * <p>Query tokens can be identifiers the index analyzer splits (for example
     * {@code -803} becomes {@code 803} and {@code spring.config.import} becomes
     * three terms). Looking up the raw token as a Lucene term would return zero
     * for every product; the token is therefore analyzed first and all produced
     * terms are intersected as filters.</p>
     */
    private Map<String, Integer> countPerProduct(IndexSearcher searcher, String token,
            Set<String> products) throws IOException {
        Set<String> terms = analyzeBodyTerms(token);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String product : products) {
            if (terms.isEmpty()) {
                counts.put(product, 0);
                continue;
            }
            BooleanQuery.Builder builder = new BooleanQuery.Builder();
            for (String term : terms) {
                builder.add(new TermQuery(new Term(LuceneFields.BODY, term)), Occur.FILTER);
            }
            builder.add(new TermQuery(new Term(LuceneFields.PRODUCT, product)), Occur.FILTER);
            counts.put(product, searcher.count(builder.build()));
        }
        return Map.copyOf(counts);
    }

    /**
     * Title + heading-path variant of {@link #countPerProduct}: one filter-only
     * intersection per product where each analyzed term must occur in the
     * title or the heading path.
     */
    private Map<String, Integer> countPerProductHeading(IndexSearcher searcher, String token,
            Set<String> products) throws IOException {
        Set<String> terms = analyzeBodyTerms(token);
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (terms.isEmpty()) {
            for (String product : products) {
                counts.put(product, 0);
            }
            return Map.copyOf(counts);
        }
        for (String product : products) {
            BooleanQuery.Builder tokenQuery = new BooleanQuery.Builder();
            for (String term : terms) {
                BooleanQuery.Builder fields = new BooleanQuery.Builder();
                fields.add(new TermQuery(new Term(LuceneFields.TITLE, term)), Occur.SHOULD);
                fields.add(new TermQuery(new Term(LuceneFields.HEADING_PATH, term)), Occur.SHOULD);
                tokenQuery.add(fields.build(), Occur.MUST);
            }
            tokenQuery.add(new TermQuery(new Term(LuceneFields.PRODUCT, product)), Occur.FILTER);
            counts.put(product, searcher.count(tokenQuery.build()));
        }
        return Map.copyOf(counts);
    }

    /** Body-analyzer terms for one query token; empty for punctuation-only input. */
    private Set<String> analyzeBodyTerms(String token) throws IOException {
        Set<String> terms = new java.util.LinkedHashSet<>();
        try (TokenStream stream = analyzer.tokenStream(LuceneFields.BODY, token)) {
            CharTermAttribute attribute = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                String term = attribute.toString();
                if (!term.isEmpty()) {
                    terms.add(term);
                }
            }
            stream.end();
        }
        return terms;
    }

    /** Matches the body analyzer: ASCII folding, then lower case. */
    private static String bodyTerm(String token) {
        String folded = java.text.Normalizer.normalize(token, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return folded.toLowerCase(Locale.ROOT);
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
                    validateVectors(chunk);
                    tempWriter.updateDocument(new Term(LuceneFields.ID, Long.toString(chunk.chunkId())),
                            LuceneDocumentFactory.toDocument(chunk, halfPrecisionHeadingVector()));
                }
            });
            tempWriter.commit();
        }

        Lock writeLock = lifecycleLock.writeLock();
        writeLock.lock();
        try {
            closeInternal();
            boolean oldMoved = false;
            boolean newMoved = false;
            try {
                move(path, oldPath);
                oldMoved = true;
                move(newPath, path);
                newMoved = true;
                open();
            } catch (IOException | RuntimeException e) {
                restoreAfterFailedSwap(oldPath, oldMoved, newMoved, e);
                throw e;
            }
            try {
                deleteRecursively(oldPath);
            } catch (IOException e) {
                log.warn("Could not remove previous Lucene index at {}: {}", oldPath,
                        e.getMessage());
            }
            log.info("Lucene index rebuild complete ({} chunks)", stats().chunkCount());
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * Best-effort rollback when swapping in a freshly built index fails. The
     * previous directory is moved back and reopened, so a failed rebuild leaves
     * the old index searchable instead of leaving the reader without an index.
     */
    private void restoreAfterFailedSwap(Path oldPath, boolean oldMoved, boolean newMoved,
            Exception failure) {
        try {
            closeInternal();
            if (newMoved || (oldMoved && Files.exists(path))) {
                deleteRecursively(path);
            }
            if (oldMoved && Files.exists(oldPath)) {
                move(oldPath, path);
            }
            open();
            log.warn("Lucene rebuild failed; restored the previous index: {}",
                    failure.getMessage());
        } catch (IOException | RuntimeException restoreError) {
            log.error("Lucene rebuild failed and the previous index could not be restored",
                    restoreError);
            failure.addSuppressed(restoreError);
        }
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
        openCheck.beforeOpen(path);
        Directory openedDirectory = null;
        IndexWriter openedWriter = null;
        SearcherManager openedManager = null;
        try {
            openedDirectory = FSDirectory.open(path);
            openedWriter = new IndexWriter(openedDirectory, writerConfig());
            openedManager = new SearcherManager(openedWriter, null);
            openedManager.maybeRefreshBlocking();
        } catch (IOException | RuntimeException e) {
            closeQuietly(openedManager, openedWriter, openedDirectory, e);
            throw e;
        }
        directory = openedDirectory;
        writer = openedWriter;
        searcherManager = openedManager;
        // The initial open publishes generation 1; every later refresh advances it.
        generation.incrementAndGet();
        uncommittedWrites = 0;
    }

    private static void closeQuietly(SearcherManager manager, IndexWriter indexWriter,
            Directory indexDirectory, Exception failure) {
        if (manager != null) {
            try {
                manager.close();
            } catch (IOException e) {
                failure.addSuppressed(e);
            }
        }
        if (indexWriter != null) {
            try {
                indexWriter.close();
            } catch (IOException e) {
                failure.addSuppressed(e);
            }
        }
        if (indexDirectory != null) {
            try {
                indexDirectory.close();
            } catch (IOException e) {
                failure.addSuppressed(e);
            }
        }
    }

    private void closeInternal() throws IOException {
        SearcherManager manager = searcherManager;
        IndexWriter indexWriter = writer;
        Directory indexDirectory = directory;
        searcherManager = null;
        writer = null;
        directory = null;
        IOException failure = null;
        if (manager != null) {
            try {
                manager.close();
            } catch (IOException e) {
                failure = e;
            }
        }
        if (indexWriter != null) {
            try {
                indexWriter.close();
            } catch (IOException e) {
                failure = addCloseFailure(failure, e);
            }
        }
        if (indexDirectory != null) {
            try {
                indexDirectory.close();
            } catch (IOException e) {
                failure = addCloseFailure(failure, e);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static IOException addCloseFailure(IOException current, IOException next) {
        if (current == null) {
            return next;
        }
        current.addSuppressed(next);
        return current;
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
        Lock writeLock = lifecycleLock.writeLock();
        writeLock.lock();
        try {
            closeInternal();
        } finally {
            writeLock.unlock();
        }
    }

    private record Candidate(long chunkId, long docId, Document document, ScoreDoc scoreDoc,
            Query snippetQuery) {
    }

    /** A cap-passing candidate in final rank order, before the page is cut. */
    private record RankedDoc(Document document, ScoreDoc scoreDoc, int rank) {
    }

    /**
     * Evidence text for the first {@link #EVIDENCE_WINDOW} ranked entries:
     * title, heading path and chunk body, separated by newlines. The gate
     * documents this basis as {@code title + heading_path + body}; body-only
     * evidence lost real questions whose wording lives in the title or heading.
     */
    private static List<String> headBodies(List<RankedDoc> ranked) {
        int window = Math.min(EVIDENCE_WINDOW, ranked.size());
        List<String> bodies = new ArrayList<>(window);
        for (int index = 0; index < window; index++) {
            bodies.add(evidenceText(ranked.get(index).document()));
        }
        return bodies;
    }

    /** Same head-of-rank evidence over the fused, cap-filtered chunk order. */
    private static List<String> headBodies(Map<Long, Candidate> byChunkId, List<Long> chunkOrder) {
        int window = Math.min(EVIDENCE_WINDOW, chunkOrder.size());
        List<String> bodies = new ArrayList<>(window);
        for (int index = 0; index < window; index++) {
            bodies.add(evidenceText(byChunkId.get(chunkOrder.get(index)).document()));
        }
        return bodies;
    }

    /** Title, heading path and body, separated by newlines; blank parts are skipped. */
    private static String evidenceText(Document document) {
        StringBuilder text = new StringBuilder();
        appendEvidence(text, document.get(LuceneFields.TITLE));
        appendEvidence(text, document.get(LuceneFields.HEADING_PATH));
        appendEvidence(text, document.get(LuceneFields.BODY));
        return text.toString();
    }

    private static void appendEvidence(StringBuilder text, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!text.isEmpty()) {
            text.append('\n');
        }
        text.append(value);
    }

    /**
     * Joins the ranks 1..5 full texts for the answerability gate. Callers pass
     * at most {@link #EVIDENCE_WINDOW} bodies taken from the head of the final
     * ranked order, so the gate never sees the request window.
     */
    private static SearchOutcome.Evidence evidence(List<String> bodies) {
        if (bodies.isEmpty()) {
            return null;
        }
        return new SearchOutcome.Evidence(bodies.get(0),
                bodies.stream().filter(java.util.Objects::nonNull)
                        .collect(java.util.stream.Collectors.joining("\n")));
    }

    /** The query actually executed (relevant for highlighting) and its hits. */
    private record Bm25Hits(Query query, TopDocs topDocs) {
    }

    /**
     * The requested window of hits plus the window-independent number of
     * candidates that passed the per-document cap.
     */
    private record ReachableHits(List<SearchHit> hits, long totalMatches,
            SearchOutcome.Evidence evidence) {
    }
}
