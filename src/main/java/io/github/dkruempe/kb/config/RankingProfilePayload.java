package io.github.dkruempe.kb.config;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Sparse JSON payload for one product ranking profile.
 *
 * <p>Every field is nullable so "absent" (inherit YAML/global) is distinct from
 * an explicit empty list or {@code false}. The record is the wire format stored
 * in {@code ranking_profile.profile_json}; it is intentionally separate from
 * {@link KbProperties.ProductProfile}, whose list setters turn {@code null} into
 * an empty list.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RankingProfilePayload(
        Integer version,
        String label,
        String bm25Operator,
        Double rrfBm25Weight,
        Double rrfVectorWeight,
        Integer maxChunksPerDoc,
        Boolean tableBranchEnabled,
        Double tableBranchWeight,
        Double tableBoost,
        List<String> tableBoostQueryTerms,
        Boolean headingTokenRerank,
        Double headingVectorBoost,
        Double mmrLambda,
        Boolean crossEncoderEnabled,
        Integer crossEncoderTopN,
        Boolean passageRerankEnabled,
        Double docAuthorityBoost,
        Double navigationPenalty,
        Double appendixPenalty,
        List<KbProperties.AnchorRule> anchors,
        List<KbProperties.ProductCanonicalRule> canonicalRules) {

    public RankingProfilePayload {
        version = version == null ? 1 : version;
        tableBoostQueryTerms = tableBoostQueryTerms == null
                ? null : List.copyOf(tableBoostQueryTerms);
        anchors = anchors == null ? null : List.copyOf(anchors);
        canonicalRules = canonicalRules == null ? null : List.copyOf(canonicalRules);
    }

    /** Full payload for showing the effective profile in the admin UI. */
    public static RankingProfilePayload from(KbProperties.ProductProfile profile) {
        if (profile == null) {
            return new RankingProfilePayload(1, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null,
                    null);
        }
        return new RankingProfilePayload(1, profile.getLabel(), profile.getBm25Operator(),
                profile.getRrfBm25Weight(), profile.getRrfVectorWeight(),
                profile.getMaxChunksPerDoc(), profile.getTableBranchEnabled(),
                profile.getTableBranchWeight(), profile.getTableBoost(),
                profile.getTableBoostQueryTerms(), profile.getHeadingTokenRerank(),
                profile.getHeadingVectorBoost(), profile.getMmrLambda(),
                profile.getCrossEncoderEnabled(), profile.getCrossEncoderTopN(),
                profile.getPassageRerankEnabled(), profile.getDocAuthorityBoost(),
                profile.getNavigationPenalty(), profile.getAppendixPenalty(),
                profile.getAnchors(), profile.getCanonicalRules());
    }

    /**
     * Applies the override to a fresh profile. Only non-null fields are set, so
     * list presence is preserved: {@code null} inherits, an empty list clears.
     * The setters validate ranges and values.
     */
    public KbProperties.ProductProfile toProfile() {
        if (version == null || version != 1) {
            throw new IllegalArgumentException("Unsupported ranking profile version: " + version);
        }
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        mergeInto(profile);
        return profile;
    }

    /** Applies only the present fields to an existing profile (DB over YAML). */
    public void mergeInto(KbProperties.ProductProfile profile) {
        if (version == null || version != 1) {
            throw new IllegalArgumentException("Unsupported ranking profile version: " + version);
        }
        if (label != null) {
            profile.setLabel(label);
        }
        if (bm25Operator != null) {
            profile.setBm25Operator(bm25Operator);
        }
        if (rrfBm25Weight != null) {
            profile.setRrfBm25Weight(rrfBm25Weight);
        }
        if (rrfVectorWeight != null) {
            profile.setRrfVectorWeight(rrfVectorWeight);
        }
        if (maxChunksPerDoc != null) {
            profile.setMaxChunksPerDoc(maxChunksPerDoc);
        }
        if (tableBranchEnabled != null) {
            profile.setTableBranchEnabled(tableBranchEnabled);
        }
        if (tableBranchWeight != null) {
            profile.setTableBranchWeight(tableBranchWeight);
        }
        if (tableBoost != null) {
            profile.setTableBoost(tableBoost);
        }
        if (tableBoostQueryTerms != null) {
            profile.setTableBoostQueryTerms(tableBoostQueryTerms);
        }
        if (headingTokenRerank != null) {
            profile.setHeadingTokenRerank(headingTokenRerank);
        }
        if (headingVectorBoost != null) {
            profile.setHeadingVectorBoost(headingVectorBoost);
        }
        if (mmrLambda != null) {
            profile.setMmrLambda(mmrLambda);
        }
        if (crossEncoderEnabled != null) {
            profile.setCrossEncoderEnabled(crossEncoderEnabled);
        }
        if (crossEncoderTopN != null) {
            profile.setCrossEncoderTopN(crossEncoderTopN);
        }
        if (passageRerankEnabled != null) {
            profile.setPassageRerankEnabled(passageRerankEnabled);
        }
        if (docAuthorityBoost != null) {
            profile.setDocAuthorityBoost(docAuthorityBoost);
        }
        if (navigationPenalty != null) {
            profile.setNavigationPenalty(navigationPenalty);
        }
        if (appendixPenalty != null) {
            profile.setAppendixPenalty(appendixPenalty);
        }
        if (anchors != null) {
            profile.setAnchors(anchors);
        }
        if (canonicalRules != null) {
            profile.setCanonicalRules(canonicalRules);
        }
    }
}
