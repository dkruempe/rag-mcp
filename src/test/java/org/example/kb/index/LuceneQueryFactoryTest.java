package org.example.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;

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
    void buildKeepsIdentifierMustClause() throws IOException {
        Query query = factory.build(
                request("How does EXEC CICS LINK work?", "cics"), QueryParser.Operator.AND);

        assertThat(query).isInstanceOf(BooleanQuery.class);
        BooleanQuery booleanQuery = (BooleanQuery) query;
        assertThat(booleanQuery.clauses())
                .filteredOn(clause -> clause.occur() == BooleanClause.Occur.MUST)
                .anySatisfy(clause -> assertThat(identifierTerms(clause.query()))
                        .contains("exec cics link"));
        assertThat(factory.phrases(request("How does EXEC CICS LINK work?", "cics")))
                .contains("exec cics link");
    }

    @Test
    void buildBoostsDb2SqlReferenceAndSqlcodeForSqlMessageQuestions() throws IOException {
        Query query = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR);

        assertThat(phraseQueries(query))
                .anySatisfy(phrase -> {
                    assertThat(phrase.getTerms()[0].field()).isEqualTo(LuceneFields.TITLE);
                    assertThat(phrase.getTerms())
                            .extracting(term -> term.text())
                            .containsExactly("sql", "reference");
                });
        assertThat(boostedTerms(query))
                .containsEntry(new BoostedTerm(LuceneFields.BODY, "sqlcode"),
                        DB2_SQLCODE_BODY_BOOST);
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
    void buildWithoutIdentifiersDropsTheMustClause() throws IOException {
        Query withIdentifiers = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR, true);
        Query withoutIdentifiers = factory.build(
                request("What does SQLCODE -803 mean?", "db2"), QueryParser.Operator.OR, false);

        assertThat(identifierTerms(withIdentifiers)).contains("sqlcode -803");
        assertThat(identifierTerms(withoutIdentifiers)).isEmpty();
    }

    private static final float DB2_SQL_REFERENCE_BOOST = 8.0f;
    private static final float DB2_SQLCODE_BODY_BOOST = 4.0f;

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
}
