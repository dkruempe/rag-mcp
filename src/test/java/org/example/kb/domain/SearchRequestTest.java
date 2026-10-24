package org.example.kb.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SearchRequestTest {

    @Test
    void normalizesCompatibilityCharactersBeforeSearch() {
        SearchRequest request = request("  \uFB01le  ");

        assertThat(request.query()).isEqualTo("file");
    }

    @Test
    void stripsSurroundingWhitespace() {
        SearchRequest request = request("  LOCK TABLE  ");

        assertThat(request.query()).isEqualTo("LOCK TABLE");
    }

    @Test
    void truncatesQueryToMaximumLength() {
        SearchRequest request = request("a".repeat(SearchRequest.MAX_QUERY_LENGTH + 100));

        assertThat(request.query()).hasSize(SearchRequest.MAX_QUERY_LENGTH);
    }

    @Test
    void normalizesLicenseTagAndTreatsBlankAsAbsent() {
        assertThat(request("lock", " ibm_internal ").licenseTag()).isEqualTo("IBM_INTERNAL");
        assertThat(request("lock", "  ").licenseTag()).isNull();
    }

    @Test
    void rejectsBlankQuery() {
        assertThatThrownBy(() -> request("   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("query must not be blank");
        assertThatThrownBy(() -> request("\u00A0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("query must not be blank");
    }

    private static SearchRequest request(String query) {
        return request(query, null);
    }

    private static SearchRequest request(String query, String licenseTag) {
        return new SearchRequest(query, 5, "keyword", null, null, licenseTag, 200);
    }
}
