package org.example.kb.index;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.TermQuery;
import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchRequest;

/**
 * Builds the BM25 query. Technical identifiers get an exact-match boost; product
 * and language become non-scoring filters. Everything else stays in Lucene's
 * standard query parser so field boosts are visible in one place.
 */
final class LuceneQueryFactory {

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
