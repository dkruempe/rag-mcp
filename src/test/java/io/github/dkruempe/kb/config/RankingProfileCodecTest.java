package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RankingProfileCodecTest {

    private final RankingProfileCodec codec = new RankingProfileCodec();

    @Test
    void parsesSparseFieldsAndKeepsAbsentListsAbsent() {
        RankingProfilePayload payload = codec.parse("""
                {
                  "version": 1,
                  "bm25Operator": "OR",
                  "rrfBm25Weight": 2.0,
                  "maxChunksPerDoc": 4
                }
                """);

        KbProperties.ProductProfile profile = payload.toProfile();
        assertThat(profile.getBm25Operator()).isEqualTo("OR");
        assertThat(profile.getRrfBm25Weight()).isEqualTo(2.0);
        assertThat(profile.getMaxChunksPerDoc()).isEqualTo(4);
        assertThat(payload.anchors()).isNull();
        assertThat(payload.canonicalRules()).isNull();
        assertThat(profile.getAnchors()).isEmpty();
    }

    @Test
    void keepsAnExplicitEmptyListDistinctFromAbsent() {
        RankingProfilePayload payload = codec.parse("""
                {"version": 1, "anchors": [], "canonicalRules": []}
                """);

        assertThat(payload.anchors()).isNotNull().isEmpty();
        assertThat(payload.canonicalRules()).isNotNull().isEmpty();
        assertThat(payload.toProfile().getAnchors()).isEmpty();
    }

    @Test
    void rejectsUnknownKeysAndInvalidRanges() {
        assertThatThrownBy(() -> codec.parse("""
                {"version": 1, "unknownKey": true}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknownKey");

        assertThatThrownBy(() -> codec.parse("""
                {"version": 1, "bm25Operator": "XOR"}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AND or OR");

        assertThatThrownBy(() -> codec.parse("""
                {"version": 1, "mmrLambda": 1.5}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 0 and 1");

        assertThatThrownBy(() -> codec.parse("""
                {"version": 1, "crossEncoderTopN": 0}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1..50");
    }

    @Test
    void writesOnlyPresentFieldsAndRoundTrips() {
        RankingProfilePayload payload = codec.parse("""
                {"version": 1, "bm25Operator": "AND", "rrfBm25Weight": 1.5,
                 "anchors": [{}], "canonicalRules": []}
                """);

        String json = codec.write(payload);

        assertThat(json).contains("\"bm25Operator\":\"AND\"")
                .contains("\"anchors\":[")
                .contains("\"rrfBm25Weight\":1.5");
        assertThat(json).doesNotContain("\"tableBoost\"");
        RankingProfilePayload parsed = codec.parse(json);
        assertThat(parsed.bm25Operator()).isEqualTo("AND");
        assertThat(parsed.anchors()).hasSize(1);
        assertThat(parsed.canonicalRules()).isEmpty();
    }

    @Test
    void rejectsOversizedPayloads() {
        String padding = "x".repeat(RankingProfileCodec.MAX_BYTES);

        assertThatThrownBy(() -> codec.parse("{\"version\":1,\"label\":\"" + padding + "\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("larger than");
    }
}
