package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.core.LowerCaseFilterFactory;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilterFactory;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.analysis.standard.StandardTokenizerFactory;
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
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

class LuceneQueryFactoryTest {

    private final Analyzer analyzer = analyzer();
    private final LuceneQueryFactory factory = new LuceneQueryFactory(analyzer, new KbProperties());

    @Test
    void exposesTechnicalPhrasesForLockTableQuestion() {
        assertThat(factory.phrases(request("How do I lock a table explicitly?", "db2")))
                .containsExactly("lock table");
    }

    @Test
    void buildAddsBoostedPhraseQueriesForHeadingTitleAndBody() throws IOException {
        Query query = factory.build(
                request("How do I lock a table explicitly?", "db2"), QueryParser.Operator.AND);

        List<PhraseQuery> phrases = phraseQueries(query);

        assertThat(phrases).isNotEmpty();
        assertThat(phrases).allSatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("lock", "table"));
        assertThat(phrases).extracting(phrase -> phrase.getTerms()[0].field())
                .contains(LuceneFields.HEADING_PATH, LuceneFields.TITLE, LuceneFields.BODY);
        assertThat(boostsByField(query))
                .containsEntry(LuceneFields.HEADING_PATH, 8.0f)
                .containsEntry(LuceneFields.TITLE, 4.0f)
                .containsEntry(LuceneFields.BODY, 2.0f);
    }

    @Test
    void db2RollForwardQuestionAnchorsCommandReference() throws IOException {
        Query query = factory.build(
                request("How do I roll forward transaction logs after a restore?", "db2"),
                QueryParser.Operator.OR);

        assertThat(phraseQueries(query)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("command", "reference"));
        assertThat(phraseQueries(query)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("rollforward", "database"));
    }

    @Test
    void anchorsMavenConceptGuidesByTitle() throws IOException {
        LuceneQueryFactory factory = new LuceneQueryFactory(analyzer, shippedProperties());
        Query install = factory.build(request("How do I install Apache Maven?", "maven"),
                QueryParser.Operator.AND);
        assertThat(boostedTerms(install)).containsEntry(
                new BoostedTerm(LuceneFields.TITLE, "installation"), 20.0f);

        Query plugins = factory.build(
                request("What is a Maven plugin and how is a goal bound to a phase?", "maven"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(plugins)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("introduction", "to", "maven", "plugin", "development"));

        Query repositories = factory.build(
                request("Where does Maven download artifacts from?", "maven"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(repositories)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("introduction", "to", "repositories"));

        Query lifecycle = factory.build(
                request("Which phases does the Maven build lifecycle have?", "maven"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(lifecycle)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("introduction", "to", "the", "build", "lifecycle"));
    }

    @Test
    void appliesConfiguredProductAnchors() throws IOException {
        KbProperties properties = new KbProperties();
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        KbProperties.AnchorRule rule = new KbProperties.AnchorRule();
        rule.setWhen(List.of("brightness", "light"));
        rule.setText("options in yaml");
        rule.setHeadingBoost(40.0f);
        KbProperties.AnchorRule bare = new KbProperties.AnchorRule();
        bare.setWhenAny(List.of("install", "setup"));
        bare.setText("installation");
        profile.setAnchors(List.of(rule, bare));
        properties.getProducts().put("my-wiki", profile);

        LuceneQueryFactory configured = new LuceneQueryFactory(analyzer, properties);
        Query heading = configured.build(
                request("How do I set brightness on a light?", "my-wiki"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(heading)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("options", "in", "yaml"));

        Query title = configured.build(
                request("Where is the setup guide?", "my-wiki"),
                QueryParser.Operator.AND);
        // Single-word anchors become a term boost, not a phrase.
        assertThat(boostedTerms(title)).containsEntry(
                new BoostedTerm(LuceneFields.TITLE, "installation"),
                ProductProfiles.DEFAULT_TITLE_BOOST);

        // Another product keeps its defaults: no configured anchor fires.
        Query other = configured.build(
                request("How do I set brightness on a light?", "other"), QueryParser.Operator.AND);
        assertThat(phraseQueries(other))
                .noneMatch(phrase -> phrase.getTerms().length == 3
                        && "yaml".equals(phrase.getTerms()[2].text()));
    }

    @Test
    void anchorsThePostgresqlErrorCodeAppendixAndTheExplainPage() throws IOException {
        Query sqlstate = factory.build(request("What does SQLSTATE 23505 mean?", "postgresql"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(sqlstate)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("error", "codes"));

        // QueryExpander appends EXPLAIN for the German question; the factory
        // sees the expanded text.
        Query explain = factory.build(
                request("Ausführungsplan einer Abfrage EXPLAIN", "postgresql"),
                QueryParser.Operator.AND);
        assertThat(boostedTerms(explain)).containsEntry(
                new BoostedTerm(LuceneFields.TITLE, "explain"), 60.0f);
    }

    @Test
    void dockerVolumeAnchorDoesNotStealTheBindMountQuestion() throws IOException {
        LuceneQueryFactory factory = new LuceneQueryFactory(analyzer, shippedProperties());
        Query named = factory.build(
                request("How do I create and mount a named volume?", "docker"),
                QueryParser.Operator.AND);
        assertThat(boostedTerms(named)).containsEntry(
                new BoostedTerm(LuceneFields.TITLE, "volumes"), 16.0f);

        Query bind = factory.build(
                request("What is a bind mount and how does it differ from a volume?", "docker"),
                QueryParser.Operator.AND);
        assertThat(boostedTerms(bind)).doesNotContainKey(
                new BoostedTerm(LuceneFields.TITLE, "volumes"));
    }

    @Test
    void junitOperatingSystemQuestionAnchorsTheConditionalSection() throws IOException {
        Query query = factory.build(
                request("How do I disable a test only on certain operating systems?", "junit"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(query)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("operating", "system", "and", "architecture",
                                "conditions"));
    }

    @Test
    void anchorsGradleAndKubernetesGuidesByTitle() throws IOException {
        Query testing = factory.build(request("How do I run unit tests with Gradle?", "gradle"),
                QueryParser.Operator.AND);
        assertThat(phraseQueries(testing)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("testing", "in", "java"));

        Query pod = factory.build(request("What is a Pod in Kubernetes?", "kubernetes"),
                QueryParser.Operator.AND);
        assertThat(boostedTerms(pod)).containsEntry(
                new BoostedTerm(LuceneFields.TITLE, "pods"), 120.0f);

        // The glossary filter drops the German function words before the
        // factory sees the query: "Was ist ein Pod in Kubernetes?" -> "Pod Kubernetes?".
        Query podDe = factory.build(request("Pod Kubernetes?", "kubernetes"),
                QueryParser.Operator.AND);
        assertThat(boostedTerms(podDe)).containsEntry(
                new BoostedTerm(LuceneFields.TITLE, "pods"), 120.0f);
    }

    @Test
    void postgresqlCodeQueriesBoostTheCatalogAndSkipTheIdentifierMust() throws IOException {
        SearchRequest request = request("What does SQLSTATE 23505 mean?", "postgresql");

        Query query = factory.build(request, QueryParser.Operator.AND);

        assertThat(identifierClause(query, "sqlstate 23505")).isNull();
        assertThat(boostedTerms(query)).containsEntry(
                new BoostedTerm(LuceneFields.BODY, "23505"), 30.0f);
    }

    @Test
    void cicsCommandIdentifiersAreBoostedButNotRequired() throws IOException {
        Query query = factory.build(
                request("What is the EXEC CICS GETMAIN SHARED command for?", "cics"),
                QueryParser.Operator.OR);

        BooleanClause identifier = identifierClause(query, "exec cics getmain");
        assertThat(identifier).isNotNull();
        assertThat(identifier.occur()).isEqualTo(BooleanClause.Occur.SHOULD);
        assertThat(boostedTerms(query)).containsEntry(
                new BoostedTerm(LuceneFields.IDENTIFIERS, "exec cics getmain"), 4.0f);
        assertThat(factory.phrases(
                request("What is the EXEC CICS GETMAIN SHARED command for?", "cics")))
                .contains("exec cics getmain", "getmain shared");
    }

    @Test
    void cicsOptionDetectionIsCaseInsensitive() throws IOException {
        for (String question : List.of(
                "What is the EXEC CICS GETMAIN SHARED command for?",
                "What is the exec cics getmain shared command for?",
                "What is the ExEc CiCs GeTmAiN ShArEd command for?")) {
            Query query = factory.build(request(question, "cics"), QueryParser.Operator.OR);
            BooleanClause identifier = identifierClause(query, "exec cics getmain");
            assertThat(identifier).isNotNull();
            assertThat(identifier.occur()).isEqualTo(BooleanClause.Occur.SHOULD);
            assertThat(identifierTerms(factory.vectorFilter(
                    request(question, "cics"), IdentifierExtractor.extract(question)))).isEmpty();
        }
    }

    @Test
    void bareCicsCommandIdentifiersRemainRequired() throws IOException {
        Query query = factory.build(
                request("How do I return control with a COMMAREA using EXEC CICS RETURN?", "cics"),
                QueryParser.Operator.OR);

        BooleanClause identifier = identifierClause(query, "exec cics return");
        assertThat(identifier).isNotNull();
        assertThat(identifier.occur()).isEqualTo(BooleanClause.Occur.MUST);
        assertThat(identifierTerms(factory.vectorFilter(
                request("How do I return control with a COMMAREA using EXEC CICS RETURN?", "cics"),
                IdentifierExtractor.extract("EXEC CICS RETURN")))).contains("exec cics return");
    }

    @Test
    void sqlIdentifiersRemainRequiredExactMatches() throws IOException {
        Query sqlcode = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR);
        Query sqlstate = factory.build(
                request("What does SQLSTATE 23505 mean?", "db2"), QueryParser.Operator.OR);

        assertThat(identifierClause(sqlcode, "sqlcode -803")).isNotNull();
        assertThat(identifierClause(sqlstate, "sqlstate 23505")).isNotNull();
        assertThat(identifierClause(sqlcode, "sqlcode -803").occur())
                .isEqualTo(BooleanClause.Occur.MUST);
        assertThat(identifierClause(sqlstate, "sqlstate 23505").occur())
                .isEqualTo(BooleanClause.Occur.MUST);
    }

    @Test
    void vectorFilterRequiresExactIdentifiersButNotCicsCommands() {
        SearchRequest cics = request(
                "What is the EXEC CICS GETMAIN SHARED command for?", "cics");
        SearchRequest sql = request("What does SQLCODE -803 mean?", "db2");

        assertThat(identifierTerms(factory.vectorFilter(cics,
                IdentifierExtractor.extract(cics.query())))).isEmpty();
        assertThat(identifierTerms(factory.vectorFilter(sql,
                IdentifierExtractor.extract(sql.query())))).contains("sqlcode -803");
    }

    private static BooleanClause identifierClause(Query query, String identifier) {
        assertThat(query).isInstanceOf(BooleanQuery.class);
        return ((BooleanQuery) query).clauses().stream()
                .filter(clause -> identifierTerms(clause.query()).contains(identifier))
                .findFirst()
                .orElse(null);
    }

    @Test
    void buildBoostsDb2CodesCatalogForConcreteSqlMessageCodes() throws IOException {
        Query query = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR);

        assertThat(phraseQueries(query))
                .noneMatch(phrase -> isSqlReferencePhrase(phrase));
        assertThat(boostedTerms(query))
                .containsEntry(new BoostedTerm(LuceneFields.TITLE, "codes"),
                        DB2_SQL_CODES_TITLE_BOOST)
                .containsEntry(new BoostedTerm(LuceneFields.BODY, "sqlcode"),
                        DB2_SQLCODE_BODY_BOOST);
        assertThat(phraseBoosts(query))
                .containsEntry(new BoostedTerm(LuceneFields.HEADING_PATH, "sql"),
                        DB2_SQL_CODES_HEADING_BOOST);
    }

    @Test
    void genericSqlcodeQuestionStillBoostsTheSqlReference() throws IOException {
        Query query = factory.build(
                request("How should I interpret SQLCODE values?", "db2"),
                QueryParser.Operator.OR);

        assertThat(phraseQueries(query)).anyMatch(phrase -> isSqlReferencePhrase(phrase));
        assertThat(phraseBoosts(query))
                .containsEntry(new BoostedTerm(LuceneFields.TITLE, "sql"),
                        DB2_SQL_REFERENCE_BOOST);
    }

    @Test
    void sqlReferenceLexiconStaysScopedToDb2() throws IOException {
        Query cics = factory.build(
                request("What does SQLCODE -803 mean?", "cics"), QueryParser.Operator.OR);
        Query spring = factory.build(
                request("What does SQLCODE -803 mean?", "spring-boot"), QueryParser.Operator.OR);

        assertThat(phraseQueries(cics)).noneMatch(phrase -> isSqlReferencePhrase(phrase));
        assertThat(phraseQueries(spring)).noneMatch(phrase -> isSqlReferencePhrase(phrase));
        assertThat(boostedTerms(cics)).doesNotContainEntry(
                new BoostedTerm(LuceneFields.BODY, "sqlcode"), DB2_SQLCODE_BODY_BOOST);
    }

    @Test
    void listaggTermAnchorsTheDb2SqlReference() throws IOException {
        Query query = factory.build(
                request("Wie verkette ich Werte aus mehreren Zeilen zu einer Liste? listagg", "db2"),
                QueryParser.Operator.OR);

        assertThat(phraseQueries(query)).anyMatch(phrase -> isSqlReferencePhrase(phrase));
        assertThat(phraseBoosts(query))
                .containsEntry(new BoostedTerm(LuceneFields.TITLE, "sql"),
                        DB2_SQL_REFERENCE_BOOST);
    }

    @Test
    void listaggAnchorStaysScopedToDb2() throws IOException {
        Query cics = factory.build(
                request("concatenate values from multiple rows with listagg", "cics"),
                QueryParser.Operator.OR);

        assertThat(phraseQueries(cics)).noneMatch(phrase -> isSqlReferencePhrase(phrase));
    }

    @Test
    void buildWithoutIdentifiersDropsTheMustClause() throws IOException {
        Query withIdentifiers = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR, true);
        Query withoutIdentifiers = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR, false);

        assertThat(identifierTerms(withIdentifiers)).contains("sqlcode -803");
        assertThat(identifierTerms(withoutIdentifiers)).isEmpty();
    }

    @Test
    void springBatchAnchorsCanonicalConceptsOnlyForItsProduct() throws IOException {
        Query chunk = factory.build(
                request("How does chunk-oriented processing work?", "spring-batch"),
                QueryParser.Operator.OR);
        Query tasklet = factory.build(
                request("How do I implement a custom Tasklet?", "spring-batch"),
                QueryParser.Operator.OR);
        Query springBoot = factory.build(
                request("How does chunk-oriented processing work?", "spring-boot"),
                QueryParser.Operator.OR);

        assertThat(phraseBoosts(chunk))
                .containsEntry(new BoostedTerm(LuceneFields.TITLE, "chunk"),
                        SPRING_BATCH_CHUNK_BOOST)
                .containsEntry(new BoostedTerm(LuceneFields.HEADING_PATH, "chunk"),
                        SPRING_BATCH_CHUNK_BOOST);
        assertThat(boostedTerms(tasklet))
                .containsEntry(new BoostedTerm(LuceneFields.TITLE, "taskletstep"),
                        SPRING_BATCH_TASKLET_TITLE_BOOST);
        assertThat(phraseBoosts(springBoot))
                .doesNotContainKey(new BoostedTerm(LuceneFields.TITLE, "chunk"));
    }

    @Test
    void springConfigurationQuestionsAnchorExternalizedConfiguration() throws IOException {
        Query properties = factory.build(
                request("How do I configure application.properties in Spring Boot?", "spring-boot"),
                QueryParser.Operator.AND);
        Query port = factory.build(
                request("How do I change the HTTP port of a Spring Boot application?", "spring-boot"),
                QueryParser.Operator.AND);
        Query unrelated = factory.build(
                request("How do I use Caffeine as the cache provider?", "spring-boot"),
                QueryParser.Operator.AND);

        BoostedTerm titleAnchor = new BoostedTerm(LuceneFields.TITLE, "externalized");
        BoostedTerm headingAnchor = new BoostedTerm(LuceneFields.HEADING_PATH, "externalized");
        assertThat(phraseBoosts(properties))
                .containsEntry(titleAnchor, SPRING_CONFIG_TITLE_BOOST)
                .containsEntry(headingAnchor, SPRING_CONFIG_HEADING_BOOST);
        assertThat(phraseBoosts(port)).containsKey(titleAnchor);
        assertThat(phraseBoosts(unrelated))
                .doesNotContainKey(titleAnchor)
                .doesNotContainKey(headingAnchor);
    }

    private static final float DB2_SQL_REFERENCE_BOOST = 8.0f;
    private static final float SPRING_BATCH_CHUNK_BOOST = 12.0f;
    private static final float SPRING_BATCH_TASKLET_TITLE_BOOST = 8.0f;
    private static final float SPRING_CONFIG_TITLE_BOOST = 12.0f;
    private static final float SPRING_CONFIG_HEADING_BOOST = 10.0f;
    private static final float DB2_SQLCODE_BODY_BOOST = 4.0f;
    private static final float DB2_SQL_CODES_TITLE_BOOST = 12.0f;
    private static final float DB2_SQL_CODES_HEADING_BOOST = 10.0f;

    private record BoostedTerm(String field, String text) {
    }

    private static boolean isSqlReferencePhrase(PhraseQuery phrase) {
        return LuceneFields.TITLE.equals(phrase.getTerms()[0].field())
                && java.util.Arrays.stream(phrase.getTerms())
                        .map(term -> term.text())
                        .toList()
                        .equals(List.of("sql", "reference"));
    }

    private static Map<BoostedTerm, Float> boostedTerms(Query query) {
        Map<BoostedTerm, Float> boosts = new java.util.HashMap<>();
        collectBoostedTerms(query, boosts);
        return boosts;
    }

    private static void collectBoostedTerms(Query query, Map<BoostedTerm, Float> boosts) {
        if (query instanceof BoostQuery boost) {
            if (boost.getQuery() instanceof TermQuery term) {
                boosts.put(new BoostedTerm(term.getTerm().field(), term.getTerm().text()),
                        boost.getBoost());
            }
            collectBoostedTerms(boost.getQuery(), boosts);
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses()
                    .forEach(clause -> collectBoostedTerms(clause.query(), boosts));
        }
    }

    private static Map<BoostedTerm, Float> phraseBoosts(Query query) {
        Map<BoostedTerm, Float> boosts = new java.util.HashMap<>();
        collectPhraseBoosts(query, boosts);
        return boosts;
    }

    private static void collectPhraseBoosts(Query query, Map<BoostedTerm, Float> boosts) {
        if (query instanceof BoostQuery boost) {
            if (boost.getQuery() instanceof PhraseQuery phrase && phrase.getTerms().length > 0) {
                boosts.put(new BoostedTerm(phrase.getTerms()[0].field(),
                        phrase.getTerms()[0].text()), boost.getBoost());
            }
            collectPhraseBoosts(boost.getQuery(), boosts);
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses()
                    .forEach(clause -> collectPhraseBoosts(clause.query(), boosts));
        }
    }

    @Test
    void usesConfiguredFieldAndPhraseBoosts() throws IOException {
        KbProperties properties = new KbProperties();
        properties.getSearch().setHeadingBoost(2.5f);
        properties.getSearch().setBodyStemmedBoost(1.5f);
        properties.getSearch().setPhraseHeadingBoost(11.0f);
        LuceneQueryFactory configured = new LuceneQueryFactory(analyzer, properties);

        Query query = configured.build(
                request("How do I lock a table explicitly?", "db2"), QueryParser.Operator.AND);

        assertThat(termBoostsByField(query))
                .containsEntry(LuceneFields.HEADING_PATH, 2.5f)
                .containsEntry(LuceneFields.BODY_STEMMED, 1.5f);
        assertThat(boostsByField(query)).containsEntry(LuceneFields.HEADING_PATH, 11.0f);
    }

    private static Map<String, Float> termBoostsByField(Query query) {
        Map<String, Float> boosts = new java.util.HashMap<>();
        collectTermBoosts(query, boosts);
        return boosts;
    }

    private static void collectTermBoosts(Query query, Map<String, Float> boosts) {
        if (query instanceof BoostQuery boost) {
            if (boost.getQuery() instanceof TermQuery term) {
                boosts.put(term.getTerm().field(), boost.getBoost());
            }
            collectTermBoosts(boost.getQuery(), boosts);
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses().forEach(clause -> collectTermBoosts(clause.query(), boosts));
        }
    }

    @Test
    void cicsCommandQueriesBoostTheCommandHeading() throws IOException {
        Query query = factory.build(
                request("How do I return control from a CICS program?", "cics"),
                QueryParser.Operator.OR);

        assertThat(terms(query, LuceneFields.HEADING_PATH)).contains("return");
        assertThat(terms(query, LuceneFields.BODY)).contains("return");
    }

    private static List<String> terms(Query query, String field) {
        List<String> terms = new ArrayList<>();
        if (query instanceof BoostQuery boost) {
            terms.addAll(terms(boost.getQuery(), field));
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses().forEach(clause -> terms.addAll(terms(clause.query(), field)));
        } else if (query instanceof TermQuery termQuery && field.equals(termQuery.getTerm().field())) {
            terms.add(termQuery.getTerm().text());
        }
        return terms;
    }

    @Test
    void escapesBareBooleanKeywordsInsteadOfFailingOnThem() throws IOException {
        Query query = factory.build(
                request("job AND backup", "spring-boot"), QueryParser.Operator.AND);

        // The keyword survives as an ordinary search term; nothing throws.
        assertThat(terms(query, LuceneFields.BODY)).contains("job", "and", "backup");
        assertThat(LuceneQueryFactory.escapeUserQuery("job OR AND NOT"))
                .isEqualTo("job \\OR \\AND \\NOT");
    }

    @Test
    void rejectsAnOperatorRunThatHasNoLiteralReading() {
        // Two AND/OR keywords in a row are broken syntax, not a question. The
        // index reports this as an IOException so SearchService can turn it into
        // a structured invalid_query.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> factory.build(
                request("job OR AND NOT", "spring-boot"), QueryParser.Operator.AND))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Cannot parse query");
        // "or not" / "and not" are valid English and stay searchable.
        org.assertj.core.api.Assertions.assertThatCode(() -> factory.build(
                request("should I use AND not OR logic", "spring-boot"), QueryParser.Operator.AND))
                .doesNotThrowAnyException();
    }

    @Test
    void escapingKeepsIdentifiersDottedTermsAndCicsCommandsIntact() throws IOException {
        // QueryParser consumes the escape characters before analysis, so the
        // exact identifier clause and the dotted term stay unchanged.
        assertThat(LuceneQueryFactory.escapeUserQuery("-803")).isEqualTo("\\-803");
        assertThat(LuceneQueryFactory.escapeUserQuery("server.port")).isEqualTo("server.port");

        Query sql = factory.build(
                request("SQLCODE -803", "db2"), QueryParser.Operator.OR);
        assertThat(identifierClause(sql, "sqlcode -803")).isNotNull();
        assertThat(terms(sql, LuceneFields.BODY)).contains("sqlcode", "803");

        Query dotted = factory.build(
                request("server.port", "spring-boot"), QueryParser.Operator.AND);
        assertThat(terms(dotted, LuceneFields.BODY)).contains("server.port");

        Query cics = factory.build(
                request("EXEC CICS LINK", "cics"), QueryParser.Operator.OR);
        assertThat(identifierClause(cics, "exec cics link")).isNotNull();
        assertThat(terms(cics, LuceneFields.BODY)).contains("exec", "cics", "link");
    }

    @Test
    void db2AliasExpandsTheProductFilterToBothPlatforms() throws IOException {
        Query alias = factory.build(
                request("lock table", "db2"), QueryParser.Operator.OR);
        assertThat(filterProductTerms(alias))
                .containsExactlyInAnyOrder("db2-luw", "db2-zos");

        Query luw = factory.build(
                request("lock table", "db2-luw"), QueryParser.Operator.OR);
        assertThat(filterProductTerms(luw)).containsExactly("db2-luw");

        Query zos = factory.build(
                request("lock table", "db2-zos"), QueryParser.Operator.OR);
        assertThat(filterProductTerms(zos)).containsExactly("db2-zos");

        // The vector branch uses the same filter helper.
        assertThat(filterProductTerms(factory.vectorFilter(
                request("lock table", "db2"), Set.of())))
                .containsExactlyInAnyOrder("db2-luw", "db2-zos");
        assertThat(filterProductTerms(factory.vectorFilter(
                request("lock table", "db2-zos"), Set.of())))
                .containsExactly("db2-zos");
    }

    @Test
    void hlasmProductUsesTheIbmFilterAndPhrasePath() throws IOException {
        SearchRequest request = request("How do I use the USING instruction?", "hlasm");

        Query query = factory.build(request, QueryParser.Operator.OR);

        assertThat(filterProductTerms(query)).containsExactly("hlasm");
        assertThat(LuceneQueryFactory.isIbmProduct("hlasm")).isTrue();
        assertThat(filterProductTerms(factory.vectorFilter(request, Set.of())))
                .containsExactly("hlasm");
    }

    @Test
    void homeAssistantConceptQuestionsAnchorTheCanonicalPageAndSection()
            throws IOException {
        Query light = factory.build(
                request("How do I set brightness when turning on a light?", "home-assistant"),
                QueryParser.Operator.OR);
        assertThat(phraseQueries(light)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("turn", "on", "light"));
        assertThat(phraseQueries(light)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("options", "in", "yaml"));

        Query parts = factory.build(
                request("What are the parts of an automation?", "home-assistant"),
                QueryParser.Operator.OR);
        assertThat(phraseQueries(parts)).anySatisfy(phrase ->
                assertThat(phrase.getTerms()).extracting(term -> term.text())
                        .containsExactly("understanding", "automations"));
    }

    @Test
    void homeAssistantProductAddsAFilterAndSkipsTheIbmPhrasePath() throws IOException {
        SearchRequest request = request("How do I lock a table explicitly?", "home-assistant");

        Query query = factory.build(request, QueryParser.Operator.OR);

        assertThat(filterProductTerms(query)).containsExactly("home-assistant");
        // IBM products add extracted phrase boosts; home-assistant stays on the
        // default (non-IBM) query path.
        assertThat(phraseQueries(query)).isEmpty();
        assertThat(LuceneQueryFactory.isIbmProduct("home-assistant")).isFalse();
        assertThat(filterProductTerms(factory.vectorFilter(request, Set.of())))
                .containsExactly("home-assistant");
    }

    private static SearchRequest request(String query) {
        return request(query, "db2");
    }

    private static SearchRequest request(String query, String product) {
        return new SearchRequest(query, 5, "keyword", product, null, null, 200);
    }

    private static List<PhraseQuery> phraseQueries(Query query) {
        List<PhraseQuery> phrases = new ArrayList<>();
        collect(query, phrases);
        return phrases;
    }

    private static void collect(Query query, List<PhraseQuery> phrases) {
        if (query instanceof BoostQuery boost) {
            collect(boost.getQuery(), phrases);
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses().forEach(clause -> collect(clause.query(), phrases));
        } else if (query instanceof PhraseQuery phrase) {
            phrases.add(phrase);
        }
    }

    private static Map<String, Float> boostsByField(Query query) {
        Map<String, Float> boosts = new java.util.HashMap<>();
        collectBoosts(query, boosts);
        return boosts;
    }

    private static void collectBoosts(Query query, Map<String, Float> boosts) {
        if (query instanceof BoostQuery boost) {
            if (boost.getQuery() instanceof PhraseQuery phrase && phrase.getTerms().length > 0) {
                boosts.put(phrase.getTerms()[0].field(), boost.getBoost());
            }
            collectBoosts(boost.getQuery(), boosts);
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses().forEach(clause -> collectBoosts(clause.query(), boosts));
        }
    }

    /**
     * Product terms reachable from FILTER clauses (direct term or the alias'
     * SHOULD-of-platforms group).
     */
    private static List<String> filterProductTerms(Query query) {
        List<String> terms = new ArrayList<>();
        collectProductTerms(query, terms, false);
        return terms;
    }

    private static void collectProductTerms(Query query, List<String> terms, boolean inFilter) {
        if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses().forEach(clause -> collectProductTerms(
                    clause.query(), terms, inFilter || BooleanClause.Occur.FILTER.equals(
                            clause.occur())));
        } else if (query instanceof TermQuery termQuery && inFilter
                && LuceneFields.PRODUCT.equals(termQuery.getTerm().field())) {
            terms.add(termQuery.getTerm().text());
        }
    }

    private static List<String> identifierTerms(Query query) {
        List<String> terms = new ArrayList<>();
        if (query instanceof BoostQuery boost) {
            terms.addAll(identifierTerms(boost.getQuery()));
        } else if (query instanceof BooleanQuery booleanQuery) {
            booleanQuery.clauses()
                    .forEach(clause -> terms.addAll(identifierTerms(clause.query())));
        } else if (query instanceof TermQuery termQuery
                && LuceneFields.IDENTIFIERS.equals(termQuery.getTerm().field())) {
            terms.add(termQuery.getTerm().text());
        }
        return terms;
    }

    private static Analyzer analyzer() {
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

    /** The shipped kb.products profiles from src/main/resources/application.yml. */
    private static KbProperties shippedProperties() throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application",
                new FileSystemResource("src/main/resources/application.yml"));
        StandardEnvironment environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addFirst);
        return Binder.get(environment).bind("kb", KbProperties.class).get();
    }

}

