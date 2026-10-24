package org.example.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.example.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;

class ZeroHitDiagnosisTest {

    @Test
    void reportsEmptyIndexWhenNoDocumentsExist() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(0, request("lock table", null, "hybrid"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.EMPTY_INDEX);
        assertThat(diagnosis.suggestions()).containsExactly(
                "Ingest documents before searching (run batch mode for a source).");
    }

    @Test
    void reportsFilterMismatchWhenAFilterIsSet() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(
                10, request("lock table", "ibm_internal", "keyword"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.FILTER_MISMATCH);
        assertThat(diagnosis.suggestions())
                .contains("Remove the product, lang or license_tag filter and search again.")
                .doesNotContain("Retry with mode=keyword to force exact BM25 matching.");
    }

    @Test
    void reportsTooSpecificQueryAndSuggestsKeywordProductAndShortening() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(10, request("lock table", null, "hybrid"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.QUERY_TOO_SPECIFIC);
        assertThat(diagnosis.suggestions())
                .contains("Retry with mode=keyword to force exact BM25 matching.",
                        "Add a product name such as db2, cics, cobol, zos or spring-boot.",
                        "Shorten the query to the essential terms or use one exact identifier "
                                + "such as SQLCODE -803.");
    }

    @Test
    void diagnosisIsDeterministic() {
        SearchRequest request = request("very specific phrase", null, "hybrid");

        assertThat(ZeroHitDiagnosis.diagnose(10, request))
                .isEqualTo(ZeroHitDiagnosis.diagnose(10, request));
    }

    private static SearchRequest request(String query, String licenseTag, String mode) {
        return new SearchRequest(query, 5, mode, null, null, licenseTag, 200);
    }
}
