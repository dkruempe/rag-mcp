package io.github.dkruempe.kb.index;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.TermQuery;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.search.ProductProfiles;
import io.github.dkruempe.kb.search.ProductScope;

/**
 * Builds the BM25 query. Technical identifiers get an exact-match boost; short
 * technical phrases from the question get a phrase boost on title and heading
 * so a generic prose chunk cannot outrank the exact section; product and
 * language become non-scoring filters. Everything else stays in Lucene's
 * standard query parser so field boosts are visible in one place.
 */
final class LuceneQueryFactory {

    /** SQLCODE/SQLSTATE questions belong to the SQL Reference, not a random manual page. */
    private static final float DB2_SQL_REFERENCE_BOOST = 8.0f;
    private static final float DB2_SQLCODE_BODY_BOOST = 4.0f;
    /**
     * A concrete SQLCODE/SQLSTATE (SQLCODE -803, SQLSTATE 42703) is documented in
     * the dedicated "Db2 for z/OS: Codes" catalog, not in the generic SQL
     * Reference. Its title anchor must beat the SQL Reference boost.
     */
    private static final float DB2_SQL_CODES_TITLE_BOOST = 12.0f;
    private static final float DB2_SQL_CODES_HEADING_BOOST = 10.0f;
    private static final Pattern SQL_MESSAGE_CODE = Pattern.compile(
            "\\bSQL(?:CODE|STATE)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SQL_MESSAGE_CODE_NUMBER = Pattern.compile(
            "\\bSQLCODE\\s*-?\\d+\\b|\\bSQLSTATE\\s+[0-9A-Z]{5}\\b",
            Pattern.CASE_INSENSITIVE);
    private static final float IDENTIFIER_BOOST = 4.0f;
    /**
     * CICS manuals document a command under its own name ("GETMAIN SHARED
     * command"); "EXEC CICS" is the invocation syntax and is not repeated in
     * every section that describes the command.
     */
    private static final Pattern CICS_COMMAND_IDENTIFIER =
            Pattern.compile("^exec\\s+cics\\s+\\S", Pattern.CASE_INSENSITIVE);
    /**
     * Spring Boot configuration questions name a config file or annotation
     * ("application.properties", "@ConfigurationProperties") or ask for
     * "externalized configuration"/"configuration properties"; the HTTP-port
     * question names no key but every Spring Boot port is a configuration
     * property. All of them belong to the "Externalized Configuration"
     * chapter, whose chunks are otherwise beaten by focused how-to pages that
     * repeat the same key once (SQL Databases, testing). The boost is a pure
     * SHOULD anchor on the page title/heading, so it lifts the chapter without
     * excluding semantically related pages.
     */
    private static final float SPRING_CONFIG_TITLE_BOOST = 12.0f;
    private static final float SPRING_CONFIG_HEADING_BOOST = 10.0f;
    private static final Pattern SPRING_CONFIG_SIGNAL = Pattern.compile(
            "application\\.(?:properties|ya?ml)|@?configurationproperties"
                    + "|externalized configuration|configuration properties"
                    + "|\\bserver\\.port\\b|\\b(?:http|server) port\\b",
            Pattern.CASE_INSENSITIVE);

    /** Option after a command, e.g. RETURN IMMEDIATE, in any letter case. */
    private static final Pattern CICS_OPTION_IDENTIFIER =
            Pattern.compile("\\bEXEC\\s+CICS\\s+[A-Z]+\\s+[A-Z]+\\b",
                    Pattern.CASE_INSENSITIVE);
    /**
     * PostgreSQL SQLSTATE codes are five upper-case alphanumerics ({@code 23505},
     * {@code 40P01}). The catalog page is one large table chunk, so BM25 lets
     * prose pages that discuss the code beat the catalog; an exact term boost
     * restores the lookup the question asks for.
     */
    private static final Pattern POSTGRES_SQLSTATE_CODE = Pattern.compile(
            "\\b(?=[0-9A-Z]{5}\\b)(?=[0-9A-Z]*[0-9])[0-9A-Z]{5}\\b");
    private static final float POSTGRES_SQLSTATE_BOOST = 30.0f;
    /**
     * Unscoped questions that name a PostgreSQL-only concept still address the
     * PostgreSQL manuals; product evidence alone leaves them unscoped when the
     * shared SQL vocabulary is ambiguous. Restricting the PostgreSQL anchors to
     * queries that carry one of these documented PostgreSQL signals keeps Db2,
     * CICS and Home Assistant questions from inheriting them.
     */
    private static final Pattern POSTGRES_UNSCOPED_SIGNAL = Pattern.compile(
            "(?i:\\bpg_[a-z0-9_]+\\b|\\blog_statement\\b|\\bautovacuum\\w*\\b|\\bmvcc\\b"
                    + "|\\bdeadlock_detected\\b|\\bsqlstate\\s+[0-9a-z]{5}\\b)"
                    + "|\\bEXPLAIN\\b");
    /**
     * Bare Boolean keywords the query parser would otherwise interpret as
     * operators. {@link QueryParser#escape(String)} cannot neutralise them
     * because they contain no special character, so {@code job OR AND NOT}
     * reaches the parser as broken syntax. Only user text is escaped; the
     * clauses, phrases and identifiers this factory builds are never parsed.
     */
    private static final Pattern BOOLEAN_KEYWORD = Pattern.compile(
            "(?<![\\p{L}\\p{N}_])(AND|OR|NOT|TO)(?![\\p{L}\\p{N}_])",
            Pattern.CASE_INSENSITIVE);
    /**
     * A run of two {@code AND}/{@code OR} keywords (or a dangling one at either
     * end) has no literal reading: it is broken Boolean syntax, not a question.
     * {@code "or not"} and {@code "and not"} stay valid English and are only
     * escaped, never rejected.
     */
    private static final Pattern MALFORMED_BOOLEAN = Pattern.compile(
            "\\b(?:AND|OR)\\b\\s+\\b(?:AND|OR)\\b|^\\s*(?:AND|OR)\\b|\\b(?:AND|OR)\\s*$");

    private final Analyzer analyzer;
    private final KbProperties properties;
    private final KbProperties.Search config;
    private final boolean identifierBoost;
    private final io.github.dkruempe.kb.search.EffectiveProductProfile effectiveProfile;

    LuceneQueryFactory(Analyzer analyzer, KbProperties properties) {
        this(analyzer, properties, null);
    }

    LuceneQueryFactory(Analyzer analyzer, KbProperties properties,
            io.github.dkruempe.kb.search.EffectiveProductProfile effectiveProfile) {
        this.analyzer = analyzer;
        this.properties = properties;
        this.config = properties.getSearch();
        this.identifierBoost = config.isIdentifierBoost();
        this.effectiveProfile = effectiveProfile;
    }

    io.github.dkruempe.kb.search.EffectiveProductProfile effectiveProfile() {
        return effectiveProfile;
    }

    Query build(SearchRequest request, QueryParser.Operator operator) throws IOException {
        return build(request, operator, true);
    }

    /** Table-only filter; the product/language filter is already inside build(). */
    Query tableFilterOnly() {
        return new TermQuery(new Term(LuceneFields.CHUNK_KIND, "table"));
    }

    /**
     * Table branch: the full BM25 query without the identifier MUST, restricted
     * to {@code chunk_kind=table}. OR is deliberate: a table chunk rarely
     * contains every query token, and the branch must not be empty for natural
     * questions. All product/phrase boosts from {@link #build} are preserved.
     */
    Query tableBranch(SearchRequest request) throws IOException {
        Query built = build(request, QueryParser.Operator.OR, false);
        BooleanQuery.Builder branch = new BooleanQuery.Builder();
        branch.add(built, BooleanClause.Occur.MUST);
        branch.add(tableFilterOnly(), BooleanClause.Occur.FILTER);
        return branch.build();
    }

    /**
     * @param allowIdentifiers when {@code false}, skip the exact identifier
     *                         restriction. Used as a one-shot fallback when the
     *                         indexed corpus has no posting for an identifier
     *                         the question mentions (otherwise BM25 is empty).
     */
    Query build(SearchRequest request, QueryParser.Operator operator, boolean allowIdentifiers)
            throws IOException {
        // A SQLSTATE lookup is a code query: the table chunk may not repeat the
        // word "SQLSTATE", so requiring every term would hide the catalog.
        QueryParser.Operator effectiveOperator = operator;
        if (isPostgres(request.product())
                && POSTGRES_SQLSTATE_CODE.matcher(request.query()).find()) {
            effectiveOperator = QueryParser.Operator.OR;
        }
        // The identifier MUST is tuned for IBM identifiers (SQLCODE 803, DFH...).
        // A PostgreSQL "SQLSTATE 23505" would require a posting that the catalog
        // table cannot have, hiding the very page the question asks for.
        Set<String> identifiers = identifierBoost && allowIdentifiers
                && !isPostgres(request.product())
                ? IdentifierExtractor.extractQuery(request.query())
                : Set.of();
        // Natural-language questions benefit from section headings; identifier
        // queries are already anchored by the exact-match field and must not be
        // drowned out by long heading paths.
        float headingBoost = identifiers.isEmpty()
                ? config.getHeadingBoost()
                : config.getIdentifierHeadingBoost();
        Map<String, Float> boosts = Map.of(
                LuceneFields.TITLE, config.getTitleBoost(),
                LuceneFields.HEADING_PATH, headingBoost,
                LuceneFields.BODY, config.getBodyBoost(),
                LuceneFields.BODY_STEMMED, config.getBodyStemmedBoost());
        MultiFieldQueryParser parser = new MultiFieldQueryParser(
                new String[] {LuceneFields.TITLE, LuceneFields.HEADING_PATH, LuceneFields.BODY,
                        LuceneFields.BODY_STEMMED},
                analyzer, boosts);
        parser.setDefaultOperator(effectiveOperator);

        Query parsed;
        try {
            if (MALFORMED_BOOLEAN.matcher(request.query()).find()) {
                throw new ParseException("malformed Boolean operator sequence");
            }
            parsed = parser.parse(escapeUserQuery(request.query()));
        } catch (ParseException e) {
            throw new IOException("Cannot parse query: " + request.query(), e);
        }

        BooleanQuery.Builder query = new BooleanQuery.Builder();
        query.add(parsed, BooleanClause.Occur.MUST);

        // SQLCODE/SQLSTATE are documented in the SQL Reference. A question about
        // one of them should not rank a different Db2 manual by accident; both
        // clauses are SHOULD so they only lift, never filter. A concrete code
        // (SQLCODE -803) is different: the dedicated "Codes" catalog is the
        // authoritative document, so it gets the title anchor instead.
        if (isDb2(request.product()) && SQL_MESSAGE_CODE.matcher(request.query()).find()) {
            if (SQL_MESSAGE_CODE_NUMBER.matcher(request.query()).find()) {
                Term codes = analyzedTerm(LuceneFields.TITLE, "codes");
                if (codes != null) {
                    query.add(new BoostQuery(new TermQuery(codes),
                            DB2_SQL_CODES_TITLE_BOOST), BooleanClause.Occur.SHOULD);
                }
                addPhrase(query, LuceneFields.HEADING_PATH, "sql codes",
                        DB2_SQL_CODES_HEADING_BOOST);
            } else {
                addPhrase(query, LuceneFields.TITLE, "sql reference", DB2_SQL_REFERENCE_BOOST);
            }
            Term sqlcode = analyzedTerm(LuceneFields.BODY, "sqlcode");
            if (sqlcode != null) {
                query.add(new BoostQuery(new TermQuery(sqlcode), DB2_SQLCODE_BODY_BOOST),
                        BooleanClause.Occur.SHOULD);
            }
        }

        // Phrases are pure boosts: they never exclude a document that the parsed
        // query matches, they only lift chunks that repeat the exact wording.
        // Target long, flat IBM PDFs; short Spring pages keep AND precision.
        if (isIbmProduct(request.product())) {
            for (String phrase : phrases(request)) {
                addPhrase(query, LuceneFields.HEADING_PATH, phrase, config.getPhraseHeadingBoost());
                addPhrase(query, LuceneFields.TITLE, phrase, config.getPhraseTitleBoost());
                addPhrase(query, LuceneFields.BODY, phrase, config.getPhraseBodyBoost());
            }
        }
        if (isPostgres(request.product())
                || (request.product() == null && unscopedPostgresqlQuery(request.query()))) {
            addPostgresCodeBoosts(query, request);
        }
        if (isCics(request.product())) {
            addCicsCommandBoosts(query, request);
        }
        if (isCobol(request.product())) {
            addCobolStatementBoosts(query, request);
        }
        if (isDb2(request.product())) {
            addDb2ReferenceBoosts(query, request);
        }
        if (isSpringBatch(request.product())) {
            addSpringBatchBoosts(query, request);
        }
        if (isSpringBoot(request.product())) {
            addSpringBootBoosts(query, request);
        }
        if (isZos(request.product())) {
            addZosTermBoosts(query, request);
        }
        if (isGradle(request.product())) {
            addGradleBoosts(query, request);
        }
        if (isKubernetes(request.product())) {
            addKubernetesBoosts(query, request);
        }
        if (isHomeAssistant(request.product())) {
            addHomeAssistantBoosts(query, request);
        }
        if (isJunit(request.product())) {
            addJunitBoosts(query, request);
        }
        if (isTypescript(request.product())) {
            addTypescriptBoosts(query, request);
        }
        applyConfiguredAnchors(query, request);

        if (identifierBoost) {
            addIdentifierClauses(query, identifiers, request.query());
        }
        Query filter = filter(request);
        if (filter != null) {
            query.add(filter, BooleanClause.Occur.FILTER);
        }
        return query.build();
    }

    /**
     * Escapes the user's text only: Lucene meta characters plus bare Boolean
     * keywords. Identifiers such as {@code -803}, {@code server.port} or
     * {@code EXEC CICS LINK} keep their exact form because the escape characters
     * are consumed by the parser before analysis; the identifier extraction that
     * drives the exact-match clause works on the raw request, not on this text.
     */
    static String escapeUserQuery(String query) {
        return BOOLEAN_KEYWORD.matcher(QueryParser.escape(query)).replaceAll("\\\\$1");
    }

    /**
     * SQLCODE/SQLSTATE-style identifiers are exact corpus terms, so they stay a
     * hard restriction: a question about one must not be answered by prose that
     * never mentions it. CICS command identifiers are different: the manuals
     * document the command by name and rarely repeat the "EXEC CICS" prefix, so
     * requiring the full identifier would drop the canonical section. They stay
     * a strong SHOULD boost, which lifts chunks that do spell out the invocation
     * without excluding the section that names only the command.
     */
    private static void addIdentifierClauses(BooleanQuery.Builder query, Set<String> identifiers,
            String queryText) {
        boolean softCics = CICS_OPTION_IDENTIFIER.matcher(queryText == null ? "" : queryText).find();
        List<String> exact = new ArrayList<>();
        List<String> cicsCommands = new ArrayList<>();
        for (String identifier : identifiers) {
            if (softCics && isCicsCommandIdentifier(identifier)) {
                cicsCommands.add(identifier);
            } else {
                exact.add(identifier);
            }
        }
        if (!exact.isEmpty()) {
            query.add(identifierQuery(exact), BooleanClause.Occur.MUST);
        }
        if (!cicsCommands.isEmpty()) {
            query.add(identifierQuery(cicsCommands), BooleanClause.Occur.SHOULD);
        }
    }

    private static Query identifierQuery(List<String> identifiers) {
        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        for (String identifier : identifiers) {
            builder.add(new BoostQuery(
                    new TermQuery(new Term(LuceneFields.IDENTIFIERS, identifier)),
                    IDENTIFIER_BOOST), BooleanClause.Occur.SHOULD);
        }
        builder.setMinimumNumberShouldMatch(1);
        return builder.build();
    }

    private static boolean isCicsCommandIdentifier(String identifier) {
        return CICS_COMMAND_IDENTIFIER.matcher(identifier).find();
    }

    /**
     * Exact identifiers that are safe to use as a hard filter in vector search.
     * The classification matches BM25: CICS command identifiers are only
     * evidence that the question is about a command, not that every relevant
     * section repeats the "EXEC CICS" invocation.
     */
    private static List<String> exactIdentifiers(Set<String> identifiers, boolean softCics) {
        List<String> exact = new ArrayList<>();
        for (String identifier : identifiers) {
            if (!softCics || !isCicsCommandIdentifier(identifier)) {
                exact.add(identifier);
            }
        }
        return exact;
    }

    /** Technical phrases derived from the question, in query order. */
    List<String> phrases(SearchRequest request) {
        return TechnicalPhraseExtractor.extract(request.query());
    }

    /**
     * True for an unscoped query that carries a PostgreSQL-only signal and
     * names no other product. Used to make the PostgreSQL anchors available
     * without auto-scoping the whole request.
     */
    private static boolean unscopedPostgresqlQuery(String query) {
        if (query == null || query.isBlank()
                || !POSTGRES_UNSCOPED_SIGNAL.matcher(query).find()) {
            return false;
        }
        for (String detected : ProductScope.detectProducts(query)) {
            if (!"postgresql".equals(detected)) {
                return false;
            }
        }
        return true;
    }

    private void addPostgresCodeBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        Matcher matcher = POSTGRES_SQLSTATE_CODE.matcher(request.query());
        boolean sqlstate = false;
        while (matcher.find()) {
            sqlstate = true;
            Term term = analyzedTerm(LuceneFields.BODY, matcher.group());
            if (term != null) {
                query.add(new BoostQuery(new TermQuery(term), POSTGRES_SQLSTATE_BOOST),
                        BooleanClause.Occur.SHOULD);
            }
        }
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        if (sqlstate || lower.contains("error code")) {
            // The appendix title is "Appendix A. PostgreSQL Error Codes"; the
            // Error Handling chapter otherwise wins the phrase match.
            addPhrase(query, LuceneFields.TITLE, "error codes", 60.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "error codes", 24.0f);
        }
        if (lower.contains("explain") || lower.contains("execution plan")) {
            addTermBoost(query, LuceneFields.TITLE, "EXPLAIN", 60.0f);
            addTermBoost(query, LuceneFields.HEADING_PATH, "EXPLAIN", 24.0f);
        }
        if (lower.contains("autovacuum")) {
            addTermBoost(query, LuceneFields.TITLE, "vacuuming", 16.0f);
        }
        if (lower.contains("mvcc")) {
            addTermBoost(query, LuceneFields.HEADING_PATH, "introduction", 24.0f);
        }
        if (lower.contains("disk size") || lower.contains("relation size")) {
            addTermBoost(query, LuceneFields.BODY, "pg_total_relation_size", 40.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "system administration functions", 12.0f);
        }
        if (lower.contains("log") && (lower.contains("statement") || lower.contains("sql"))) {
            addTermBoost(query, LuceneFields.TITLE, "logging", 16.0f);
        }
    }

    /**
     * JUnit has two pages titled "Conditional Test Execution" (the user guide
     * and the extension model); the user guide is the answer page. The other
     * anchors name the guide chapter that the question is really about.
     */
    private void addJunitBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        if (lower.contains("assertion")) {
            addTermBoost(query, LuceneFields.TITLE, "assertions", 20.0f);
        }
        if (lower.contains("lifecycle") || lower.contains("instance")) {
            addPhrase(query, LuceneFields.TITLE, "test instance lifecycle", 40.0f);
        }
        if (lower.contains("operating system")) {
            addPhrase(query, LuceneFields.TITLE, "conditional test execution", 40.0f);
            addPhrase(query, LuceneFields.HEADING_PATH,
                    "operating system and architecture conditions", 40.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "writing tests", 24.0f);
        }
        if (lower.contains("tag")) {
            addPhrase(query, LuceneFields.TITLE, "tagging and filtering", 20.0f);
        }
        if (lower.contains("extension") || lower.contains("intercept")) {
            addPhrase(query, LuceneFields.TITLE, "intercepting invocations", 20.0f);
        }
    }

    private void addTypescriptBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        if (lower.contains("error message") || lower.contains("compiler error")) {
            addPhrase(query, LuceneFields.TITLE, "understanding errors", 20.0f);
        }
        if (lower.contains("enum")) {
            addTermBoost(query, LuceneFields.TITLE, "enums", 40.0f);
        }
        if (lower.contains("generic")) {
            addPhrase(query, LuceneFields.TITLE, "more on functions", 16.0f);
        }
        if (lower.contains("migrat") && lower.contains("javascript")) {
            addPhrase(query, LuceneFields.TITLE,
                    "typescript for javascript programmers", 20.0f);
        }
    }

    private static boolean isJunit(String product) {
        return ProductScope.appliesToScope("junit", product);
    }

    private static boolean isTypescript(String product) {
        return ProductScope.appliesToScope("typescript", product);
    }

    static boolean isPostgres(String product) {
        return ProductScope.appliesToScope("postgresql", product);
    }

    static boolean isIbmProduct(String product) {
        if (product == null) {
            return false;
        }
        return switch (product.strip().toLowerCase(Locale.ROOT)) {
            case "db2", "db2-luw", "db2-zos", "cics", "cobol", "zos", "hlasm" -> true;
            default -> false;
        };
    }

    private static boolean isDb2(String product) {
        return ProductScope.isDb2(product);
    }

    private static boolean isCics(String product) {
        return product != null && "cics".equals(product.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean isCobol(String product) {
        return product != null && "cobol".equals(product.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean isZos(String product) {
        return product != null && "zos".equals(product.strip().toLowerCase(Locale.ROOT));
    }

    static boolean isSpringBatch(String product) {
        return product != null
                && "spring-batch".equals(product.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean isSpringBoot(String product) {
        return product != null
                && "spring-boot".equals(product.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * Spring Boot configuration questions ("application.properties",
     * "server.port", "@ConfigurationProperties") are answered by the
     * "Externalized Configuration" chapter, not by the focused page that
     * happens to repeat the key once. Anchor the chapter title and heading;
     * unrelated Spring Boot questions keep their ranking.
     */
    private void addSpringBootBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        if (!SPRING_CONFIG_SIGNAL.matcher(request.query()).find()) {
            return;
        }
        addPhrase(query, LuceneFields.TITLE, "externalized configuration",
                SPRING_CONFIG_TITLE_BOOST);
        addPhrase(query, LuceneFields.HEADING_PATH, "externalized configuration",
                SPRING_CONFIG_HEADING_BOOST);
    }

    /**
     * Spring Batch concepts collide with generic prose ("custom", "partition",
     * "late binding"). Anchor the canonical headings so the specific page wins
     * without excluding semantically related chapters.
     */
    private void addSpringBatchBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        if (lower.contains("chunk-oriented") || lower.contains("chunk oriented")
                || lower.contains("chunk processing")) {
            addPhrase(query, LuceneFields.TITLE, "chunk oriented processing", 12.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "chunk oriented processing", 12.0f);
        }
        if (lower.contains("commit interval")) {
            addPhrase(query, LuceneFields.TITLE, "commit interval", 10.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "commit interval", 10.0f);
        }
        if (lower.contains("executioncontext") || lower.contains("execution context")) {
            addTermBoost(query, LuceneFields.HEADING_PATH, "ExecutionContext", 10.0f);
        }
        if (lower.contains("skip listener") || lower.contains("skipped items")) {
            addTermBoost(query, LuceneFields.HEADING_PATH, "SkipListener", 12.0f);
        }
        if (lower.contains("jobparametersincrementer")
                || lower.contains("increment jobparameters")) {
            addTermBoost(query, LuceneFields.HEADING_PATH, "JobParametersIncrementer", 12.0f);
        }
        if (lower.contains("tasklet")) {
            addTermBoost(query, LuceneFields.TITLE, "TaskletStep", 8.0f);
            addTermBoost(query, LuceneFields.BODY, "tasklet", 3.0f);
        }
        if (lower.contains("step scope") || lower.contains("stepscope")) {
            addPhrase(query, LuceneFields.HEADING_PATH, "step scope", 12.0f);
        }
        if (lower.contains("partition")) {
            addPhrase(query, LuceneFields.HEADING_PATH, "partitioning", 10.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "partition handler", 8.0f);
        }
        if (lower.contains("multi-thread") || lower.contains("multithread")
                || lower.contains("multiple threads")) {
            addPhrase(query, LuceneFields.HEADING_PATH, "multi threaded step", 12.0f);
        }
    }

    private void anchorProductGuide(BooleanQuery.Builder query, String title)
            throws IOException {
        addPhrase(query, LuceneFields.TITLE, title, 40.0f);
        addPhrase(query, LuceneFields.HEADING_PATH, title, 24.0f);
    }

    /**
     * Gradle's user guide is organized as landing pages plus
     * "basics/intermediate/advanced" detail pages; the landing page or a
     * neighbouring guide usually outranks the page that actually explains the
     * topic. Title/heading anchors lift the detail page that answers the
     * question, product-scoped so no other corpus changes.
     */
    private void addGradleBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        if (lower.contains("lifecycle") || lower.contains("phases")) {
            anchorProductGuide(query, "build lifecycle");
        }
        if (lower.contains("task")) {
            anchorProductGuide(query, "creating and registering tasks");
        }
        if (lower.contains("dependenc")) {
            anchorProductGuide(query, "declaring dependencies");
        }
        if (lower.contains("test")) {
            anchorProductGuide(query, "testing in java");
        }
        if (lower.contains("multi") || lower.contains("subproject")) {
            anchorProductGuide(query, "structuring multi-project builds");
        }
        if (lower.contains("plugin")) {
            anchorProductGuide(query, "working with plugins");
        }
        if (lower.contains("build cache")) {
            anchorProductGuide(query, "build cache");
        }
    }

    /**
     * Kubernetes concept questions ask for the overview page ("What is a
     * Pod?"), but the more detailed child pages win on term density. The term
     * anchors lift the overview title without touching other products.
     */
    private void addKubernetesBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        // The glossary filter drops German function words before this point, so
        // "Was ist ein Pod in Kubernetes?" arrives as "Pod Kubernetes"; a query
        // whose whole content is pod + kubernetes is a definition question.
        if (lower.contains("what is a pod") || lower.contains("what is pod")
                || lower.strip().matches("pods? kubernetes\\??|kubernetes pods?\\??")) {
            addTermBoost(query, LuceneFields.TITLE, "pods", 120.0f);
            addTermBoost(query, LuceneFields.HEADING_PATH, "pods", 20.0f);
        }
        if (lower.contains("configmap")) {
            addTermBoost(query, LuceneFields.TITLE, "configmap", 60.0f);
        }
    }

    /**
     * Home Assistant's docs are one page per integration, action, trigger or
     * dashboard card. The overview page for a concept ("mqtt", "hue",
     * "Turn on light") is short and loses to the many example pages that repeat
     * the query words, so a title anchor names the canonical page. The BM25
     * operator is OR for this product, which also lets the anchor bring the
     * page into the candidate pool.
     */
    private void addHomeAssistantBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        if (lower.contains("mqtt")) {
            addTermBoost(query, LuceneFields.TITLE, "mqtt", 12.0f);
        }
        if (lower.contains("mqtt") && lower.contains("broker")) {
            addPhrase(query, LuceneFields.HEADING_PATH, "setting up a broker", 40.0f);
        }
        if (lower.contains("hue")) {
            addTermBoost(query, LuceneFields.TITLE, "hue", 12.0f);
        }
        if (lower.contains("choose")) {
            addTermBoost(query, LuceneFields.TITLE, "choose", 16.0f);
        }
        if (lower.contains("energy")) {
            addTermBoost(query, LuceneFields.TITLE, "energy", 10.0f);
        }
        if (lower.contains("brightness") && lower.contains("light")) {
            addPhrase(query, LuceneFields.TITLE, "turn on light", 20.0f);
            // The option list lives under a generic "Options in YAML" heading,
            // repeated across actions; the title anchor keeps it on this page.
            addPhrase(query, LuceneFields.HEADING_PATH, "options in yaml", 40.0f);
        }
        if (lower.contains("trigger") && (lower.contains("target") || lower.contains("watch"))) {
            addPhrase(query, LuceneFields.TITLE, "state changed", 20.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "targets of the trigger", 40.0f);
        }
        if (lower.contains("entity") && (lower.contains("dashboard") || lower.contains("card"))) {
            addPhrase(query, LuceneFields.TITLE, "entities card", 20.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "options for entities", 40.0f);
        }
        if (lower.contains("automation") && lower.contains("part")) {
            addPhrase(query, LuceneFields.TITLE, "understanding automations", 24.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "parts of an automation", 40.0f);
        }
        if (lower.contains("automation") && (lower.contains("start") || lower.contains("begin"))) {
            addPhrase(query, LuceneFields.TITLE, "automating home assistant", 24.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "getting started", 12.0f);
        }
        if (lower.contains("template") && lower.contains("state")) {
            addPhrase(query, LuceneFields.TITLE, "get entity state", 20.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "states are always strings", 40.0f);
        }
        if (lower.contains("example")) {
            addPhrase(query, LuceneFields.HEADING_PATH, "yaml example", 30.0f);
        }
    }

    private static boolean isHomeAssistant(String product) {
        return ProductScope.appliesToScope("home-assistant", product);
    }

    private static boolean isGradle(String product) {
        return ProductScope.appliesToScope("gradle", product);
    }

    private static boolean isKubernetes(String product) {
        return ProductScope.appliesToScope("kubernetes", product);
    }

    /**
     * Applies {@code kb.products.<name>.anchors}. The rules are the
     * configuration counterpart of the built-in product methods: conditions are
     * case-insensitive substrings, boosts are phrases unless {@code term} is
     * set. A product without a profile is untouched.
     */
    private void applyConfiguredAnchors(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        KbProperties.ProductProfile profile = effectiveProfile == null
                ? ProductProfiles.find(properties, request.product())
                : effectiveProfile.profile();
        if (profile == null || profile.getAnchors().isEmpty()) {
            return;
        }
        for (KbProperties.AnchorRule rule : profile.getAnchors()) {
            if (!ProductProfiles.matches(rule.getWhen(), rule.getWhenAny(), rule.getUnless(),
                    request.query())) {
                continue;
            }
            String text = rule.getText();
            if (text == null || text.isBlank()) {
                continue;
            }
            // A single-word anchor is a term, not a phrase: Lucene's phrase
            // builder needs at least two tokens and would silently drop it.
            boolean term = rule.isTerm() || text.strip().indexOf(' ') < 0;
            float titleBoost = ProductProfiles.titleBoost(rule);
            if (titleBoost > 0.0f) {
                if (term) {
                    addTermBoost(query, LuceneFields.TITLE, text, titleBoost);
                } else {
                    addPhrase(query, LuceneFields.TITLE, text, titleBoost);
                }
            }
            if (rule.getHeadingBoost() > 0.0f) {
                if (term) {
                    addTermBoost(query, LuceneFields.HEADING_PATH, text, rule.getHeadingBoost());
                } else {
                    addPhrase(query, LuceneFields.HEADING_PATH, text, rule.getHeadingBoost());
                }
            }
        }
    }

    private void addTermBoost(BooleanQuery.Builder query, String field, String text, float boost)
            throws IOException {
        Term term = analyzedTerm(field, text);
        if (term != null) {
            query.add(new BoostQuery(new TermQuery(term), boost), BooleanClause.Occur.SHOULD);
        }
    }

    /**
     * z/OS questions often name the exact facility ("automount facility",
     * "link pack area", "access ACL"). The manual sections use the same words as
     * their headings, so an explicit heading-phrase boost anchors the right
     * chapter across the many z/OS volumes.
     */
    private void addZosTermBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        for (String phrase : Set.of("automount facility", "access acl", "link pack area",
                "data set encryption", "sysplex=filesys", "smf record", "racf")) {
            if (lower.contains(phrase)) {
                addPhrase(query, LuceneFields.HEADING_PATH, phrase, 20.0f);
                addPhrase(query, LuceneFields.BODY, phrase, 5.0f);
            }
        }
    }

    /**
     * Db2 statements live in the SQL Reference, CLP commands in the Command
     * Reference. The naming is explicit in the manuals, so a query that names a
     * statement/command can be anchored to the right manual before ranking.
     */
    private void addDb2ReferenceBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        String lower = " " + request.query().toLowerCase(Locale.ROOT) + " ";
        Set<String> sqlStatements = Set.of(
                "lock table", "merge", "rename", "explain", "truncate", "savepoint",
                "listagg", "grant", "revoke", "alter table", "create table");
        boolean statement = false;
        for (String term : sqlStatements) {
            if (lower.contains(term)) {
                addPhrase(query, LuceneFields.HEADING_PATH, term, 10.0f);
                statement = true;
            }
        }
        if (statement) {
            addPhrase(query, LuceneFields.TITLE, "sql reference", 8.0f);
        }
        Set<String> commands = Set.of(
                "restore database", "rollforward", "roll forward", "reorg", "runstats",
                "export", "import");
        boolean command = false;
        for (String term : commands) {
            if (lower.contains(term)) {
                addPhrase(query, LuceneFields.HEADING_PATH, term, 10.0f);
                command = true;
            }
        }
        // The manual spells the command ROLLFORWARD DATABASE; questions often
        // write "roll forward". The title boost is the reliable anchor because
        // the heading phrase would not match the joined term.
        if (lower.contains("roll forward") || lower.contains("rollforward")) {
            addPhrase(query, LuceneFields.HEADING_PATH, "rollforward database", 10.0f);
            command = true;
        }
        if (command) {
            addPhrase(query, LuceneFields.TITLE, "command reference", 8.0f);
        }
        if (lower.contains("hadr") || lower.contains("high availability disaster recovery")) {
            addPhrase(query, LuceneFields.TITLE,
                    "data recovery and high availability", 16.0f);
            addPhrase(query, LuceneFields.HEADING_PATH,
                    "high availability disaster recovery", 16.0f);
        }
        if (lower.contains("pl/sql") && lower.contains("cursor")) {
            addPhrase(query, LuceneFields.TITLE, "sql procedural languages", 8.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "opening a cursor", 16.0f);
        }
    }

    /**
     * COBOL statement names (INITIALIZE, EVALUATE, UNSTRING, ...) are the
     * section titles in the Language Reference. A question that names one must
     * not be answered by the Programming Guide chapter that happens to discuss
     * the same verb. The boost targets "<verb> statement" headings first.
     */
    private void addCobolStatementBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        Set<String> statements = Set.of(
                "accept", "add", "alter", "call", "cancel", "close", "compute", "continue",
                "delete", "display", "divide", "evaluate", "exit", "goback", "initialize",
                "inspect", "invoke", "merge", "move", "multiply", "open", "perform", "read",
                "release", "return", "rewrite", "search", "set", "sort", "start", "stop",
                "string", "subtract", "unstring", "write", "json", "xml");
        Set<String> mentioned = new java.util.LinkedHashSet<>();
        for (String token : request.query().split("\\s+")) {
            String normalized = token.replaceAll("[^A-Za-z-]", "").toLowerCase(Locale.ROOT);
            if (statements.contains(normalized)) {
                mentioned.add(normalized);
            }
        }
        for (String statement : mentioned) {
            addPhrase(query, LuceneFields.HEADING_PATH, statement + " statement", 10.0f);
            addPhrase(query, LuceneFields.TITLE, statement + " statement", 4.0f);
        }
        if (!mentioned.isEmpty()) {
            // Statement syntax and rules live in the Language Reference; the
            // Programming Guide discusses the same verbs but is not the
            // canonical section for "INITIALIZE statement".
            addPhrase(query, LuceneFields.TITLE, "language reference", 8.0f);
        }
    }

    /**
     * CICS commands are the strongest section signal in CICS manuals. A query
     * that asks about RETURN/LINK/... must not be answered by a generic
     * "Program control" section from another manual.
     */
    private void addCicsCommandBoosts(BooleanQuery.Builder query, SearchRequest request)
            throws IOException {
        Set<String> commands = Set.of(
                "return", "link", "xctl", "start", "handle", "abend", "syncpoint");
        String lower = request.query().toLowerCase(Locale.ROOT);
        if (lower.contains("define") && lower.contains("file")) {
            addPhrase(query, LuceneFields.TITLE, "resource reference", 8.0f);
            addPhrase(query, LuceneFields.HEADING_PATH, "file resources", 16.0f);
        }
        for (String command : commands) {
            if (!lower.matches(".*\\b" + command + "\\b.*")) {
                continue;
            }
            Term heading = analyzedTerm(LuceneFields.HEADING_PATH, command);
            if (heading != null) {
                query.add(new BoostQuery(new TermQuery(heading), 10.0f), BooleanClause.Occur.SHOULD);
            }
            Term body = analyzedTerm(LuceneFields.BODY, command);
            if (body != null) {
                query.add(new BoostQuery(new TermQuery(body), 3.0f), BooleanClause.Occur.SHOULD);
            }
        }
    }

    /** First token the field analyzer produces; the indexed form of a term. */
    private Term analyzedTerm(String field, String text) throws IOException {
        String analyzed = null;
        try (TokenStream stream = analyzer.tokenStream(field, text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            if (stream.incrementToken() && term.length() > 0) {
                analyzed = term.toString();
            }
            stream.end();
        }
        return analyzed == null ? null : new Term(field, analyzed);
    }

    private void addPhrase(BooleanQuery.Builder query, String field, String phrase, float boost)
            throws IOException {
        PhraseQuery phraseQuery = phraseQuery(field, phrase);
        if (phraseQuery != null) {
            query.add(new BoostQuery(phraseQuery, boost), BooleanClause.Occur.SHOULD);
        }
    }

    /**
     * Builds a phrase with the field's own analyzer so tokens always match the
     * indexed form (lowercase, ASCII folding, stemming for body_stemmed).
     */
    private PhraseQuery phraseQuery(String field, String phrase) throws IOException {
        List<Term> terms = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream(field, phrase)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                if (term.length() > 0) {
                    terms.add(new Term(field, term.toString()));
                }
            }
            stream.end();
        }
        if (terms.size() < 2) {
            return null;
        }
        PhraseQuery.Builder builder = new PhraseQuery.Builder();
        for (int position = 0; position < terms.size(); position++) {
            builder.add(terms.get(position), position);
        }
        return builder.build();
    }

    /**
     * Vector candidates must obey the same identifier restriction as BM25:
     * a question about "SQLCODE -803" should not surface semantically similar
     * prose that never mentions the code. CICS command identifiers are excluded
     * from the filter for the same reason they are only a boost in BM25.
     * Returns {@code null} when the query has no identifier or no filters at
     * all.
     */
    Query vectorFilter(SearchRequest request, Set<String> identifiers) {
        BooleanQuery.Builder filter = new BooleanQuery.Builder();
        boolean present = false;
        boolean softCics = CICS_OPTION_IDENTIFIER.matcher(
                request.query() == null ? "" : request.query()).find();
        List<String> exact = exactIdentifiers(identifiers, softCics);
        if (!exact.isEmpty()) {
            BooleanQuery.Builder anyIdentifier = new BooleanQuery.Builder();
            for (String identifier : exact) {
                anyIdentifier.add(new TermQuery(
                        new Term(LuceneFields.IDENTIFIERS, identifier)),
                        BooleanClause.Occur.SHOULD);
            }
            anyIdentifier.setMinimumNumberShouldMatch(1);
            filter.add(anyIdentifier.build(), BooleanClause.Occur.FILTER);
            present = true;
        }
        Query fieldFilter = filter(request);
        if (fieldFilter != null) {
            filter.add(fieldFilter, BooleanClause.Occur.FILTER);
            present = true;
        }
        return present ? filter.build() : null;
    }

    /** Product/version/language/license filters shared by BM25 and vector retrieval. */
    Query filter(SearchRequest request) {
        BooleanQuery.Builder filter = new BooleanQuery.Builder();
        boolean present = false;
        if (request.product() != null && !request.product().isBlank()) {
            filter.add(productFilter(request.product()), BooleanClause.Occur.FILTER);
            present = true;
        }
        if (request.lang() != null && !request.lang().isBlank()) {
            filter.add(new TermQuery(new Term(LuceneFields.LANG,
                    request.lang().toLowerCase(Locale.ROOT))), BooleanClause.Occur.FILTER);
            present = true;
        }
        if (request.version() != null && !request.version().isBlank()) {
            filter.add(versionFilter(request.version()), BooleanClause.Occur.FILTER);
            present = true;
        }
        if (request.licenseTag() != null && !request.licenseTag().isBlank()) {
            filter.add(new TermQuery(new Term(LuceneFields.LICENSE_TAG,
                    request.licenseTag().toUpperCase(Locale.ROOT))), BooleanClause.Occur.FILTER);
            present = true;
        }
        return present ? filter.build() : null;
    }

    /**
     * Product filter with {@code db2} as a compatibility alias for both Db2
     * platforms. {@code db2-luw} and {@code db2-zos} stay exact matches, so a
     * caller that names a platform can no longer receive the other one.
     */
    private static Query productFilter(String product) {
        List<String> values = ProductScope.filterValues(product);
        if (values.size() == 1) {
            return new TermQuery(new Term(LuceneFields.PRODUCT, values.get(0)));
        }
        BooleanQuery.Builder any = new BooleanQuery.Builder();
        for (String value : values) {
            any.add(new TermQuery(new Term(LuceneFields.PRODUCT, value)),
                    BooleanClause.Occur.SHOULD);
        }
        return any.setMinimumNumberShouldMatch(1).build();
    }

    /**
     * Product versions are stored exactly as the sidecar/database provided them
     * ({@code LuceneDocumentFactory} does not lowercase), so "11.5" and "RC1"
     * coexist. Match the value as typed plus its lowercase and uppercase forms,
     * so a filter is case-insensitive without reindexing old documents.
     */
    private static Query versionFilter(String version) {
        String normalized = version.strip();
        java.util.LinkedHashSet<String> forms = new java.util.LinkedHashSet<>();
        forms.add(normalized);
        forms.add(normalized.toLowerCase(Locale.ROOT));
        forms.add(normalized.toUpperCase(Locale.ROOT));
        if (forms.size() == 1) {
            return new TermQuery(new Term(LuceneFields.PRODUCT_VERSION, normalized));
        }
        BooleanQuery.Builder any = new BooleanQuery.Builder();
        forms.forEach(form -> any.add(
                new TermQuery(new Term(LuceneFields.PRODUCT_VERSION, form)),
                BooleanClause.Occur.SHOULD));
        return any.setMinimumNumberShouldMatch(1).build();
    }
}
