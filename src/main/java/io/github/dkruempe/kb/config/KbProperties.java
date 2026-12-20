package io.github.dkruempe.kb.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.search.ProductScope;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kb")
public class KbProperties {

    private String home = "./data";
    private String mode = "serve";
    private Cache cache = new Cache();
    private String job = "ingestJob";
    private String source;
    private boolean fullRescan;
    private String backupDir;
    private String backupRoot;
    private String exportFile;
    private Db db = new Db();
    private Retention retention = new Retention();
    private Index index = new Index();
    private Search search = new Search();
    private Ingest ingest = new Ingest();
    private Embedding embedding = new Embedding();
    private Rerank rerank = new Rerank();
    private Passage passage = new Passage();
    private Mcp mcp = new Mcp();
    private Admin admin = new Admin();
    private Eval eval = new Eval();
    private Load load = new Load();
    private Preflight preflight = new Preflight();
    private Progress progress = new Progress();
    private Doctor doctor = new Doctor();
    private Health health = new Health();
    private Answer answer = new Answer();
    private Concurrency concurrency = new Concurrency();
    private List<SourceDefinition> sources = new ArrayList<>();
    /**
     * Optional per-product search profile. Built-in products work without an
     * entry; an entry only overrides the defaults or adds anchors/rules for a
     * custom product.
     */
    private Map<String, ProductProfile> products = new LinkedHashMap<>();

    public String getHome() {
        return home;
    }

    public void setHome(String home) {
        this.home = home;
    }

    public Cache getCache() {
        return cache;
    }

    public void setCache(Cache cache) {
        this.cache = cache == null ? new Cache() : cache;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getJob() {
        return job;
    }

    public void setJob(String job) {
        this.job = job;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public boolean isFullRescan() {
        return fullRescan;
    }

    public void setFullRescan(boolean fullRescan) {
        this.fullRescan = fullRescan;
    }

    public String getBackupDir() {
        return backupDir;
    }

    public void setBackupDir(String backupDir) {
        this.backupDir = backupDir;
    }

    public String getBackupRoot() {
        return backupRoot;
    }

    public void setBackupRoot(String backupRoot) {
        this.backupRoot = backupRoot;
    }

    public String getExportFile() {
        return exportFile;
    }

    public void setExportFile(String exportFile) {
        this.exportFile = exportFile;
    }

    public Db getDb() {
        return db;
    }

    public void setDb(Db db) {
        this.db = db;
    }

    public Retention getRetention() {
        return retention;
    }

    public void setRetention(Retention retention) {
        this.retention = retention == null ? new Retention() : retention;
    }

    /**
     * Safe retention policy for query log rows and unreferenced raw blobs.
     * {@code apply=false} is the default: every run is a dry run unless an
     * operator explicitly opts in. The grace period is added to both ages, and
     * the fraction guard blocks a run that would delete more than
     * {@code max-delete-fraction} of a table/file set.
     */
    public static class Retention {
        private boolean apply;
        private int queryLogDays = 90;
        private int rawDays = 180;
        private int graceDays = 7;
        private double maxDeleteFraction = 0.5;
        private boolean requireBackup = true;

        public boolean isApply() {
            return apply;
        }

        public void setApply(boolean apply) {
            this.apply = apply;
        }

        public int getQueryLogDays() {
            return queryLogDays;
        }

        public void setQueryLogDays(int queryLogDays) {
            this.queryLogDays = Math.max(0, queryLogDays);
        }

        public int getRawDays() {
            return rawDays;
        }

        public void setRawDays(int rawDays) {
            this.rawDays = Math.max(0, rawDays);
        }

        public int getGraceDays() {
            return graceDays;
        }

        public void setGraceDays(int graceDays) {
            this.graceDays = Math.max(0, graceDays);
        }

        public double getMaxDeleteFraction() {
            return maxDeleteFraction;
        }

        public void setMaxDeleteFraction(double maxDeleteFraction) {
            this.maxDeleteFraction = Math.min(1.0, Math.max(0.0, maxDeleteFraction));
        }

        public boolean isRequireBackup() {
            return requireBackup;
        }

        public void setRequireBackup(boolean requireBackup) {
            this.requireBackup = requireBackup;
        }
    }

    public Index getIndex() {
        return index;
    }

    public void setIndex(Index index) {
        this.index = index;
    }

    public Search getSearch() {
        return search;
    }

    public void setSearch(Search search) {
        this.search = search;
    }

    public Ingest getIngest() {
        return ingest;
    }

    public void setIngest(Ingest ingest) {
        this.ingest = ingest;
    }

    public Embedding getEmbedding() {
        return embedding;
    }

    public void setEmbedding(Embedding embedding) {
        this.embedding = embedding;
    }

    public Rerank getRerank() {
        return rerank;
    }

    public void setRerank(Rerank rerank) {
        this.rerank = rerank;
    }

    public Passage getPassage() {
        return passage;
    }

    public void setPassage(Passage passage) {
        this.passage = passage;
    }

    public Mcp getMcp() {
        return mcp;
    }

    public void setMcp(Mcp mcp) {
        this.mcp = mcp;
    }

    public Admin getAdmin() {
        return admin;
    }

    public void setAdmin(Admin admin) {
        this.admin = admin;
    }

    public Eval getEval() {
        return eval;
    }

    public void setEval(Eval eval) {
        this.eval = eval;
    }

    public Load getLoad() {
        return load;
    }

    public void setLoad(Load load) {
        this.load = load;
    }

    public Preflight getPreflight() {
        return preflight;
    }

    public void setPreflight(Preflight preflight) {
        this.preflight = preflight;
    }

    public Progress getProgress() {
        return progress;
    }

    public void setProgress(Progress progress) {
        this.progress = progress;
    }

    public Doctor getDoctor() {
        return doctor;
    }

    public void setDoctor(Doctor doctor) {
        this.doctor = doctor;
    }

    public Health getHealth() {
        return health;
    }

    public Answer getAnswer() {
        return answer;
    }

    public Concurrency getConcurrency() {
        return concurrency;
    }

    public void setHealth(Health health) {
        this.health = health;
    }

    /**
     * Alias for {@code kb.preflight.limit} so the documented short CLI flag
     * {@code --kb.limit} keeps working.
     */
    public int getLimit() {
        return preflight.getLimit();
    }

    public void setLimit(int limit) {
        preflight.setLimit(limit);
    }

    /** Alias for {@code kb.preflight.preview-chunks} / {@code --kb.preview-chunks}. */
    public int getPreviewChunks() {
        return preflight.getPreviewChunks();
    }

    public void setPreviewChunks(int previewChunks) {
        preflight.setPreviewChunks(previewChunks);
    }

    public Map<String, ProductProfile> getProducts() {
        return products;
    }

    public void setProducts(Map<String, ProductProfile> products) {
        this.products = products == null ? new LinkedHashMap<>() : products;
    }

    public List<SourceDefinition> getSources() {
        return sources;
    }

    public void setSources(List<SourceDefinition> sources) {
        this.sources = sources;
    }

    public static class Db {
        private String url = "jdbc:derby:./data/derby/kb;create=true";
        private int pageCachePages = 32768;
        private NetworkServer networkServer = new NetworkServer();

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public int getPageCachePages() {
            return pageCachePages;
        }

        public void setPageCachePages(int pageCachePages) {
            this.pageCachePages = pageCachePages;
        }

        public NetworkServer getNetworkServer() {
            return networkServer;
        }

        public void setNetworkServer(NetworkServer networkServer) {
            this.networkServer = networkServer;
        }
    }

    public static class NetworkServer {
        private boolean enabled;
        private int port = 1527;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }
    }

    public static class Index {
        private String path = "./data/lucene";
        private int commitIntervalDocs = 5000;
        private long refreshIntervalMs = 1000;
        /**
         * Stored encoding of the Lucene heading vector: {@code float32}
         * (default, {@code 768 * 4} bytes) or {@code float16}
         * ({@code 768 * 2} bytes). The default is float16: the five standard
         * eval sets were rank-identical on a rebuilt index, and the compact
         * index dropped from 214 MB to 175 MB. Only the derived Lucene copy is
         * affected; Derby keeps float32. Changing it needs
         * {@code --kb.mode=rebuild-index}, not a full rescan.
         */
        private String headingVectorEncoding = "float16";

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public int getCommitIntervalDocs() {
            return commitIntervalDocs;
        }

        public void setCommitIntervalDocs(int commitIntervalDocs) {
            this.commitIntervalDocs = commitIntervalDocs;
        }

        public long getRefreshIntervalMs() {
            return refreshIntervalMs;
        }

        public void setRefreshIntervalMs(long refreshIntervalMs) {
            this.refreshIntervalMs = refreshIntervalMs;
        }

        public String getHeadingVectorEncoding() {
            return headingVectorEncoding;
        }

        public void setHeadingVectorEncoding(String headingVectorEncoding) {
            String normalized = headingVectorEncoding == null ? "float16"
                    : headingVectorEncoding.trim().toLowerCase(java.util.Locale.ROOT);
            if (!normalized.equals("float32") && !normalized.equals("float16")) {
                throw new IllegalArgumentException(
                        "kb.index.heading-vector-encoding must be float32 or float16, got: "
                                + headingVectorEncoding);
            }
            this.headingVectorEncoding = normalized;
        }

        public boolean isHalfPrecisionHeadingVector() {
            return "float16".equals(headingVectorEncoding);
        }
    }

    /** Read-cache TTLs for the expensive MCP status tools. */
    public static class Cache {
        private int statsTtlSeconds = 30;
        private int healthTtlSeconds = 60;

        public int getStatsTtlSeconds() {
            return statsTtlSeconds;
        }

        public void setStatsTtlSeconds(int statsTtlSeconds) {
            this.statsTtlSeconds = Math.max(0, statsTtlSeconds);
        }

        public int getHealthTtlSeconds() {
            return healthTtlSeconds;
        }

        public void setHealthTtlSeconds(int healthTtlSeconds) {
            this.healthTtlSeconds = Math.max(0, healthTtlSeconds);
        }
    }

    public static class Search {
        private int bm25TopK = 50;
        private int vectorTopK = 50;
        /**
         * Bounded LRU for query embeddings; repeated questions skip ONNX
         * inference. Only query vectors are cached, never passage vectors.
         * 0 disables the cache.
         */
        private int queryCacheSize = 256;
        /**
         * Bounded LRU of complete retrieval outcomes. A repeated identical
         * query skips embedding, BM25/KNN, rerank and snippets. The cache is
         * memory-only and invalidated by the Lucene index generation, not by a
         * timer. 0 disables the cache.
         */
        private int resultCacheSize = 64;
        /**
         * Upper bound for a coalesced waiter. Identical concurrent searches
         * share one computation; a waiter that outlives this bound computes
         * independently instead of hanging on a stalled leader. 0 waits
         * without a bound (the historical behavior).
         */
        private long coalesceTimeoutMillis = 30_000L;
        private int rrfK = 60;
        /**
         * BM25 weight of the reciprocal rank fusion for product-scoped requests.
         * The default 1.0 keeps the tuned IBM/Spring balance; IBM products and
         * spring-batch override it with 5.0.
         */
        private double rrfBm25Weight = 1.0;
        /**
         * BM25 weight of the fusion when the request has no product filter.
         * Unscoped fusion must not let a vector-only hit outrank the lexically
         * strongest chunk, so BM25 is weighted 3.0 there.
         */
        private double rrfBm25WeightUnscoped = 3.0;
        /** Vector weight of the fusion for product-scoped requests. */
        private double rrfVectorWeight = 1.0;
        /**
         * Vector weight of the fusion when the request has no product filter.
         * Unscoped KNN is dominated by long, generic PDF chunks, so the vector
         * branch is damped instead of trusted equally.
         */
        private double rrfVectorWeightUnscoped = 0.4;
        /**
         * Hybrid, unscoped only: when one product clearly dominates the fused
         * candidate head, multiply that product's scores by this weight. The
         * prior never filters; it only reorders the existing candidates. Zero
         * (default) disables it until a corpus measurement justifies it.
         */
        private double unscopedProductPriorWeight = 0.0;
        /** Minimum number of dominant-product candidates in the head. */
        private int unscopedProductPriorMinHits = 5;
        /** Dominant count must be at least this multiple of the runner-up. */
        private double unscopedProductPriorMargin = 2.0;
        private double headingVectorBoost = 14.0;
        /**
         * Hybrid, unscoped only: apply the IBM heading token/vector rerank to
         * IBM candidates in the unscoped path. Off by default until the mixed
         * corpus measurement proves it does not let an IBM batch chapter
         * outrank a Spring page.
         */
        private boolean unscopedHeadingRerank = false;
        /**
         * Hybrid only: multiplies the fused score by a title-derived document
         * authority level ({@code 1 + boost * (level - 0.7)}). Zero (default)
         * disables the prior and keeps the fused order unchanged.
         */
        private double docAuthorityBoost = 0.0;
        /**
         * Hybrid only: multiplier for Antora navigation pages
         * ({@code .../index.adoc}, {@code .../index.html}). 0 disables it;
         * 0.5 halves their fused score so an intro page cannot outrank a
         * section that answers the question.
         */
        private double navigationPenalty = 0.5;
        /**
         * Hybrid only: multiplier for the generated application-properties
         * appendix (a 200-chunk reference list). 0 disables it.
         */
        private double appendixPenalty = 0.5;
        /**
         * Hybrid only: multiplies the fused score of {@code chunk_kind=table}
         * by {@code 1 + boost}. Zero (default) keeps the fused order and every
         * score byte-identical. Opt-in for table-heavy questions.
         */
        private double tableBoost = 0.0;
        /**
         * Optional product allowlist for {@link #tableBoost}; empty means all
         * products. Useful to lift IBM tables without touching the Spring
         * application-properties appendix.
         */
        private List<String> tableBoostProducts = new ArrayList<>();
        /**
         * Optional query-intent gate for {@link #tableBoost}. Empty means the
         * boost applies to every query; otherwise at least one term must occur
         * in the query (case-insensitive), so a general manual question is not
         * reordered by a table prior.
         */
        private List<String> tableBoostQueryTerms = new ArrayList<>();
        /**
         * W2: table-only BM25 branch for lookup queries. Disabled by default
         * until the table-bound metric has been measured.
         */
        private boolean tableBranchEnabled = true;
        private int tableBranchTopK = 10;
        /**
         * -1 derives from the product BM25 weight; 0 disables the table mode.
         */
        private double tableBranchWeight = -1.0;
        private double tableBranchWeightUnscoped = 1.0;
        private double tableIntentMaxDocFreqRatio = 0.002;
        private Map<String, Double> rrfBm25Weights = new LinkedHashMap<>();
        private double mmrLambda = 0.9;
        private int maxChunksPerDoc = 2;
        /**
         * Hybrid only: drop vector-only candidates whose body shares fewer than
         * this many content tokens with the query. 0 (default): a purely
         * semantic query can have zero lexical overlap with every passage, and
         * a non-zero value would then empty the vector branch. The property is
         * available for scoped deployments that want the stricter behaviour.
         */
        private int minLexicalOverlap = 0;
        /**
         * Selects the answerability gate: {@code v1} (hand-set coverage),
         * {@code v2} (IDF-weighted coverage plus hard identifier constraints),
         * {@code mixed} (v1 prose coverage plus v2 identifier rules),
         * {@code strict} (default: mixed plus exact technical entities) or
         * {@code calibrated} (fitted logistic model, see
         * {@code eval/answerability-model.properties}). Strict falls back to
         * mixed behaviour when corpus statistics are unavailable, and
         * calibrated falls back to v1 when its model file is missing.
         */
        private String answerabilityRule = "strict";
        /**
         * Legacy switch for the v2 gate. Kept so existing configuration keeps
         * working; {@code true} selects v2 only when
         * {@link #answerabilityRule} is left at its default.
         */
        private boolean answerabilityV2 = false;
        private Map<String, Integer> maxChunksPerDocByProduct = new LinkedHashMap<>();
        private int snippetTokens = 300;
        private boolean identifierBoost = true;
        private float titleBoost = 3.0f;
        private float headingBoost = 2.0f;
        private float identifierHeadingBoost = 2.0f;
        private float bodyBoost = 1.0f;
        private float bodyStemmedBoost = 1.5f;
        private float phraseHeadingBoost = 8.0f;
        private float phraseTitleBoost = 4.0f;
        private float phraseBodyBoost = 2.0f;
        private boolean glossaryEnabled = true;
        private int glossaryMaxTerms = 12;
        /** Alias-cache TTL in seconds; {@code 0} keeps the cache for the process lifetime. */
        private int glossaryRefreshSeconds = 300;
        /**
         * Opt-in: when a request has no product filter and the query names
         * exactly one product, scope the search to it before glossary
         * expansion. An ambiguous question (several products) or a generic
         * question (none) keeps the unfiltered behaviour. On by default; set
         * {@code false} for the old unfiltered default.
         */
        private boolean autoScope = true;
        /**
         * Infer a product from per-product term document frequency when the
         * query names none. Only a clear statistical majority scopes the
         * search; weak, ambiguous or conflicting evidence stays unscoped.
         * Measured on the 240-question holdout: recall@10 0.700→0.758,
         * MRR@10 0.524→0.603, no product segment lost. Enabled by default.
         */
        private boolean productEvidenceEnabled = true;
        /** Minimum weighted term evidence before a product may be scoped. */
        private double productEvidenceMinScore = 0.20;
        /** Best product must beat the runner-up by this factor to be clear. */
        private double productEvidenceClearMargin = 1.60;
        /** A runner-up within this factor of the best makes the evidence ambiguous. */
        private double productEvidenceAmbiguousMargin = 1.25;
        /** Share of informative query terms the chosen product must contain. */
        private double productEvidenceMinCoverage = 0.45;
        /** Pseudo-document prior that damps tiny product corpora. */
        private double productEvidenceSmoothingDocs = 20.0;
        /** Terms above this corpus share carry no product signal. */
        private double productEvidenceMaxDocFreqRatio = 0.30;
        /**
         * Experimental: blend title/heading term statistics into the product
         * evidence with this weight (0 = body statistics only, the default).
         */
        private double productEvidenceHeadingWeight = 0.0;
        /**
         * Unscoped soft boost for the top evidence products when evidence is
         * WEAK/AMBIGUOUS. Measured 2026-12-14: weight 0.50 with top-2 improves
         * IBM unscoped 0.790/0.632 -> 0.802/0.651 and holdout 0.758/0.603 ->
         * 0.767/0.618; 0 disables it.
         */
        private double evidenceSoftBoostWeight = 0.50;
        private int evidenceSoftBoostTopN = 2;
        /**
         * Experimental: when ProductEvidence is WEAK/AMBIGUOUS and the request is
         * unscoped, guarantee the best candidate of each top evidence product a
         * fixed early slot in the head (same diversity rule as explicit
         * multi-product questions). Never filters and never changes top-1.
         */
        private boolean evidenceProductDiversityEnabled = false;
        private int evidenceProductDiversityTopN = 2;
        /**
         * IBM heading-token rerank coefficient. 1.0 is the measured default
         * ({@code fused * (1 + overlap)}); 0 disables the token boost.
         */
        private double headingTokenBoost = 1.0;

        /**
         * Heading-token overlap rerank coefficient for PostgreSQL unscoped
         * queries. 1.0 matches the historical IBM coefficient; higher values
         * make heading overlap aggressive enough to displace other products'
         * answers on generic unscoped questions.
         */
        private double postgresHeadingTokenBoost = 1.0;

        /**
         * Apply the heading-token overlap rerank to PostgreSQL candidates as
         * well (IBM candidates were the only ones reranked). Enabled by
         * default; set false to disable.
         */
        private boolean postgresHeadingTokenRerankEnabled = true;

        /**
         * Enable heading-token overlap rerank for PostgreSQL product-scoped
         * queries. Default false (opt-in).
         */
        private boolean postgresScopedHeadingTokenRerankEnabled = false;

        /**
         * Allow product-scoped canonical query rules to append their canonical
         * term when no product is named (append-only, no product filter).
         * Enabled by default; set false to disable.
         */
        private boolean unscopedCanonicalRulesEnabled = true;
        /**
         * Experimental: allow the heading-token rerank for CICS queries that
         * carry an EXEC CICS identifier (the exact-match anchor is preserved;
         * the heading overlap only breaks ties among CICS sections).
         */
        private boolean cicsIdentifierHeadingRerankEnabled = false;
        /**
         * Apply heading-token overlap rerank to IBM candidates in unscoped
         * English queries (scoped IBM already has it). German queries are
         * excluded because their partial glossary expansion makes heading
         * overlap noisy. Enabled by default; set false to disable.
         */
        private boolean unscopedHeadingTokenRerankEnabled = true;
        /**
         * Experimental: use only the leaf heading segment (closest section)
         * instead of the whole heading path for the token overlap.
         */
        private boolean headingTokenLeafOnly = false;
        /**
         * Opt-in multi-query retrieval: run targeted variants (identifier,
         * product-scoped, stopword-stripped) and fuse them with reciprocal rank
         * fusion. The original query always runs and its best hit is anchored
         * in the fused head. Off by default until measured.
         */
        private boolean multiQueryEnabled = false;
        /** Extra variants besides the original; 0 disables the planner. */
        private int multiQueryMaxVariants = 3;
        /**
         * Multi-product retrieval for questions that name more than one
         * product: in the single unscoped retrieval pass the best candidate of
         * each named product is guaranteed an early slot in the head when one
         * product would otherwise monopolise it. Measured 2026-12-16:
         * cross-product recall@10 0.750 -> 1.000, MRR@10 0.364 -> 0.424; other
         * evaluated sets unchanged. Enabled by default; set false to restore
         * the unfiltered order.
         */
        private boolean multiProductScopeEnabled = true;
        /**
         * Opt-in: when the query contains a content token the index vocabulary
         * does not know and names no technical identifier, try one spelling
         * correction and retry once. Default off until it has been measured.
         */
        private boolean autoCorrect = false;
        /**
         * Opt-in passage-level rerank cascade (hybrid only). Default off: the
         * measured support@1 is 0.505 at 279/365 ms p50/p95, which is not yet
         * a default path. See {@link PassageRerank} and docs/SEARCH.md.
         */
        private PassageRerank passageRerank = new PassageRerank();

        public int getBm25TopK() {
            return bm25TopK;
        }

        public void setBm25TopK(int bm25TopK) {
            this.bm25TopK = bm25TopK;
        }

        public int getVectorTopK() {
            return vectorTopK;
        }

        public void setVectorTopK(int vectorTopK) {
            this.vectorTopK = vectorTopK;
        }

        public int getQueryCacheSize() {
            return queryCacheSize;
        }

        public void setQueryCacheSize(int queryCacheSize) {
            this.queryCacheSize = queryCacheSize;
        }

        public int getResultCacheSize() {
            return resultCacheSize;
        }

        public void setResultCacheSize(int resultCacheSize) {
            this.resultCacheSize = resultCacheSize;
        }

        public long getCoalesceTimeoutMillis() {
            return coalesceTimeoutMillis;
        }

        public void setCoalesceTimeoutMillis(long coalesceTimeoutMillis) {
            this.coalesceTimeoutMillis = Math.max(0L, Math.min(600_000L, coalesceTimeoutMillis));
        }

        public int getRrfK() {
            return rrfK;
        }

        public void setRrfK(int rrfK) {
            this.rrfK = rrfK;
        }

        public double getRrfBm25Weight() {
            return rrfBm25Weight;
        }

        public void setRrfBm25Weight(double rrfBm25Weight) {
            this.rrfBm25Weight = rrfBm25Weight;
        }

        public double getRrfVectorWeight() {
            return rrfVectorWeight;
        }

        public void setRrfVectorWeight(double rrfVectorWeight) {
            this.rrfVectorWeight = rrfVectorWeight;
        }

        public double getRrfVectorWeightUnscoped() {
            return rrfVectorWeightUnscoped;
        }

        public void setRrfVectorWeightUnscoped(double rrfVectorWeightUnscoped) {
            this.rrfVectorWeightUnscoped = rrfVectorWeightUnscoped;
        }

        public double getUnscopedProductPriorWeight() {
            return unscopedProductPriorWeight;
        }

        public void setUnscopedProductPriorWeight(double unscopedProductPriorWeight) {
            this.unscopedProductPriorWeight = unscopedProductPriorWeight;
        }

        public int getUnscopedProductPriorMinHits() {
            return unscopedProductPriorMinHits;
        }

        public void setUnscopedProductPriorMinHits(int unscopedProductPriorMinHits) {
            this.unscopedProductPriorMinHits = unscopedProductPriorMinHits;
        }

        public double getUnscopedProductPriorMargin() {
            return unscopedProductPriorMargin;
        }

        public void setUnscopedProductPriorMargin(double unscopedProductPriorMargin) {
            this.unscopedProductPriorMargin = unscopedProductPriorMargin;
        }

        /**
         * Multiplier for the semantic heading-vector rerank of IBM candidates.
         * Zero disables the signal (BM25 + body KNN only). Measured optimum on
         * the 160-question IBM set is 14.0 (MRR 0.863 -> 0.871).
         */
        public double getHeadingVectorBoost() {
            return headingVectorBoost;
        }

        public boolean isUnscopedHeadingRerank() {
            return unscopedHeadingRerank;
        }

        public void setUnscopedHeadingRerank(boolean unscopedHeadingRerank) {
            this.unscopedHeadingRerank = unscopedHeadingRerank;
        }

        public void setHeadingVectorBoost(double headingVectorBoost) {
            this.headingVectorBoost = headingVectorBoost;
        }

        public double getDocAuthorityBoost() {
            return docAuthorityBoost;
        }

        public void setDocAuthorityBoost(double docAuthorityBoost) {
            this.docAuthorityBoost = docAuthorityBoost;
        }

        public double getNavigationPenalty() {
            return navigationPenalty;
        }

        public void setNavigationPenalty(double navigationPenalty) {
            this.navigationPenalty = navigationPenalty;
        }

        public double getAppendixPenalty() {
            return appendixPenalty;
        }

        public void setAppendixPenalty(double appendixPenalty) {
            this.appendixPenalty = appendixPenalty;
        }

        public double getTableBoost() {
            return tableBoost;
        }

        public void setTableBoost(double tableBoost) {
            this.tableBoost = tableBoost;
        }

        public List<String> getTableBoostProducts() {
            return tableBoostProducts;
        }

        public void setTableBoostProducts(List<String> tableBoostProducts) {
            this.tableBoostProducts = tableBoostProducts == null
                    ? new ArrayList<>()
                    : new ArrayList<>(tableBoostProducts);
        }

        public List<String> getTableBoostQueryTerms() {
            return tableBoostQueryTerms;
        }

        public void setTableBoostQueryTerms(List<String> tableBoostQueryTerms) {
            this.tableBoostQueryTerms = tableBoostQueryTerms == null
                    ? new ArrayList<>()
                    : new ArrayList<>(tableBoostQueryTerms);
        }

        public boolean isTableBranchEnabled() {
            return tableBranchEnabled;
        }

        public void setTableBranchEnabled(boolean tableBranchEnabled) {
            this.tableBranchEnabled = tableBranchEnabled;
        }

        public int getTableBranchTopK() {
            return tableBranchTopK;
        }

        public void setTableBranchTopK(int tableBranchTopK) {
            this.tableBranchTopK = Math.max(1, tableBranchTopK);
        }

        public double getTableBranchWeight() {
            return tableBranchWeight;
        }

        public void setTableBranchWeight(double tableBranchWeight) {
            this.tableBranchWeight = tableBranchWeight;
        }

        public double getTableBranchWeightUnscoped() {
            return tableBranchWeightUnscoped;
        }

        public void setTableBranchWeightUnscoped(double tableBranchWeightUnscoped) {
            this.tableBranchWeightUnscoped = tableBranchWeightUnscoped;
        }

        public double getTableIntentMaxDocFreqRatio() {
            return tableIntentMaxDocFreqRatio;
        }

        public void setTableIntentMaxDocFreqRatio(double tableIntentMaxDocFreqRatio) {
            this.tableIntentMaxDocFreqRatio = Math.max(0.0, tableIntentMaxDocFreqRatio);
        }

        public double getRrfBm25WeightUnscoped() {
            return rrfBm25WeightUnscoped;
        }

        public void setRrfBm25WeightUnscoped(double rrfBm25WeightUnscoped) {
            this.rrfBm25WeightUnscoped = rrfBm25WeightUnscoped;
        }

        public Map<String, Double> getRrfBm25Weights() {
            return rrfBm25Weights;
        }

        public void setRrfBm25Weights(Map<String, Double> rrfBm25Weights) {
            this.rrfBm25Weights = rrfBm25Weights == null
                    ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(rrfBm25Weights);
        }

        public double getMmrLambda() {
            return mmrLambda;
        }

        public void setMmrLambda(double mmrLambda) {
            this.mmrLambda = mmrLambda;
        }

        public int getMaxChunksPerDoc() {
            return maxChunksPerDoc;
        }

        public void setMaxChunksPerDoc(int maxChunksPerDoc) {
            this.maxChunksPerDoc = maxChunksPerDoc;
        }

        public int getMinLexicalOverlap() {
            return minLexicalOverlap;
        }

        public void setMinLexicalOverlap(int minLexicalOverlap) {
            this.minLexicalOverlap = Math.max(0, minLexicalOverlap);
        }

        public String getAnswerabilityRule() {
            return answerabilityRule;
        }

        public void setAnswerabilityRule(String answerabilityRule) {
            this.answerabilityRule = answerabilityRule;
        }

        /**
         * Effective gate after folding in the legacy {@code answerability-v2}
         * flag. Unknown values deliberately degrade to {@code v1}: a typo must
         * not silently activate a gate the operator did not measure.
         */
        public String effectiveAnswerabilityRule() {
            String rule = answerabilityRule == null || answerabilityRule.isBlank()
                    ? "strict"
                    : answerabilityRule.strip().toLowerCase(java.util.Locale.ROOT);
            if (!"v1".equals(rule) && !"v2".equals(rule) && !"mixed".equals(rule)
                    && !"strict".equals(rule) && !"calibrated".equals(rule)) {
                return "v1";
            }
            if ("v1".equals(rule) && answerabilityV2) {
                return "v2";
            }
            return rule;
        }

        public boolean isAnswerabilityV2() {
            return "v2".equals(effectiveAnswerabilityRule());
        }

        public void setAnswerabilityV2(boolean answerabilityV2) {
            this.answerabilityV2 = answerabilityV2;
        }

        public Map<String, Integer> getMaxChunksPerDocByProduct() {
            return maxChunksPerDocByProduct;
        }

        public void setMaxChunksPerDocByProduct(Map<String, Integer> maxChunksPerDocByProduct) {
            this.maxChunksPerDocByProduct = maxChunksPerDocByProduct;
        }

        /**
         * Product-scoped chunk cap for the final hit list. IBM manuals have
         * long, multi-chunk sections, so a strict two-chunk cap hides the
         * correct section behind sibling chunks of the same document; short
         * Spring pages keep the default. Without a product filter the mixed
         * result set keeps the conservative default to preserve diversity.
         */
        public int maxChunksPerDoc(String product) {
            if (maxChunksPerDocByProduct != null) {
                for (String key : ProductScope.lookupKeys(product)) {
                    Integer override = maxChunksPerDocByProduct.get(key);
                    if (override != null && override > 0) {
                        return override;
                    }
                }
            }
            return maxChunksPerDoc;
        }

        public int getSnippetTokens() {
            return snippetTokens;
        }

        public void setSnippetTokens(int snippetTokens) {
            this.snippetTokens = snippetTokens;
        }

        public boolean isIdentifierBoost() {
            return identifierBoost;
        }

        public void setIdentifierBoost(boolean identifierBoost) {
            this.identifierBoost = identifierBoost;
        }

        public float getTitleBoost() {
            return titleBoost;
        }

        public void setTitleBoost(float titleBoost) {
            this.titleBoost = titleBoost;
        }

        public float getHeadingBoost() {
            return headingBoost;
        }

        public void setHeadingBoost(float headingBoost) {
            this.headingBoost = headingBoost;
        }

        public float getIdentifierHeadingBoost() {
            return identifierHeadingBoost;
        }

        public void setIdentifierHeadingBoost(float identifierHeadingBoost) {
            this.identifierHeadingBoost = identifierHeadingBoost;
        }

        public float getBodyBoost() {
            return bodyBoost;
        }

        public void setBodyBoost(float bodyBoost) {
            this.bodyBoost = bodyBoost;
        }

        public float getBodyStemmedBoost() {
            return bodyStemmedBoost;
        }

        public void setBodyStemmedBoost(float bodyStemmedBoost) {
            this.bodyStemmedBoost = bodyStemmedBoost;
        }

        public float getPhraseHeadingBoost() {
            return phraseHeadingBoost;
        }

        public void setPhraseHeadingBoost(float phraseHeadingBoost) {
            this.phraseHeadingBoost = phraseHeadingBoost;
        }

        public float getPhraseTitleBoost() {
            return phraseTitleBoost;
        }

        public void setPhraseTitleBoost(float phraseTitleBoost) {
            this.phraseTitleBoost = phraseTitleBoost;
        }

        public float getPhraseBodyBoost() {
            return phraseBodyBoost;
        }

        public void setPhraseBodyBoost(float phraseBodyBoost) {
            this.phraseBodyBoost = phraseBodyBoost;
        }

        public boolean isGlossaryEnabled() {
            return glossaryEnabled;
        }

        public void setGlossaryEnabled(boolean glossaryEnabled) {
            this.glossaryEnabled = glossaryEnabled;
        }

        public int getGlossaryMaxTerms() {
            return glossaryMaxTerms;
        }

        public void setGlossaryMaxTerms(int glossaryMaxTerms) {
            this.glossaryMaxTerms = glossaryMaxTerms;
        }

        public boolean isAutoScope() {
            return autoScope;
        }

        public void setAutoScope(boolean autoScope) {
            this.autoScope = autoScope;
        }

        public boolean isProductEvidenceEnabled() {
            return productEvidenceEnabled;
        }

        public void setProductEvidenceEnabled(boolean productEvidenceEnabled) {
            this.productEvidenceEnabled = productEvidenceEnabled;
        }

        public double getProductEvidenceMinScore() {
            return productEvidenceMinScore;
        }

        public void setProductEvidenceMinScore(double productEvidenceMinScore) {
            this.productEvidenceMinScore = productEvidenceMinScore;
        }

        public double getProductEvidenceClearMargin() {
            return productEvidenceClearMargin;
        }

        public void setProductEvidenceClearMargin(double productEvidenceClearMargin) {
            this.productEvidenceClearMargin = productEvidenceClearMargin;
        }

        public double getProductEvidenceAmbiguousMargin() {
            return productEvidenceAmbiguousMargin;
        }

        public void setProductEvidenceAmbiguousMargin(double value) {
            this.productEvidenceAmbiguousMargin = value;
        }

        public double getProductEvidenceMinCoverage() {
            return productEvidenceMinCoverage;
        }

        public void setProductEvidenceMinCoverage(double productEvidenceMinCoverage) {
            this.productEvidenceMinCoverage = productEvidenceMinCoverage;
        }

        public double getProductEvidenceSmoothingDocs() {
            return productEvidenceSmoothingDocs;
        }

        public void setProductEvidenceSmoothingDocs(double productEvidenceSmoothingDocs) {
            this.productEvidenceSmoothingDocs = productEvidenceSmoothingDocs;
        }

        public double getProductEvidenceMaxDocFreqRatio() {
            return productEvidenceMaxDocFreqRatio;
        }

        public void setProductEvidenceMaxDocFreqRatio(double value) {
            this.productEvidenceMaxDocFreqRatio = value;
        }

        public double getProductEvidenceHeadingWeight() {
            return productEvidenceHeadingWeight;
        }

        public void setProductEvidenceHeadingWeight(double productEvidenceHeadingWeight) {
            this.productEvidenceHeadingWeight = productEvidenceHeadingWeight;
        }

        public double getEvidenceSoftBoostWeight() {
            return evidenceSoftBoostWeight;
        }

        public void setEvidenceSoftBoostWeight(double evidenceSoftBoostWeight) {
            this.evidenceSoftBoostWeight = evidenceSoftBoostWeight;
        }

        public int getEvidenceSoftBoostTopN() {
            return evidenceSoftBoostTopN;
        }

        public void setEvidenceSoftBoostTopN(int evidenceSoftBoostTopN) {
            this.evidenceSoftBoostTopN = Math.max(1, evidenceSoftBoostTopN);
        }

        public boolean isEvidenceProductDiversityEnabled() {
            return evidenceProductDiversityEnabled;
        }

        public void setEvidenceProductDiversityEnabled(boolean evidenceProductDiversityEnabled) {
            this.evidenceProductDiversityEnabled = evidenceProductDiversityEnabled;
        }

        public int getEvidenceProductDiversityTopN() {
            return evidenceProductDiversityTopN;
        }

        public void setEvidenceProductDiversityTopN(int evidenceProductDiversityTopN) {
            this.evidenceProductDiversityTopN = Math.max(1, evidenceProductDiversityTopN);
        }

        public double getHeadingTokenBoost() {
            return headingTokenBoost;
        }

        public void setHeadingTokenBoost(double headingTokenBoost) {
            this.headingTokenBoost = headingTokenBoost;
        }

        public double getPostgresHeadingTokenBoost() {
            return postgresHeadingTokenBoost;
        }

        public void setPostgresHeadingTokenBoost(double value) {
            this.postgresHeadingTokenBoost = Math.max(0.0, value);
        }

        public boolean isPostgresHeadingTokenRerankEnabled() {
            return postgresHeadingTokenRerankEnabled;
        }

        public void setPostgresHeadingTokenRerankEnabled(boolean value) {
            this.postgresHeadingTokenRerankEnabled = value;
        }

        public boolean isPostgresScopedHeadingTokenRerankEnabled() {
            return postgresScopedHeadingTokenRerankEnabled;
        }

        public void setPostgresScopedHeadingTokenRerankEnabled(boolean value) {
            this.postgresScopedHeadingTokenRerankEnabled = value;
        }

        public boolean isUnscopedCanonicalRulesEnabled() {
            return unscopedCanonicalRulesEnabled;
        }

        public void setUnscopedCanonicalRulesEnabled(boolean value) {
            this.unscopedCanonicalRulesEnabled = value;
        }

        public boolean isCicsIdentifierHeadingRerankEnabled() {
            return cicsIdentifierHeadingRerankEnabled;
        }

        public void setCicsIdentifierHeadingRerankEnabled(boolean value) {
            this.cicsIdentifierHeadingRerankEnabled = value;
        }

        public boolean isUnscopedHeadingTokenRerankEnabled() {
            return unscopedHeadingTokenRerankEnabled;
        }

        public void setUnscopedHeadingTokenRerankEnabled(boolean value) {
            this.unscopedHeadingTokenRerankEnabled = value;
        }

        public boolean isHeadingTokenLeafOnly() {
            return headingTokenLeafOnly;
        }

        public void setHeadingTokenLeafOnly(boolean headingTokenLeafOnly) {
            this.headingTokenLeafOnly = headingTokenLeafOnly;
        }

        public boolean isMultiQueryEnabled() {
            return multiQueryEnabled;
        }

        public void setMultiQueryEnabled(boolean multiQueryEnabled) {
            this.multiQueryEnabled = multiQueryEnabled;
        }

        public int getMultiQueryMaxVariants() {
            return multiQueryMaxVariants;
        }

        public void setMultiQueryMaxVariants(int multiQueryMaxVariants) {
            this.multiQueryMaxVariants = Math.max(0, multiQueryMaxVariants);
        }

        public boolean isMultiProductScopeEnabled() {
            return multiProductScopeEnabled;
        }

        public void setMultiProductScopeEnabled(boolean multiProductScopeEnabled) {
            this.multiProductScopeEnabled = multiProductScopeEnabled;
        }

        public int getGlossaryRefreshSeconds() {
            return glossaryRefreshSeconds;
        }

        public void setGlossaryRefreshSeconds(int glossaryRefreshSeconds) {
            this.glossaryRefreshSeconds = glossaryRefreshSeconds;
        }

        public boolean isAutoCorrect() {
            return autoCorrect;
        }

        public void setAutoCorrect(boolean autoCorrect) {
            this.autoCorrect = autoCorrect;
        }

        public PassageRerank getPassageRerank() {
            return passageRerank;
        }

        public void setPassageRerank(PassageRerank passageRerank) {
            this.passageRerank = passageRerank == null ? new PassageRerank() : passageRerank;
        }

        /**
         * Passage cascade behind {@code kb.search.passage-rerank.enabled}. It
         * splits the top candidates into passages, keeps the lexically best
         * ones per chunk, scores them with the production cross-encoder and
         * ranks the chunks by their best passage. Off by default; the MCP
         * schema and the default ranking are unchanged. An optional relative
         * top-1/top-2 margin gate keeps confident queries out of the cascade.
         */
        public static class PassageRerank {
            private boolean enabled = false;
            /** Retrieval window scored per query, clamped to 1..20. */
            private int candidates = 5;
            /** Passages per chunk kept by the lexical prefilter, clamped to 1..8. */
            private int maxPassagesPerChunk = 2;
            /** Product scope; an empty list means every product. */
            private List<String> products = new ArrayList<>();
            /**
             * Relative top-1/top-2 score margin up to which the cascade runs.
             * {@code <= 0} always reranks (old behaviour); {@code > 0} reranks
             * only when {@code (top1 - top2) / top1} is at most this value.
             * The default 1.0 keeps the old always-rerank behaviour because a
             * relative margin cannot exceed 1 for non-negative scores.
             */
            private double triggerMargin = 1.0;
            /** With fewer hits than this the margin cannot be trusted; always rerank. */
            private int minHits = 2;
            /**
             * Trigger strategy: {@code margin} (default, W21), {@code disagreement}
             * (BM25/vector branch disagreement) or {@code always}. Unknown values
             * fall back to {@code margin}.
             */
            private String triggerMode = "margin";
            /** Disagreement mode: top-1 keyword/vector rank gap that triggers. */
            private int disagreementRankGap = 5;
            /** Disagreement mode: minimum top-5 hits that must carry both ranks. */
            private int disagreementMinOverlap = 3;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public int getCandidates() {
                return candidates;
            }

            public void setCandidates(int candidates) {
                this.candidates = Math.max(1, Math.min(20, candidates));
            }

            public int getMaxPassagesPerChunk() {
                return maxPassagesPerChunk;
            }

            public void setMaxPassagesPerChunk(int maxPassagesPerChunk) {
                this.maxPassagesPerChunk = Math.max(1, Math.min(8, maxPassagesPerChunk));
            }

            public List<String> getProducts() {
                return products;
            }

            public void setProducts(List<String> products) {
                this.products = products == null ? new ArrayList<>() : new ArrayList<>(products);
            }

            public double getTriggerMargin() {
                return triggerMargin;
            }

            public void setTriggerMargin(double triggerMargin) {
                this.triggerMargin = triggerMargin;
            }

            public int getMinHits() {
                return minHits;
            }

            public void setMinHits(int minHits) {
                this.minHits = Math.max(1, minHits);
            }

            public String getTriggerMode() {
                return triggerMode;
            }

            public void setTriggerMode(String triggerMode) {
                this.triggerMode = triggerMode == null || triggerMode.isBlank()
                        ? "margin" : triggerMode.strip();
            }

            public int getDisagreementRankGap() {
                return disagreementRankGap;
            }

            public void setDisagreementRankGap(int disagreementRankGap) {
                this.disagreementRankGap = Math.max(1, disagreementRankGap);
            }

            public int getDisagreementMinOverlap() {
                return disagreementMinOverlap;
            }

            public void setDisagreementMinOverlap(int disagreementMinOverlap) {
                this.disagreementMinOverlap = Math.max(1, disagreementMinOverlap);
            }
        }
    }

    public static class Ingest {
        private int chunkTokens = 350;
        private int commitInterval = 5;
        private long writePauseMs = 0;
        private int maxParallelFetches = 6;
        private boolean dropBoilerplate = true;
        private boolean pdfLayout = true;
        private String userAgent = "kb-ingest/0.1 (local knowledge base)";
        /**
         * Extra file types for directory and Git sources. The built-in
         * extensions (Markdown, HTML, AsciiDoc, PDF) stay active; an entry
         * maps extensions to a MIME type or to a built-in parser name.
         */
        private List<DocumentType> documentTypes = new ArrayList<>();

        public List<DocumentType> getDocumentTypes() {
            return documentTypes;
        }

        public void setDocumentTypes(List<DocumentType> documentTypes) {
            this.documentTypes = documentTypes == null ? new ArrayList<>() : documentTypes;
        }

        public int getChunkTokens() {
            return chunkTokens;
        }

        public void setChunkTokens(int chunkTokens) {
            this.chunkTokens = chunkTokens;
        }

        public int getCommitInterval() {
            return commitInterval;
        }

        public void setCommitInterval(int commitInterval) {
            this.commitInterval = commitInterval;
        }

        public long getWritePauseMs() {
            return writePauseMs;
        }

        public void setWritePauseMs(long writePauseMs) {
            this.writePauseMs = writePauseMs;
        }

        public boolean isDropBoilerplate() {
            return dropBoilerplate;
        }

        public void setDropBoilerplate(boolean dropBoilerplate) {
            this.dropBoilerplate = dropBoilerplate;
        }

        public boolean isPdfLayout() {
            return pdfLayout;
        }

        public void setPdfLayout(boolean pdfLayout) {
            this.pdfLayout = pdfLayout;
        }

        public int getMaxParallelFetches() {
            return maxParallelFetches;
        }

        public void setMaxParallelFetches(int maxParallelFetches) {
            this.maxParallelFetches = maxParallelFetches;
        }

        public String getUserAgent() {
            return userAgent;
        }

        public void setUserAgent(String userAgent) {
            this.userAgent = userAgent;
        }
    }

    /**
     * One configured file type. {@code extensions} are matched against the file
     * name (with or without the dot). Give either {@code mime} or a built-in
     * {@code parser} name ({@code plain-text}, {@code markdown}, {@code html},
     * {@code asciidoc}, {@code pdf}).
     */
    public static class DocumentType {
        private List<String> extensions = new ArrayList<>();
        private String mime;
        private String parser;

        public List<String> getExtensions() {
            return extensions;
        }

        public void setExtensions(List<String> extensions) {
            this.extensions = extensions == null ? new ArrayList<>() : extensions;
        }

        public String getMime() {
            return mime;
        }

        public void setMime(String mime) {
            this.mime = mime;
        }

        public String getParser() {
            return parser;
        }

        public void setParser(String parser) {
            this.parser = parser;
        }
    }

    public static class Embedding {
        private boolean enabled = true;
        private boolean warmup = true;
        private String model = "multilingual-e5-base";
        private int dim = 768;
        private String modelPath = "./data/models/multilingual-e5-base.onnx";
        private String tokenizerPath = "./data/models/multilingual-e5-base.tokenizer.json";
        private String queryPrefix = "query: ";
        private String passagePrefix = "passage: ";
        private boolean headingContext = false;
        private int maxTokens = 512;
        private int batchSize = 16;
        /** 0 = AUTO: min(2, max(1, availableProcessors / 2)); explicit 1/2 win. */
        private int threads = 0;
        private int padTokenId = 1;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isWarmup() {
            return warmup;
        }

        public void setWarmup(boolean warmup) {
            this.warmup = warmup;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public int getDim() {
            return dim;
        }

        public void setDim(int dim) {
            this.dim = dim;
        }

        public String getModelPath() {
            return modelPath;
        }

        public void setModelPath(String modelPath) {
            this.modelPath = modelPath;
        }

        public String getTokenizerPath() {
            return tokenizerPath;
        }

        public void setTokenizerPath(String tokenizerPath) {
            this.tokenizerPath = tokenizerPath;
        }

        /**
         * Experimental: embed {@code heading_path + body} as the passage instead
         * of the body alone. The cache uses a separate model suffix so the old
         * body-only vectors are not reused.
         */
        public boolean isHeadingContext() {
            return headingContext;
        }

        public void setHeadingContext(boolean headingContext) {
            this.headingContext = headingContext;
        }

        public String getQueryPrefix() {
            return queryPrefix;
        }

        public void setQueryPrefix(String queryPrefix) {
            this.queryPrefix = queryPrefix;
        }

        public String getPassagePrefix() {
            return passagePrefix;
        }

        public void setPassagePrefix(String passagePrefix) {
            this.passagePrefix = passagePrefix;
        }

        public int getMaxTokens() {
            return maxTokens;
        }

        public void setMaxTokens(int maxTokens) {
            this.maxTokens = maxTokens;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getThreads() {
            return threads;
        }

        public void setThreads(int threads) {
            this.threads = threads;
        }

        public int getPadTokenId() {
            return padTokenId;
        }

        public void setPadTokenId(int padTokenId) {
            this.padTokenId = padTokenId;
        }
    }

    /**
     * Optional cross-encoder rerank of the final hybrid hits. Runs after MMR and
     * only touches the top-N results; the retrieval pipeline stays unchanged.
     */
    public static class Rerank {
        /**
         * Measured 2026-10-29: rerank lifts Spring Batch MRR 0.854 -> 0.941 but
         * lowers IBM 0.858 -> 0.843 and costs ~4x latency (p95 370 ms). It is
         * therefore enabled only for the products in {@link #products}.
         */
        private boolean enabled = true;
        private List<String> products = new ArrayList<>(List.of("spring-batch"));
        private boolean warmup = true;
        private String model = "mmarco-mMiniLMv2-L12-H384-v1";
        private String modelPath = "./data/models/mmarco-mMiniLMv2-L12-H384-v1.onnx";
        private String tokenizerPath = "./data/models/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json";
        private int topN = 5;
        private int maxLength = 256;
        private int batchSize = 5;
        /** 0 = AUTO: min(2, max(1, availableProcessors / 2)); explicit 1/2 win. */
        private int threads = 0;
        private int padTokenId = 1;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public List<String> getProducts() {
            return products;
        }

        public void setProducts(List<String> products) {
            this.products = products == null || products.isEmpty()
                    ? new ArrayList<>(List.of("spring-batch"))
                    : new ArrayList<>(products);
        }

        public boolean isWarmup() {
            return warmup;
        }

        public void setWarmup(boolean warmup) {
            this.warmup = warmup;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getModelPath() {
            return modelPath;
        }

        public void setModelPath(String modelPath) {
            this.modelPath = modelPath;
        }

        public String getTokenizerPath() {
            return tokenizerPath;
        }

        public void setTokenizerPath(String tokenizerPath) {
            this.tokenizerPath = tokenizerPath;
        }

        public int getTopN() {
            return topN;
        }

        public void setTopN(int topN) {
            this.topN = topN;
        }

        public int getMaxLength() {
            return maxLength;
        }

        public void setMaxLength(int maxLength) {
            this.maxLength = maxLength;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getThreads() {
            return threads;
        }

        public void setThreads(int threads) {
            this.threads = threads;
        }

        public int getPadTokenId() {
            return padTokenId;
        }

        public void setPadTokenId(int padTokenId) {
            this.padTokenId = padTokenId;
        }
    }

    /**
     * Passage-level cascade for the offline {@code --kb.mode=passage-eval}
     * harness. It only bounds the harness: retrieval, ranking and the MCP
     * schema stay untouched.
     */
    public static class Passage {
        /** Retrieval window per query, clamped to 1..20 ({@code SearchRequest}). */
        private int candidates = 5;
        /** Passages per chunk kept by the lexical prefilter, clamped to 1..8. */
        private int maxPassagesPerChunk = 2;
        /**
         * When true, only the lexically best passages of a chunk reach the
         * cross-encoder; false scores every split passage.
         */
        private boolean lexicalPrefilter = true;

        public int getCandidates() {
            return candidates;
        }

        public void setCandidates(int candidates) {
            this.candidates = Math.max(1, Math.min(20, candidates));
        }

        public int getMaxPassagesPerChunk() {
            return maxPassagesPerChunk;
        }

        public void setMaxPassagesPerChunk(int maxPassagesPerChunk) {
            this.maxPassagesPerChunk = Math.max(1, Math.min(8, maxPassagesPerChunk));
        }

        public boolean isLexicalPrefilter() {
            return lexicalPrefilter;
        }

        public void setLexicalPrefilter(boolean lexicalPrefilter) {
            this.lexicalPrefilter = lexicalPrefilter;
        }
    }

    public static class Mcp {
        private String transport = "streamable-http";
        private String host = "127.0.0.1";
        private int port = 8080;
        private String path = "/mcp";
        private String token = "";
        /**
         * Explicit opt-out from the non-loopback guard. Only set this when a
         * trusted reverse proxy authenticates every caller; the default refuses
         * to start an unauthenticated endpoint that is reachable from outside.
         */
        private boolean allowUnauthenticated = false;
        private int requestTimeoutSeconds = 30;
        /**
         * Ping interval for streamable-http sessions. Keeps an idle but healthy client
         * inside the sweep window and detects dead sockets; {@code 0} disables pings.
         */
        private int keepAliveSeconds = 30;
        /**
         * Interval for evicting sessions without traffic or an open stream;
         * {@code 0} disables the sweeper, leaving sessions until process shutdown.
         */
        private int sessionSweepSeconds = 1800;
        /** Optional OAuth 2.1 authorization server for directory clients. */
        private OAuth oauth = new OAuth();

        public String getTransport() {
            return transport;
        }

        public void setTransport(String transport) {
            this.transport = transport;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getPath() {
            return path;
        }

        /** Normalized endpoint path: leading slash, no trailing slash, default {@code /mcp}. */
        public void setPath(String path) {
            if (path == null || path.isBlank()) {
                this.path = "/mcp";
                return;
            }
            String normalized = path.strip();
            if (!normalized.startsWith("/")) {
                normalized = "/" + normalized;
            }
            while (normalized.length() > 1 && normalized.endsWith("/")) {
                normalized = normalized.substring(0, normalized.length() - 1);
            }
            this.path = normalized;
        }

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public boolean isAllowUnauthenticated() {
            return allowUnauthenticated;
        }

        public void setAllowUnauthenticated(boolean allowUnauthenticated) {
            this.allowUnauthenticated = allowUnauthenticated;
        }

        public int getRequestTimeoutSeconds() {
            return requestTimeoutSeconds;
        }

        public void setRequestTimeoutSeconds(int requestTimeoutSeconds) {
            this.requestTimeoutSeconds = requestTimeoutSeconds;
        }

        public int getKeepAliveSeconds() {
            return keepAliveSeconds;
        }

        public void setKeepAliveSeconds(int keepAliveSeconds) {
            this.keepAliveSeconds = keepAliveSeconds;
        }

        public int getSessionSweepSeconds() {
            return sessionSweepSeconds;
        }

        public void setSessionSweepSeconds(int sessionSweepSeconds) {
            this.sessionSweepSeconds = sessionSweepSeconds;
        }

        /**
         * SDK keep-alive interval; {@code null} disables the scheduler. Non-positive values
         * are treated as "off" so a typo cannot create a zero-delay ping loop.
         */
        public Duration keepAliveInterval() {
            return keepAliveSeconds > 0 ? Duration.ofSeconds(keepAliveSeconds) : null;
        }

        /**
         * SDK session-sweep interval; {@code null} disables the sweeper. Non-positive values
         * are treated as "off" so a typo cannot reap every session immediately.
         */
        public Duration sessionSweepInterval() {
            return sessionSweepSeconds > 0 ? Duration.ofSeconds(sessionSweepSeconds) : null;
        }

        public OAuth getOauth() {
            return oauth;
        }

        public void setOauth(OAuth oauth) {
            this.oauth = oauth == null ? new OAuth() : oauth;
        }
    }

    /**
     * Optional OAuth 2.1 authorization/resource server. Off by default; the
     * static bearer token remains the simplest way to call the MCP endpoint.
     */
    public static class OAuth {
        private boolean enabled;
        /**
         * Public issuer used in discovery metadata, for example
         * {@code https://kb.example.org}. Empty derives it from the request,
         * which is correct for loopback use and wrong behind a proxy unless
         * forwarded headers are configured.
         */
        private String issuer = "";
        /** Operator password for the consent page; set via KB_OAUTH_PASSWORD. */
        private String password = "";
        private int codeSeconds = 60;
        private int accessTokenSeconds = 3600;
        private int refreshTokenSeconds = 2_592_000;
        private List<String> scopes = List.of("mcp:read");

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getCodeSeconds() {
            return codeSeconds;
        }

        public void setCodeSeconds(int codeSeconds) {
            this.codeSeconds = codeSeconds;
        }

        public int getAccessTokenSeconds() {
            return accessTokenSeconds;
        }

        public void setAccessTokenSeconds(int accessTokenSeconds) {
            this.accessTokenSeconds = accessTokenSeconds;
        }

        public int getRefreshTokenSeconds() {
            return refreshTokenSeconds;
        }

        public void setRefreshTokenSeconds(int refreshTokenSeconds) {
            this.refreshTokenSeconds = refreshTokenSeconds;
        }

        public List<String> getScopes() {
            return scopes;
        }

        public void setScopes(List<String> scopes) {
            this.scopes = scopes == null || scopes.isEmpty() ? List.of("mcp:read") : List.copyOf(scopes);
        }
    }

    public static class Admin {
        private boolean enabled;
        /**
         * Second, narrower switch for the MCP ingest tools. {@code kb_ingest} and
         * {@code kb_ingest_status} need both this flag and {@link #enabled}; the
         * admin web UI only needs {@link #enabled}.
         */
        private boolean ingestEnabled;
        /**
         * Third, narrower switch for the read-only MCP eval tools.
         * {@code kb_eval_sets} and {@code kb_eval_questions} need both this
         * flag and {@link #enabled}.
         */
        private boolean evalEnabled;
        /**
         * Fourth switch for the write MCP eval tool. {@code kb_eval_question_add}
         * needs {@link #enabled}, {@link #evalEnabled}, this flag and a
         * non-blank {@code kb.mcp.token}.
         */
        private boolean evalWriteEnabled;
        private String user = "admin";
        private String password;
        private String passwordHash;
        /** Upper bound for an uploaded backup archive. */
        private long importMaxBytes = 4L * 1024 * 1024 * 1024;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isIngestEnabled() {
            return ingestEnabled;
        }

        public void setIngestEnabled(boolean ingestEnabled) {
            this.ingestEnabled = ingestEnabled;
        }

        public boolean isEvalEnabled() {
            return evalEnabled;
        }

        public void setEvalEnabled(boolean evalEnabled) {
            this.evalEnabled = evalEnabled;
        }

        public boolean isEvalWriteEnabled() {
            return evalWriteEnabled;
        }

        public void setEvalWriteEnabled(boolean evalWriteEnabled) {
            this.evalWriteEnabled = evalWriteEnabled;
        }

        public String getUser() {
            return user;
        }

        public void setUser(String user) {
            this.user = user;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getPasswordHash() {
            return passwordHash;
        }

        public void setPasswordHash(String passwordHash) {
            this.passwordHash = passwordHash;
        }

        public long getImportMaxBytes() {
            return importMaxBytes;
        }

        public void setImportMaxBytes(long importMaxBytes) {
            this.importMaxBytes = importMaxBytes;
        }

    }

    public static class Eval {
        private String file = "src/test/resources/eval/questions.yaml";
        private int topK = 10;
        private int snippetTokens = 1000;
        private String mode = "keyword";
        private String outputDir;
        private boolean warmup = true;
        private boolean diagnostics = false;
        /** Optional directory for per-question retrieval captures (W1/W2 diff). */
        private String capture;
        private boolean ignoreProduct = false;
        /**
         * Tune/validate split of the loaded questions: {@code off} (all),
         * {@code tune} or {@code validate}. Questions are assigned by
         * {@code SHA-256(splitSeed + ":" + id)} so the halves stay stable and
         * disjoint across runs.
         */
        private String split = "off";
        private long splitSeed = 42L;
        /**
         * Optional negative probe set. When set, the eval run also measures the
         * answerability gate: false positives on these probes and true positives
         * on the gold questions.
         */
        private String negatives;
        /** Phase 1: sampled queries for the pi estimate (0 disables the mode). */
        private int piSamples = 500;
        private long piSeed = 42L;
        /**
         * Optional fixed query list for {@code pi-sample}: CSV with at least
         * {@code id,query} and an optional {@code mode}. Empty keeps the
         * uniform sample from the query log.
         */
        private String piQueries;
        private String piOut;
        /** Annotated pi-sample CSV for {@code --kb.mode=pi-report}. */
        private String piLabels;
        /**
         * Fixed query list for {@code --kb.mode=passage-eval}: CSV with at least
         * {@code id,query} and an optional {@code mode}. Empty disables the mode.
         */
        private String passageQueries;

        public String getFile() {
            return file;
        }

        public void setFile(String file) {
            this.file = file;
        }

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public int getTopK() {
            return topK;
        }

        public void setTopK(int topK) {
            this.topK = topK;
        }

        public int getSnippetTokens() {
            return snippetTokens;
        }

        public void setSnippetTokens(int snippetTokens) {
            this.snippetTokens = snippetTokens;
        }

        public boolean isDiagnostics() {
            return diagnostics;
        }

        public void setDiagnostics(boolean diagnostics) {
            this.diagnostics = diagnostics;
        }

        public String getCapture() {
            return capture;
        }

        public void setCapture(String capture) {
            this.capture = capture;
        }

        public String getOutputDir() {
            return outputDir;
        }

        public void setOutputDir(String outputDir) {
            this.outputDir = outputDir;
        }

        public boolean isWarmup() {
            return warmup;
        }

        public void setWarmup(boolean warmup) {
            this.warmup = warmup;
        }

        public boolean isIgnoreProduct() {
            return ignoreProduct;
        }

        public int getPiSamples() {
            return piSamples;
        }

        public void setPiSamples(int piSamples) {
            this.piSamples = Math.max(0, piSamples);
        }

        public long getPiSeed() {
            return piSeed;
        }

        public void setPiSeed(long piSeed) {
            this.piSeed = piSeed;
        }

        public String getPiQueries() {
            return piQueries;
        }

        public void setPiQueries(String piQueries) {
            this.piQueries = piQueries;
        }

        public String getPiOut() {
            return piOut;
        }

        public void setPiOut(String piOut) {
            this.piOut = piOut;
        }

        public String getPiLabels() {
            return piLabels;
        }

        public void setPiLabels(String piLabels) {
            this.piLabels = piLabels;
        }

        public String getPassageQueries() {
            return passageQueries;
        }

        public void setPassageQueries(String passageQueries) {
            this.passageQueries = passageQueries;
        }

        public String getNegatives() {
            return negatives;
        }

        public void setNegatives(String negatives) {
            this.negatives = negatives;
        }

        public void setIgnoreProduct(boolean ignoreProduct) {
            this.ignoreProduct = ignoreProduct;
        }

        public String getSplit() {
            return split;
        }

        public void setSplit(String split) {
            this.split = split;
        }

        public long getSplitSeed() {
            return splitSeed;
        }

        public void setSplitSeed(long splitSeed) {
            this.splitSeed = splitSeed;
        }
    }

    /**
     * Parameters of the read-only capacity probe
     * ({@code --kb.mode=load-test}). {@code queries} is the total number of
     * searches across all client threads, distributed round-robin.
     */
    public static class Load {
        private int clients = 8;
        private int queries = 40;
        private String mode = "hybrid";
        private String product;
        private String queryFile;

        public int getClients() {
            return clients;
        }

        public void setClients(int clients) {
            this.clients = Math.max(1, Math.min(64, clients));
        }

        public int getQueries() {
            return queries;
        }

        public void setQueries(int queries) {
            this.queries = Math.max(1, Math.min(100_000, queries));
        }

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public String getProduct() {
            return product;
        }

        public void setProduct(String product) {
            this.product = product;
        }

        public String getQueryFile() {
            return queryFile;
        }

        public void setQueryFile(String queryFile) {
            this.queryFile = queryFile;
        }
    }

    /**
     * Bounds for the read-only {@code preflight}/{@code preview} modes. The
     * service clamps the values, so a bad config file cannot turn a smoke test
     * into a full ingest-sized fetch.
     */
    public static class Preflight {
        private int limit = 5;
        private int previewChunks = 3;

        public int getLimit() {
            return limit;
        }

        public void setLimit(int limit) {
            this.limit = limit;
        }

        public int getPreviewChunks() {
            return previewChunks;
        }

        public void setPreviewChunks(int previewChunks) {
            this.previewChunks = previewChunks;
        }
    }

    /**
     * Read-only text lint shown by {@code --kb.mode=doctor}. It scans the chunk
     * table for parser damage such as column fusion; it never writes.
     */
    /**
     * Optional answer synthesis. {@code provider=none} keeps the tool surface
     * at the deterministic evidence tools; only a configured provider makes
     * {@code kb_answer} available, and the verifier still has the last word.
     */
    public static class Answer {
        private String provider = "none";
        private String model = "";
        private String endpoint = "http://127.0.0.1:11434";
        private int timeoutSeconds = 30;
        private int maxTokens = 800;
        /** Question set for the answer review package ({@code --kb.mode=answer-eval}). */
        private String reviewFile = "eval/questions-answer-review.yaml";
        private int reviewLimit = 50;
        /** Output directory; empty means {@code $KB_HOME/eval/answer-review}. */
        private String reviewDir = "";

        public String getReviewFile() {
            return reviewFile;
        }

        public void setReviewFile(String reviewFile) {
            this.reviewFile = reviewFile;
        }

        public int getReviewLimit() {
            return reviewLimit;
        }

        public void setReviewLimit(int reviewLimit) {
            this.reviewLimit = Math.max(1, Math.min(200, reviewLimit));
        }

        public String getReviewDir() {
            return reviewDir;
        }

        public void setReviewDir(String reviewDir) {
            this.reviewDir = reviewDir;
        }

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = Math.max(1, Math.min(300, timeoutSeconds));
        }

        public int getMaxTokens() {
            return maxTokens;
        }

        public void setMaxTokens(int maxTokens) {
            this.maxTokens = Math.max(64, Math.min(8192, maxTokens));
        }
    }

    /**
     * Hard backpressure for agent fan-out. The permit bounds in-flight plus
     * queued MCP requests; over capacity is rejected with HTTP 429 instead of
     * growing an unbounded executor queue.
     */
    public static class Concurrency {
        private int maxInFlight = 8;
        private int queueCapacity = 32;

        public int getMaxInFlight() {
            return maxInFlight;
        }

        public void setMaxInFlight(int maxInFlight) {
            this.maxInFlight = Math.max(1, Math.min(256, maxInFlight));
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public void setQueueCapacity(int queueCapacity) {
            this.queueCapacity = Math.max(0, Math.min(4096, queueCapacity));
        }

        public int permits() {
            return maxInFlight + queueCapacity;
        }
    }

    public static class Doctor {
        private boolean textLintEnabled = false;
        private int textLintExamples = 3;
        private int textLintMaxChunks = 50_000;

        public boolean isTextLintEnabled() {
            return textLintEnabled;
        }

        public void setTextLintEnabled(boolean textLintEnabled) {
            this.textLintEnabled = textLintEnabled;
        }

        public int getTextLintExamples() {
            return textLintExamples;
        }

        public void setTextLintExamples(int textLintExamples) {
            this.textLintExamples = textLintExamples;
        }

        public int getTextLintMaxChunks() {
            return textLintMaxChunks;
        }

        public void setTextLintMaxChunks(int textLintMaxChunks) {
            this.textLintMaxChunks = textLintMaxChunks;
        }
    }

    /**
     * Read-only health probes. The ANN self-recall probe samples indexed
     * vectors and queries the HNSW graph; sampling is bounded so the shared
     * health view stays cheap.
     */
    public static class Health {
        private int annRecallSamples = 200;
        /**
         * Short-TTL cache for {@link RuntimeStatusService#status(boolean)}.
         * {@code /ready} and actuator health poll status every few seconds; a
         * warm cache avoids repeating Derby counts, corpus hashing and
         * embedding-coverage scans on every probe. 0 disables the cache.
         */
        private long statusCacheTtlMs = 2000;

        public int getAnnRecallSamples() {
            return annRecallSamples;
        }

        public void setAnnRecallSamples(int annRecallSamples) {
            this.annRecallSamples = Math.max(0, annRecallSamples);
        }

        public long getStatusCacheTtlMs() {
            return statusCacheTtlMs;
        }

        public void setStatusCacheTtlMs(long statusCacheTtlMs) {
            this.statusCacheTtlMs = Math.max(0, statusCacheTtlMs);
        }
    }

    public static class Progress {
        private int port = 0;
        private String bind = "127.0.0.1";

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getBind() {
            return bind;
        }

        public void setBind(String bind) {
            this.bind = bind;
        }
    }

    public static class SourceDefinition {
        private SourceKind kind;
        private String name;
        private String baseUri;
        private String licenseTag = "COMPANY_INTERNAL";
        private String configJson;
        private boolean enabled = true;

        public SourceKind getKind() {
            return kind;
        }

        public void setKind(SourceKind kind) {
            this.kind = kind;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getBaseUri() {
            return baseUri;
        }

        public void setBaseUri(String baseUri) {
            this.baseUri = baseUri;
        }

        public String getLicenseTag() {
            return licenseTag;
        }

        public void setLicenseTag(String licenseTag) {
            this.licenseTag = licenseTag;
        }

        public String getConfigJson() {
            return configJson;
        }

        public void setConfigJson(String configJson) {
            this.configJson = configJson;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
    /**
     * One search profile per product. Everything is optional: a product with no
     * profile keeps the global defaults (AND operator, weight 1.0, two chunks
     * per document, no anchors or canonical rules). The profile is matched by
     * the product key, so {@code home-assistant} and its aliases resolve to the
     * same entry.
     */
    public static class ProductProfile {
        private String label;
        /** {@code AND} or {@code OR}; blank inherits the built-in default. */
        private String bm25Operator;
        /** Null inherits {@code kb.search.rrf-bm25-weights} or the global weight. */
        private Double rrfBm25Weight;
        /** Null/0 inherits {@code kb.search.max-chunks-per-doc-by-product}. */
        private Integer maxChunksPerDoc;
        private List<AnchorRule> anchors = new ArrayList<>();
        private List<ProductCanonicalRule> canonicalRules = new ArrayList<>();
        /** Null inherits {@code kb.search.rrf-vector-weight}. */
        private Double rrfVectorWeight;
        /** Null inherits {@code kb.search.table-branch-enabled}. */
        private Boolean tableBranchEnabled;
        /** Null inherits {@code kb.search.table-branch-weight}; 0 disables the branch. */
        private Double tableBranchWeight;
        /** Null inherits {@code kb.search.table-boost}; only applies to this product. */
        private Double tableBoost;
        /** Optional intent gate for the product-specific table boost. */
        private List<String> tableBoostQueryTerms = new ArrayList<>();
        /** Null inherits the IBM heading-token rerank (always on today). */
        private Boolean headingTokenRerank;
        /** Null inherits {@code kb.search.heading-vector-boost}; 0 disables it. */
        private Double headingVectorBoost;
        /** Null inherits {@code kb.search.mmr-lambda}; 1.0 disables diversity. */
        private Double mmrLambda;
        /** Null inherits {@code kb.rerank.enabled}. */
        private Boolean crossEncoderEnabled;
        /** Null inherits {@code kb.rerank.top-n}. */
        private Integer crossEncoderTopN;
        /** Null inherits {@code kb.search.passage-rerank.enabled}. */
        private Boolean passageRerankEnabled;
        /** Null inherits {@code kb.search.doc-authority-boost}. */
        private Double docAuthorityBoost;
        /** Null inherits {@code kb.search.navigation-penalty}. */
        private Double navigationPenalty;
        /** Null inherits {@code kb.search.appendix-penalty}. */
        private Double appendixPenalty;

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public String getBm25Operator() {
            return bm25Operator;
        }

        public void setBm25Operator(String bm25Operator) {
            if (bm25Operator == null || bm25Operator.isBlank()) {
                this.bm25Operator = null;
                return;
            }
            String normalized = bm25Operator.strip().toUpperCase(java.util.Locale.ROOT);
            if (!normalized.equals("AND") && !normalized.equals("OR")) {
                throw new IllegalArgumentException(
                        "kb.products.*.bm25-operator must be AND or OR, got: " + bm25Operator);
            }
            this.bm25Operator = normalized;
        }

        public Double getRrfBm25Weight() {
            return rrfBm25Weight;
        }

        public void setRrfBm25Weight(Double rrfBm25Weight) {
            if (rrfBm25Weight != null && rrfBm25Weight < 0.0) {
                throw new IllegalArgumentException(
                        "kb.products.*.rrf-bm25-weight must be >= 0, got: " + rrfBm25Weight);
            }
            this.rrfBm25Weight = rrfBm25Weight;
        }

        public Integer getMaxChunksPerDoc() {
            return maxChunksPerDoc;
        }

        public void setMaxChunksPerDoc(Integer maxChunksPerDoc) {
            if (maxChunksPerDoc != null && maxChunksPerDoc < 0) {
                throw new IllegalArgumentException(
                        "kb.products.*.max-chunks-per-doc must be >= 0, got: " + maxChunksPerDoc);
            }
            this.maxChunksPerDoc = maxChunksPerDoc;
        }

        public List<AnchorRule> getAnchors() {
            return anchors;
        }

        public void setAnchors(List<AnchorRule> anchors) {
            this.anchors = anchors == null ? new ArrayList<>() : anchors;
        }

        public List<ProductCanonicalRule> getCanonicalRules() {
            return canonicalRules;
        }

        public void setCanonicalRules(List<ProductCanonicalRule> canonicalRules) {
            this.canonicalRules = canonicalRules == null ? new ArrayList<>() : canonicalRules;
        }

        public Double getRrfVectorWeight() {
            return rrfVectorWeight;
        }

        public void setRrfVectorWeight(Double rrfVectorWeight) {
            this.rrfVectorWeight = nonNegative("rrf-vector-weight", rrfVectorWeight);
        }

        public Boolean getTableBranchEnabled() {
            return tableBranchEnabled;
        }

        public void setTableBranchEnabled(Boolean tableBranchEnabled) {
            this.tableBranchEnabled = tableBranchEnabled;
        }

        public Double getTableBranchWeight() {
            return tableBranchWeight;
        }

        public void setTableBranchWeight(Double tableBranchWeight) {
            this.tableBranchWeight = nonNegative("table-branch-weight", tableBranchWeight);
        }

        public Double getTableBoost() {
            return tableBoost;
        }

        public void setTableBoost(Double tableBoost) {
            this.tableBoost = nonNegative("table-boost", tableBoost);
        }

        public List<String> getTableBoostQueryTerms() {
            return tableBoostQueryTerms;
        }

        public void setTableBoostQueryTerms(List<String> tableBoostQueryTerms) {
            this.tableBoostQueryTerms = copyList(tableBoostQueryTerms);
        }

        public Boolean getHeadingTokenRerank() {
            return headingTokenRerank;
        }

        public void setHeadingTokenRerank(Boolean headingTokenRerank) {
            this.headingTokenRerank = headingTokenRerank;
        }

        public Double getHeadingVectorBoost() {
            return headingVectorBoost;
        }

        public void setHeadingVectorBoost(Double headingVectorBoost) {
            this.headingVectorBoost = nonNegative("heading-vector-boost", headingVectorBoost);
        }

        public Double getMmrLambda() {
            return mmrLambda;
        }

        public void setMmrLambda(Double mmrLambda) {
            if (mmrLambda != null && (mmrLambda < 0.0 || mmrLambda > 1.0)) {
                throw new IllegalArgumentException(
                        "kb.products.*.mmr-lambda must be between 0 and 1, got: " + mmrLambda);
            }
            this.mmrLambda = mmrLambda;
        }

        public Boolean getCrossEncoderEnabled() {
            return crossEncoderEnabled;
        }

        public void setCrossEncoderEnabled(Boolean crossEncoderEnabled) {
            this.crossEncoderEnabled = crossEncoderEnabled;
        }

        public Integer getCrossEncoderTopN() {
            return crossEncoderTopN;
        }

        public void setCrossEncoderTopN(Integer crossEncoderTopN) {
            if (crossEncoderTopN != null && (crossEncoderTopN < 1 || crossEncoderTopN > 50)) {
                throw new IllegalArgumentException(
                        "kb.products.*.cross-encoder-top-n must be 1..50, got: "
                                + crossEncoderTopN);
            }
            this.crossEncoderTopN = crossEncoderTopN;
        }

        public Boolean getPassageRerankEnabled() {
            return passageRerankEnabled;
        }

        public void setPassageRerankEnabled(Boolean passageRerankEnabled) {
            this.passageRerankEnabled = passageRerankEnabled;
        }

        public Double getDocAuthorityBoost() {
            return docAuthorityBoost;
        }

        public void setDocAuthorityBoost(Double docAuthorityBoost) {
            this.docAuthorityBoost = nonNegative("doc-authority-boost", docAuthorityBoost);
        }

        public Double getNavigationPenalty() {
            return navigationPenalty;
        }

        public void setNavigationPenalty(Double navigationPenalty) {
            this.navigationPenalty = inUnitInterval("navigation-penalty", navigationPenalty);
        }

        public Double getAppendixPenalty() {
            return appendixPenalty;
        }

        public void setAppendixPenalty(Double appendixPenalty) {
            this.appendixPenalty = inUnitInterval("appendix-penalty", appendixPenalty);
        }

        /** Deep copy so a resolved profile can be merged without touching YAML state. */
        public ProductProfile copy() {
            ProductProfile copy = new ProductProfile();
            copy.label = label;
            copy.bm25Operator = bm25Operator;
            copy.rrfBm25Weight = rrfBm25Weight;
            copy.maxChunksPerDoc = maxChunksPerDoc;
            copy.anchors = new ArrayList<>(anchors);
            copy.canonicalRules = new ArrayList<>(canonicalRules);
            copy.rrfVectorWeight = rrfVectorWeight;
            copy.tableBranchEnabled = tableBranchEnabled;
            copy.tableBranchWeight = tableBranchWeight;
            copy.tableBoost = tableBoost;
            copy.tableBoostQueryTerms = new ArrayList<>(tableBoostQueryTerms);
            copy.headingTokenRerank = headingTokenRerank;
            copy.headingVectorBoost = headingVectorBoost;
            copy.mmrLambda = mmrLambda;
            copy.crossEncoderEnabled = crossEncoderEnabled;
            copy.crossEncoderTopN = crossEncoderTopN;
            copy.passageRerankEnabled = passageRerankEnabled;
            copy.docAuthorityBoost = docAuthorityBoost;
            copy.navigationPenalty = navigationPenalty;
            copy.appendixPenalty = appendixPenalty;
            return copy;
        }

        private static Double nonNegative(String field, Double value) {
            if (value != null && value < 0.0) {
                throw new IllegalArgumentException(
                        "kb.products.*." + field + " must be >= 0, got: " + value);
            }
            return value;
        }

        private static Double inUnitInterval(String field, Double value) {
            if (value != null && (value < 0.0 || value > 1.0)) {
                throw new IllegalArgumentException(
                        "kb.products.*." + field + " must be between 0 and 1, got: " + value);
            }
            return value;
        }

        private static List<String> copyList(List<String> values) {
            return values == null ? new ArrayList<>() : new ArrayList<>(values);
        }
    }

    /**
     * A conditional title/heading boost. Conditions are case-insensitive
     * substrings of the query; {@code when} is a conjunction, {@code whenAny} a
     * disjunction and {@code unless} an exclusion. At least one of
     * {@code when}/{@code whenAny} is required. {@code term} switches from a
     * phrase boost (multi-word) to a single-term boost.
     */
    public static class AnchorRule {
        private List<String> when = new ArrayList<>();
        private List<String> whenAny = new ArrayList<>();
        private List<String> unless = new ArrayList<>();
        private String text;
        private boolean term;
        private float titleBoost;
        private float headingBoost;

        public List<String> getWhen() {
            return when;
        }

        public void setWhen(List<String> when) {
            this.when = when == null ? new ArrayList<>() : when;
        }

        public List<String> getWhenAny() {
            return whenAny;
        }

        public void setWhenAny(List<String> whenAny) {
            this.whenAny = whenAny == null ? new ArrayList<>() : whenAny;
        }

        public List<String> getUnless() {
            return unless;
        }

        public void setUnless(List<String> unless) {
            this.unless = unless == null ? new ArrayList<>() : unless;
        }

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }

        public boolean isTerm() {
            return term;
        }

        public void setTerm(boolean term) {
            this.term = term;
        }

        public float getTitleBoost() {
            return titleBoost;
        }

        public void setTitleBoost(float titleBoost) {
            this.titleBoost = titleBoost;
        }

        public float getHeadingBoost() {
            return headingBoost;
        }

        public void setHeadingBoost(float headingBoost) {
            this.headingBoost = headingBoost;
        }
    }

    /**
     * Product-scoped wording rule: when the conditions match, append
     * {@code append} to the query before BM25 and the embedding run. The
     * append is skipped when the term is already present.
     */
    public static class ProductCanonicalRule {
        private List<String> when = new ArrayList<>();
        private List<String> whenAny = new ArrayList<>();
        private List<String> unless = new ArrayList<>();
        private String append;

        public List<String> getWhen() {
            return when;
        }

        public void setWhen(List<String> when) {
            this.when = when == null ? new ArrayList<>() : when;
        }

        public List<String> getWhenAny() {
            return whenAny;
        }

        public void setWhenAny(List<String> whenAny) {
            this.whenAny = whenAny == null ? new ArrayList<>() : whenAny;
        }

        public List<String> getUnless() {
            return unless;
        }

        public void setUnless(List<String> unless) {
            this.unless = unless == null ? new ArrayList<>() : unless;
        }

        public String getAppend() {
            return append;
        }

        public void setAppend(String append) {
            this.append = append;
        }
    }

}
