package io.github.dkruempe.kb.config;

import java.util.List;

/** Small mutable builder for sparse optimizer deltas. */
public final class RankingProfilePayloadBuilder {

    private String bm25Operator;
    private Double rrfBm25Weight;
    private Double rrfVectorWeight;
    private Integer maxChunksPerDoc;
    private Boolean tableBranchEnabled;
    private Double tableBranchWeight;
    private Double tableBoost;
    private List<String> tableBoostQueryTerms;
    private Boolean headingTokenRerank;
    private Double headingVectorBoost;
    private Double mmrLambda;
    private Boolean crossEncoderEnabled;
    private Integer crossEncoderTopN;
    private Boolean passageRerankEnabled;
    private Double docAuthorityBoost;
    private Double navigationPenalty;
    private Double appendixPenalty;

    public RankingProfilePayloadBuilder bm25Operator(String value) {
        bm25Operator = value;
        return this;
    }

    public RankingProfilePayloadBuilder rrfBm25Weight(Double value) {
        rrfBm25Weight = value;
        return this;
    }

    public RankingProfilePayloadBuilder rrfVectorWeight(Double value) {
        rrfVectorWeight = value;
        return this;
    }

    public RankingProfilePayloadBuilder maxChunksPerDoc(Integer value) {
        maxChunksPerDoc = value;
        return this;
    }

    public RankingProfilePayloadBuilder tableBranchEnabled(Boolean value) {
        tableBranchEnabled = value;
        return this;
    }

    public RankingProfilePayloadBuilder tableBranchWeight(Double value) {
        tableBranchWeight = value;
        return this;
    }

    public RankingProfilePayloadBuilder tableBoost(Double value) {
        tableBoost = value;
        return this;
    }

    public RankingProfilePayloadBuilder tableBoostQueryTerms(List<String> value) {
        tableBoostQueryTerms = value;
        return this;
    }

    public RankingProfilePayloadBuilder headingTokenRerank(Boolean value) {
        headingTokenRerank = value;
        return this;
    }

    public RankingProfilePayloadBuilder headingVectorBoost(Double value) {
        headingVectorBoost = value;
        return this;
    }

    public RankingProfilePayloadBuilder mmrLambda(Double value) {
        mmrLambda = value;
        return this;
    }

    public RankingProfilePayloadBuilder crossEncoderEnabled(Boolean value) {
        crossEncoderEnabled = value;
        return this;
    }

    public RankingProfilePayloadBuilder crossEncoderTopN(Integer value) {
        crossEncoderTopN = value;
        return this;
    }

    public RankingProfilePayloadBuilder passageRerankEnabled(Boolean value) {
        passageRerankEnabled = value;
        return this;
    }

    public RankingProfilePayloadBuilder docAuthorityBoost(Double value) {
        docAuthorityBoost = value;
        return this;
    }

    public RankingProfilePayloadBuilder navigationPenalty(Double value) {
        navigationPenalty = value;
        return this;
    }

    public RankingProfilePayloadBuilder appendixPenalty(Double value) {
        appendixPenalty = value;
        return this;
    }

    public RankingProfilePayload build() {
        return new RankingProfilePayload(1, null, bm25Operator, rrfBm25Weight, rrfVectorWeight,
                maxChunksPerDoc, tableBranchEnabled, tableBranchWeight, tableBoost,
                tableBoostQueryTerms, headingTokenRerank, headingVectorBoost, mmrLambda,
                crossEncoderEnabled, crossEncoderTopN, passageRerankEnabled, docAuthorityBoost,
                navigationPenalty, appendixPenalty, null, null);
    }
}
