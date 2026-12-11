package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.junit.jupiter.api.Test;

class ProductProfilesTest {

    @Test
    void resolvesOperatorWeightAndChunkCapFromTheProfile() {
        KbProperties properties = new KbProperties();
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setBm25Operator("OR");
        profile.setRrfBm25Weight(2.5);
        profile.setMaxChunksPerDoc(5);
        properties.getProducts().put("my-wiki", profile);

        assertThat(ProductProfiles.operator(properties, "my-wiki"))
                .contains(QueryParser.Operator.OR);
        assertThat(ProductProfiles.operator(properties, "unknown")).isEmpty();
        assertThat(ProductProfiles.bm25Weight(properties, "my-wiki")).isEqualTo(2.5);
        assertThat(ProductProfiles.maxChunksPerDoc(properties, "my-wiki")).isEqualTo(5);
        assertThat(ProductProfiles.maxChunksPerDoc(properties, "unknown")).isNull();
    }

    @Test
    void profileWeightWinsOverTheLegacyMap() {
        KbProperties properties = new KbProperties();
        properties.getSearch().getRrfBm25Weights().put("my-wiki", 9.0);
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setRrfBm25Weight(1.5);
        properties.getProducts().put("my-wiki", profile);

        assertThat(SearchWeights.bm25Weight(request("my-wiki"), properties)).isEqualTo(1.5);
        assertThat(SearchWeights.bm25Weight(request("legacy"), properties)).isEqualTo(1.0);
        KbProperties.ProductProfile effectiveProfile = new KbProperties.ProductProfile();
        effectiveProfile.setBm25Operator("OR");
        effectiveProfile.setRrfBm25Weight(3.5);
        effectiveProfile.setMaxChunksPerDoc(6);
        EffectiveProductProfile effective = new EffectiveProductProfile("my-wiki", "my-wiki",
                null, effectiveProfile);
        assertThat(SearchWeights.bm25Weight(request("my-wiki"), properties, effective))
                .isEqualTo(3.5);
        assertThat(ProductProfiles.operator(effectiveProfile)).contains(
                org.apache.lucene.queryparser.classic.QueryParser.Operator.OR);
        assertThat(ProductProfiles.maxChunksPerDoc(effectiveProfile)).isEqualTo(6);
    }

    @Test
    void conditionsCombineAllAnyAndUnless() {
        assertThat(ProductProfiles.matches(
                List.of("brightness", "light"), List.of(), List.of(),
                "How do I set brightness on a light?")).isTrue();
        assertThat(ProductProfiles.matches(
                List.of("brightness", "light"), List.of(), List.of(),
                "How do I set brightness?")).isFalse();
        assertThat(ProductProfiles.matches(
                List.of(), List.of("install", "setup"), List.of(),
                "Where is the setup guide?")).isTrue();
        assertThat(ProductProfiles.matches(
                List.of(), List.of("install", "setup"), List.of(),
                "Where is the upgrade guide?")).isFalse();
        assertThat(ProductProfiles.matches(
                List.of("volume"), List.of(), List.of("bind"),
                "What is a bind mount and volume?")).isFalse();
        // A half-configured rule (no when/whenAny) never applies.
        assertThat(ProductProfiles.matches(List.of(), List.of(), List.of("x"), "x")).isFalse();
    }

    @Test
    void bareAnchorDefaultsToATitleBoostAndExplicitFieldsWin() {
        KbProperties.AnchorRule bare = new KbProperties.AnchorRule();
        assertThat(ProductProfiles.titleBoost(bare))
                .isEqualTo(ProductProfiles.DEFAULT_TITLE_BOOST);

        KbProperties.AnchorRule headingOnly = new KbProperties.AnchorRule();
        headingOnly.setHeadingBoost(40.0f);
        assertThat(ProductProfiles.titleBoost(headingOnly)).isZero();

        KbProperties.AnchorRule explicit = new KbProperties.AnchorRule();
        explicit.setTitleBoost(12.0f);
        assertThat(ProductProfiles.titleBoost(explicit)).isEqualTo(12.0f);
    }

    @Test
    void rejectsInvalidOperatorValues() {
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> profile.setBm25Operator("XOR"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AND or OR");
    }

    private static SearchRequest request(String product) {
        return new SearchRequest("How do I install the tool?", 5, "keyword", product,
                "en", null, 200);
    }
}
