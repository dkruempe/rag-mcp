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
import java.util.stream.Stream;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.core.LowerCaseFilterFactory;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilterFactory;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.analysis.standard.StandardTokenizerFactory;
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
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.SearcherManager;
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

    public LuceneSearchIndex(KbProperties properties) {
        this.properties = properties;
        this.path = Path.of(properties.getIndex().getPath()).toAbsolutePath().normalize();
        this.analyzer = createAnalyzer();
        this.commitIntervalDocs = Math.max(100, properties.getIndex().getCommitIntervalDocs());
        this.vectorDim = Math.max(1, properties.getEmbedding().getDim());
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
        searcherManager.maybeRefreshBlocking();
        generation.incrementAndGet();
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
        IndexSearcher searcher = searcherManager.acquire();
        try {
            LuceneQueryFactory queries = new LuceneQueryFactory(analyzer, properties);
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
            searcherManager.release(searcher);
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
        return ProductProfiles.operator(properties, request.product())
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
        QueryParser.Operator primary = operatorFor(request);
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
        ReachableHits reachable = bm25Reachable(searcher, request, bm25.query(), bm25.topDocs());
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
            if (capReached(perDocument, docId, request)) {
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
            ReachableHits reachable = bm25Reachable(searcher, request, bm25Query, bm25);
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
            ReachableHits reachable = bm25Reachable(searcher, request, bm25Query, bm25);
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
                request, tableIntent, queryVector != null, properties);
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
        boolean ibmScope = LuceneQueryFactory.isIbmProduct(request.product());
        // Query tokenisation, stemming and identifier detection are the same for
        // every candidate; do them once, not ~93 times.
        HeadingTokenRerank.QueryContext headingQuery = ibmScope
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
        if (ibmScope && headingBranchEnabled() && identifiers.isEmpty() && !tableHeadingOff) {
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
                        bm25Weight(request), vectorWeight(request), tablePolicy.weight())
                : RrfFusion.fuse(bm25Order, vectorOrder, rrfK,
                        bm25Weight(request), vectorWeight(request));
        // RRF only sees ranks, so an IBM section whose heading repeats the
        // question can lose to prose. Lift by heading token overlap before MMR;
        // scores only grow, so the candidate set and the per-doc cap are intact.
        Map<Long, Double> reranked = new LinkedHashMap<>(fused.size());
        Map<Long, Double> headingScores = headingSimilarity;
        boolean applyHeadingBoost = ibmScope && !headingScores.isEmpty() && headingWeight() > 0.0;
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
                score = HeadingTokenRerank.adjust(score,
                        candidate.document().get(LuceneFields.PRODUCT),
                        headingQuery,
                        candidate.document().get(LuceneFields.HEADING_PATH),
                        properties.getSearch().isIdentifierBoost());
            }
            if (applyHeadingBoost && candidate != null
                    && isIbmProduct(candidate.document().get(LuceneFields.PRODUCT))) {
                double similarity = headingScores.getOrDefault(entry.getKey(), 0.0);
                double[] range = headingRangeByDoc.get(candidate.docId());
                double normalized = 0.0;
                if (range != null && range[1] > range[0] && similarity > 0.0) {
                    normalized = (similarity - range[0]) / (range[1] - range[0]);
                }
                score *= 1.0 + headingWeight() * normalized;
            }
            reranked.put(entry.getKey(), score);
        }
        applyDocumentAuthority(reranked, byChunkId);
        applySourcePenalties(reranked, byChunkId);
        applyChunkKindBoost(reranked, byChunkId, request.query());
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
        // The page only needs max(retrievalSize, evidence window) selections:
        // greedy MMR is prefix-stable, so the first N selections equal the first
        // N of the full run. total_matches still reports the full reachable
        // order, counted exactly (bounded by MAX_RESULTS) instead of selecting
        // up to 200 chunks. Only the requested window gets snippets.
        double mmrLambda = properties.getSearch().getMmrLambda();
        int maxChunksPerDoc = maxChunksPerDoc(request);
        int selectionLimit = Math.max(request.retrievalSize(), EVIDENCE_WINDOW);
        MmrDiversifier.Selection selection = MmrDiversifier.selectWithReachable(
                mmrCandidates, mmrLambda, maxChunksPerDoc, selectionLimit);
        long totalMatches = selection.reachableCount();
        List<Long> diversified = selection.chunkIds();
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
     * Counts cap-passing candidates to produce a window-independent total, but
     * only extracts snippets for the requested window.
     */
    private ReachableHits bm25Reachable(IndexSearcher searcher, SearchRequest request, Query query,
            TopDocs topDocs) throws IOException {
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
            if (capReached(perDocument, docId, request)) {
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

    private boolean capReached(Map<Long, Integer> perDocument, long docId, SearchRequest request) {
        int seen = perDocument.getOrDefault(docId, 0);
        if (seen >= Math.max(1, maxChunksPerDoc(request))) {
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
    private int maxChunksPerDoc(SearchRequest request) {
        Integer profileValue = ProductProfiles.maxChunksPerDoc(properties, request.product());
        return profileValue != null
                ? profileValue
                : properties.getSearch().maxChunksPerDoc(request.product());
    }

    private double bm25Weight(SearchRequest request) {
        return SearchWeights.bm25Weight(request, properties);
    }

    /**
     * Unscoped KNN is dominated by long, generic manual chunks whose
     * mean-pooled embeddings sit close to the corpus centroid. With a product
     * filter that neighbourhood disappears, so the vector branch keeps its full
     * weight there and is damped only when no product constrains the query.
     */
    private double vectorWeight(SearchRequest request) {
        if (request.product() == null || request.product().isBlank()) {
            return properties.getSearch().getRrfVectorWeightUnscoped();
        }
        return properties.getSearch().getRrfVectorWeight();
    }

    private boolean headingBranchEnabled() {
        return headingWeight() > 0.0;
    }

    /**
     * The heading vector is tuned for the long, flat IBM PDFs; short Spring
     * pages already rank well and must not be perturbed by a noisy signal.
     */
    private static boolean isIbmProduct(String product) {
        return product != null && IBM_PRODUCTS.contains(product.toLowerCase(Locale.ROOT));
    }

    private double headingWeight() {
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
    private void applyDocumentAuthority(Map<Long, Double> scores,
            Map<Long, Candidate> byChunkId) {
        double boost = properties.getSearch().getDocAuthorityBoost();
        // Written as !(> 0) so NaN is treated like the disabled default.
        if (!(boost > 0.0)) {
            return;
        }
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate == null) {
                continue;
            }
            double level = DocumentAuthority.level(
                    candidate.document().get(LuceneFields.TITLE));
            entry.setValue(entry.getValue()
                    * DocumentAuthority.multiplier(level, boost));
        }
    }

    /**
     * Opt-in multiplier for table chunks after fusion, heading rerank and the
     * source penalties, before MMR picks the final order. The table signal is
     * a multiplier like the other reranks, so {@code rawScore}/{@code
     * scoreBoost} stay meaningful and the candidate set is unchanged. Default
     * 0.0 is a no-op; keyword and vector modes keep their branch order.
     */
    private void applyChunkKindBoost(Map<Long, Double> scores,
            Map<Long, Candidate> byChunkId, String query) {
        double boost = properties.getSearch().getTableBoost();
        // Written as !(> 0) so NaN is treated like the disabled default.
        if (!(boost > 0.0)) {
            return;
        }
        List<String> queryTerms = properties.getSearch().getTableBoostQueryTerms();
        if (!queryTerms.isEmpty()) {
            String lowered = query == null ? "" : query.toLowerCase(Locale.ROOT);
            boolean matches = queryTerms.stream()
                    .filter(term -> term != null && !term.isBlank())
                    .anyMatch(term -> lowered.contains(term.toLowerCase(Locale.ROOT)));
            if (!matches) {
                return;
            }
        }
        List<String> products = properties.getSearch().getTableBoostProducts();
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate == null
                    || !"table".equals(candidate.document().get(LuceneFields.CHUNK_KIND))) {
                continue;
            }
            if (!products.isEmpty()) {
                String product = candidate.document().get(LuceneFields.PRODUCT);
                if (product == null || products.stream().noneMatch(p -> p.equalsIgnoreCase(product))) {
                    continue;
                }
            }
            entry.setValue(entry.getValue() * (1.0 + boost));
        }
    }

    /**
     * Downranks structural pages after fusion and the heading/authority
     * reranks. Both penalties default to 0, so the fused order and every score
     * stay byte-identical unless a deployment opts in.
     */
    private void applySourcePenalties(Map<Long, Double> scores,
            Map<Long, Candidate> byChunkId) {
        double navigation = properties.getSearch().getNavigationPenalty();
        double appendix = properties.getSearch().getAppendixPenalty();
        if (!(navigation > 0.0) && !(appendix > 0.0)) {
            return;
        }
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Candidate candidate = byChunkId.get(entry.getKey());
            if (candidate == null) {
                continue;
            }
            double factor = SourcePenalty.factor(
                    candidate.document().get(LuceneFields.URI),
                    candidate.document().get(LuceneFields.TITLE),
                    navigation, appendix);
            if (factor != 1.0) {
                entry.setValue(entry.getValue() * factor);
            }
        }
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
        IndexSearcher searcher = searcherManager.acquire();
        try {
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
        } finally {
            searcherManager.release(searcher);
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
        IndexSearcher searcher;
        try {
            searcher = searcherManager.acquire();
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
            releaseQuietly(searcher);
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
        IndexSearcher searcher;
        try {
            searcher = searcherManager.acquire();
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
            releaseQuietly(searcher);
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
        IndexSearcher searcher;
        try {
            searcher = searcherManager.acquire();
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
            releaseQuietly(searcher);
        }
    }

    private void releaseQuietly(IndexSearcher searcher) {
        try {
            searcherManager.release(searcher);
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
        IndexSearcher searcher = searcherManager.acquire();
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
            searcherManager.release(searcher);
        }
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
        // The initial open publishes generation 1; every later refresh advances it.
        generation.incrementAndGet();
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
