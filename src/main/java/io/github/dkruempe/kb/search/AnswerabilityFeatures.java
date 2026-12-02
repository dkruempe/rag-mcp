package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;

/**
 * Feature vector for the calibrated answerability gate.
 *
 * <p>Every value comes from data the search path already has: the reachable head
 * (first ten hits, independent of the requested page),
 * the five-chunk evidence window, the Lucene term statistics used by v2 and the
 * KNN branch scores carried on {@link io.github.dkruempe.kb.index.SearchOutcome}. No
 * second statistics path and no extra retrieval call are introduced.
 *
 * <p>Order is part of the serialised model contract: append, never reorder.
 */
public record AnswerabilityFeatures(
        double idfCoverageTop1,
        double idfCoverageTop5,
        double rareTokenHit,
        double maxCosine,
        double kendallTau,
        double identifierPresent,
        double german,
        double queryTokens) {

    public static final List<String> NAMES = List.of(
            "idfCoverageTop1",
            "idfCoverageTop5",
            "rareTokenHit",
            "maxCosine",
            "kendallTau",
            "identifierPresent",
            "german",
            "queryTokens");

    public double[] values() {
        return new double[] {
            idfCoverageTop1,
            idfCoverageTop5,
            rareTokenHit,
            maxCosine,
            kendallTau,
            identifierPresent,
            german,
            queryTokens
        };
    }

    public static AnswerabilityFeatures empty(boolean german) {
        return new AnswerabilityFeatures(0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                german ? 1.0 : 0.0, 0.0);
    }

    /**
     * @param top1Text full text of the best hit, or null to fall back to its
     *                 display snippet
     * @param windowText full text of the first five hits, or null to fall back
     *                   to their snippets
     * @param vectorScores chunk id to Lucene KNN score; empty for keyword-only
     */
    public static AnswerabilityFeatures extract(String query, List<SearchHit> hits,
            String top1Text, String windowText, TermStats stats, Map<Long, Double> vectorScores,
            boolean german) {
        List<SearchHit> ranked = hits == null ? List.of() : hits;
        Set<String> queryTokens = Answerability.contentTokens(query);
        double germanFlag = german ? 1.0 : 0.0;
        if (ranked.isEmpty() || queryTokens.isEmpty()) {
            return new AnswerabilityFeatures(0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                    germanFlag, queryTokens.size());
        }
        String top1 = top1Text != null
                ? top1Text.toLowerCase(Locale.ROOT)
                : Answerability.haystack(ranked.get(0));
        String window = windowText != null
                ? windowText.toLowerCase(Locale.ROOT)
                : windowHaystack(ranked);

        double idfTop1 = 0.0;
        double idfTop5 = 0.0;
        double totalIdf = 0.0;
        boolean rareHit = false;
        if (stats != null && stats.available()) {
            int docCount = Math.max(1, stats.docCount());
            int rareThreshold = Math.max(1, (int) Math.ceil(docCount * 0.01));
            Set<String> top1Words = Answerability.wordSet(top1);
            Set<String> windowWords = Answerability.wordSet(window);
            for (String token : queryTokens) {
                int df = Math.min(docCount, Math.max(0, stats.df(token)));
                double idf = Math.log(1.0 + (docCount - df + 0.5) / (df + 0.5));
                totalIdf += idf;
                boolean inTop1 = Answerability.containsToken(token, top1, top1Words);
                boolean inWindow = Answerability.containsToken(token, window, windowWords);
                if (inTop1) {
                    idfTop1 += idf;
                }
                if (inWindow) {
                    idfTop5 += idf;
                }
                if (df <= rareThreshold && inWindow) {
                    rareHit = true;
                }
            }
            if (totalIdf > 0.0) {
                idfTop1 /= totalIdf;
                idfTop5 /= totalIdf;
            }
        }

        double cosine = 0.0;
        Map<Long, Double> scores = vectorScores == null ? Map.of() : vectorScores;
        for (SearchHit hit : ranked.subList(0, Math.min(5, ranked.size()))) {
            Double score = scores.get(hit.chunkId());
            if (score != null && score > cosine) {
                cosine = score;
            }
        }
        return new AnswerabilityFeatures(
                idfTop1,
                idfTop5,
                rareHit ? 1.0 : 0.0,
                cosine,
                kendallTau(ranked),
                Answerability.identifierPresentIn(query, top1, window) ? 1.0 : 0.0,
                germanFlag,
                queryTokens.size());
    }

    private static String windowHaystack(List<SearchHit> hits) {
        StringBuilder text = new StringBuilder();
        for (SearchHit hit : hits.subList(0, Math.min(5, hits.size()))) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(Answerability.haystack(hit));
        }
        return text.toString();
    }

    /**
     * Kendall tau-b between the BM25 and KNN ranks over the hits both branches
     * returned. 0 when fewer than two hits carry both ranks, which is the
     * honest value for keyword-only or vector-only retrieval: there is no
     * agreement to measure.
     */
    static double kendallTau(List<SearchHit> hits) {
        List<int[]> pairs = new ArrayList<>();
        for (SearchHit hit : hits) {
            if (hit.keywordRank() != null && hit.vectorRank() != null) {
                pairs.add(new int[] {hit.keywordRank(), hit.vectorRank()});
            }
        }
        int n = pairs.size();
        if (n < 2) {
            return 0.0;
        }
        long concordant = 0;
        long discordant = 0;
        long tiesKeyword = 0;
        long tiesVector = 0;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                int dk = Integer.compare(pairs.get(i)[0], pairs.get(j)[0]);
                int dv = Integer.compare(pairs.get(i)[1], pairs.get(j)[1]);
                if (dk == 0 || dv == 0) {
                    if (dk == 0 && dv == 0) {
                        continue;
                    }
                    if (dk == 0) {
                        tiesKeyword++;
                    } else {
                        tiesVector++;
                    }
                } else if (dk == dv) {
                    concordant++;
                } else {
                    discordant++;
                }
            }
        }
        double denominator = Math.sqrt(
                (concordant + discordant + tiesKeyword)
                        * (double) (concordant + discordant + tiesVector));
        if (denominator == 0.0) {
            return 0.0;
        }
        return (concordant - discordant) / denominator;
    }
}
