package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

class EvalReportTest {

    private static final EvalReport.CorpusFingerprint CORPUS = new EvalReport.CorpusFingerprint(
            205L, 35_837L, 9_123L, 35_800L, 42L, 7L, "2026-11-01T12:00:00Z", 5,
            "0.1.0", "abc1234", "multilingual-e5-base",
            "mmarco-mMiniLMv2-L12-H384-v1", List.of("spring-batch"));

    @Test
    void serializesFingerprintAsAdditiveJson() throws Exception {
        ObjectMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

        String json = mapper.writeValueAsString(report(CORPUS));

        assertThat(json)
                .contains("\"generatedAt\"")
                .contains("\"recallAtK\"")
                .contains("\"corpus\" : {")
                .contains("\"documents\" : 205")
                .contains("\"chunks\" : 35837")
                .contains("\"sections\" : 9123")
                .contains("\"indexedChunks\" : 35800")
                .contains("\"derbyRev\" : 42")
                .contains("\"indexGeneration\" : 7")
                .contains("\"schemaVersion\" : 5")
                .contains("\"appVersion\" : \"0.1.0\"")
                .contains("\"commit\" : \"abc1234\"")
                .contains("\"embeddingModel\" : \"multilingual-e5-base\"")
                .contains("\"rerankModel\" : \"mmarco-mMiniLMv2-L12-H384-v1\"")
                .contains("\"rerankProducts\" : [ \"spring-batch\" ]");
    }

    @Test
    void serializesTableMetricsUnwrappedAtTopLevel() throws Exception {
        EvalReport.TableMetrics table = new EvalReport.TableMetrics(
                10, 0.5, 11, 0.55, 12, 0.6, 7, 20,
                List.of(1L, 2L), List.of(new EvalReport.TargetAnchor("a.pdf", "Section", List.of("X"))),
                List.of(), 9, 0.45, 8, 0.4,
                "38095:207:10339:abc", "abc", "def", true, 0.0, 5.0, 0.4, 20, 0.002,
                12, 20, 15, true, null, null, false);
        EvalReport report = new EvalReport("2026-11-08T00:00:00Z", "questions.yaml", 10,
                "hybrid", false, 20, 20, 0, 1.0, 1.0, 1.0, 1.0, 5, 12, 0, 1, 1, 0, 0,
                List.of(), List.of(), table, CORPUS);

        String json = new ObjectMapper().writeValueAsString(report);
        assertThat(json)
                .contains("\"table_section_term_count\":12")
                .contains("\"table_target_total\":20")
                .contains("\"corpus_content_sha256\":\"abc\"")
                .contains("\"table_branch_enabled\":true");
    }

    @Test
    void legacyJsonWithoutFingerprintStillDeserializes() throws Exception {
        String legacy = """
                {
                  "generatedAt": "2026-10-26T00:00:00Z",
                  "evalFile": "questions.yaml",
                  "topK": 10,
                  "mode": "hybrid",
                  "ignoreProduct": false,
                  "totalQuestions": 1,
                  "validQuestions": 1,
                  "invalidQuestions": 0,
                  "recallAtK": 1.0,
                  "mrrAtK": 1.0,
                  "strictRecallAtK": 1.0,
                  "strictMrrAtK": 1.0,
                  "p50LatencyMs": 5,
                  "p95LatencyMs": 12,
                  "warmupMs": 0,
                  "citationChecked": 1,
                  "citationResolvable": 1,
                  "termChecked": 0,
                  "termMatched": 0,
                  "categories": [],
                  "results": []
                }
                """;

        EvalReport report = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build()
                .readValue(legacy, EvalReport.class);

        assertThat(report.mrrAtK()).isEqualTo(1.0);
        assertThat(report.corpus()).isNull();
    }

    @Test
    void compatibilityConstructorLeavesFingerprintNull() {
        EvalReport report = new EvalReport("2026-10-26T00:00:00Z", "questions.yaml", 10,
                "hybrid", false, 1, 1, 0, 1.0, 1.0, 1.0, 1.0, 5, 12, 0, 1, 1, 0, 0,
                List.of(), List.of());

        assertThat(report.corpus()).isNull();
        assertThat(report.renderMarkdown()).doesNotContain("- Corpus:");
    }

    @Test
    void markdownRendersFingerprintAndDisabledRerank() {
        assertThat(report(CORPUS).renderMarkdown())
                .contains("- Corpus: 205 documents, 35837 chunks, 9123 sections")
                .contains("- Index: generation 7, watermark 42, indexed chunks 35800")
                .contains("updated 2026-11-01T12:00:00Z")
                .contains("- Schema: v5, app 0.1.0, commit abc1234")
                .contains("- Models: embedding multilingual-e5-base, "
                        + "rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)");

        EvalReport.CorpusFingerprint noRerank = new EvalReport.CorpusFingerprint(
                1L, 2L, 3L, 2L, 4L, 5L, null, 5, null, null, null, null, List.of());
        assertThat(report(noRerank).renderMarkdown())
                .contains("- Schema: v5, app unknown, commit unknown")
                .contains(", rerank disabled");
    }

    private static EvalReport report(EvalReport.CorpusFingerprint corpus) {
        return new EvalReport("2026-11-02T00:00:00Z", "questions.yaml", 10, "hybrid", false,
                1, 1, 0, 1.0, 0.9, 1.0, 0.9, 5, 12, 0, 1, 1, 0, 0,
                List.of(), List.of(), corpus);
    }
}
