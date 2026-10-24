package org.example.kb.index;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchRequest;

/**
 * Builds the BM25 query. Technical identifiers get an exact-match boost; short
 * technical phrases from the question get a phrase boost on title and heading
 * so a generic prose chunk cannot outrank the exact section; product and
 * language become non-scoring filters. Everything else stays in Lucene's
 * standard query parser so field boosts are visible in one place.
 */
final class LuceneQueryFactory {

    private static final float HEADING_PHRASE_BOOST = 8.0f;
    private static final float TITLE_PHRASE_BOOST = 4.0f;
    private static final float BODY_PHRASE_BOOST = 2.0f;

    private final Analyzer analyzer;
    private final boolean identifierBoost;

    LuceneQueryFactory(Analyzer analyzer, KbProperties properties) {
        this.analyzer = analyzer;
        this.identifierBoost = properties.getSearch().isIdentifierBoost();
    }

    Query build(SearchRequest request, QueryParser.Operator operator) throws IOException {
        Set<String> identifiers = identifierBoost
                ? IdentifierExtractor.extract(request.query())
                : Set.of();
        // Natural-language questions benefit from section headings; identifier
        // queries are already anchored by the exact-match field and must not be
        // drowned out by long heading paths.
        float headingBoost = identifiers.isEmpty() ? 4.0f : 2.0f;
        Map<String, Float> boosts = Map.of(
                LuceneFields.TITLE, 3.0f,
                LuceneFields.HEADING_PATH, headingBoost,
                LuceneFields.BODY, 1.0f,
                LuceneFields.BODY_STEMMED, 0.5f);
        MultiFieldQueryParser parser = new MultiFieldQueryParser(
                new String[] {LuceneFields.TITLE, LuceneFields.HEADING_PATH, LuceneFields.BODY,
                        LuceneFields.BODY_STEMMED},
                analyzer, boosts);
        parser.setDefaultOperator(operator);

        Query parsed;
        try {
            parsed = parser.parse(QueryParser.escape(request.query()));
        } catch (ParseException e) {
            throw new IOException("Cannot parse query: " + request.query(), e);
        }

        BooleanQuery.Builder query = new BooleanQuery.Builder();
        query.add(parsed, BooleanClause.Occur.MUST);

        // Phrases are pure boosts: they never exclude a document that the parsed
        // query matches, they only lift chunks that repeat the exact wording.
        // Target long, flat IBM PDFs; short Spring pages keep AND precision.
        if (isIbmProduct(request.product())) {
            for (String phrase : phrases(request)) {
                addPhrase(query, LuceneFields.HEADING_PATH, phrase, HEADING_PHRASE_BOOST);
                addPhrase(query, LuceneFields.TITLE, phrase, TITLE_PHRASE_BOOST);
                addPhrase(query, LuceneFields.BODY, phrase, BODY_PHRASE_BOOST);
            }
        }

        if (identifierBoost) {
            if (!identifiers.isEmpty()) {
                BooleanQuery.Builder identifierQuery = new BooleanQuery.Builder();
                for (String identifier : identifiers) {
                    identifierQuery.add(new BoostQuery(
                            new TermQuery(new Term(LuceneFields.IDENTIFIERS, identifier)), 4.0f),
                            BooleanClause.Occur.SHOULD);
                }
                identifierQuery.setMinimumNumberShouldMatch(1);
                query.add(identifierQuery.build(), BooleanClause.Occur.MUST);
            }
        }
        Query filter = filter(request);
        if (filter != null) {
            query.add(filter, BooleanClause.Occur.FILTER);
        }
        return query.build();
    }

    /** Technical phrases derived from the question, in query order. */
    List<String> phrases(SearchRequest request) {
        return TechnicalPhraseExtractor.extract(request.query());
    }

    private static boolean isIbmProduct(String product) {
        if (product == null) {
            return false;
        }
        return switch (product.strip().toLowerCase(Locale.ROOT)) {
            case "db2", "cics", "cobol", "zos" -> true;
            default -> false;
        };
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
     * prose that never mentions the code. Returns {@code null} when the query
     * has no identifier or no filters at all.
     */
    Query vectorFilter(SearchRequest request, Set<String> identifiers) {
        BooleanQuery.Builder filter = new BooleanQuery.Builder();
        boolean present = false;
        if (!identifiers.isEmpty()) {
            BooleanQuery.Builder anyIdentifier = new BooleanQuery.Builder();
            for (String identifier : identifiers) {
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

    /** Product/language/license filters shared by BM25 and vector retrieval. */
    Query filter(SearchRequest request) {
        BooleanQuery.Builder filter = new BooleanQuery.Builder();
        boolean present = false;
        if (request.product() != null && !request.product().isBlank()) {
            filter.add(new TermQuery(new Term(LuceneFields.PRODUCT,
                    request.product().toLowerCase(Locale.ROOT))), BooleanClause.Occur.FILTER);
            present = true;
        }
        if (request.lang() != null && !request.lang().isBlank()) {
            filter.add(new TermQuery(new Term(LuceneFields.LANG,
                    request.lang().toLowerCase(Locale.ROOT))), BooleanClause.Occur.FILTER);
            present = true;
        }
        if (request.licenseTag() != null && !request.licenseTag().isBlank()) {
            filter.add(new TermQuery(new Term(LuceneFields.LICENSE_TAG,
                    request.licenseTag().toUpperCase(Locale.ROOT))), BooleanClause.Occur.FILTER);
            present = true;
        }
        return present ? filter.build() : null;
    }
}
