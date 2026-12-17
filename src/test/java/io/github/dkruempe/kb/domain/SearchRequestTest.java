package io.github.dkruempe.kb.domain;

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

    @Test
    void clampsOffsetToSupportedWindow() {
        assertThat(request("lock", 5, -3, null).offset()).isZero();
        assertThat(request("lock", 5, SearchRequest.MAX_OFFSET + 500, null).offset())
                .isEqualTo(SearchRequest.MAX_OFFSET);
        assertThat(request("lock", 5, 17, null).offset()).isEqualTo(17);
    }

    @Test
    void retrievalSizeCoversTheRequestedPageButNeverExceedsTheResultCap() {
        assertThat(request("lock", 5, 0, null).retrievalSize()).isEqualTo(5);
        assertThat(request("lock", 2, 2, null).retrievalSize()).isEqualTo(4);
        assertThat(request("lock", 20, SearchRequest.MAX_OFFSET, null).retrievalSize())
                .isEqualTo(SearchRequest.MAX_RESULTS);
    }

    @Test
    void retrievalHeadSizeNeverDropsBelowTheAnswerabilityWindow() {
        assertThat(request("lock", 5, 0, null).retrievalHeadSize()).isEqualTo(10);
        assertThat(request("lock", 2, 2, null).retrievalHeadSize()).isEqualTo(10);
        assertThat(request("lock", 5, 10, null).retrievalHeadSize()).isEqualTo(15);
        assertThat(request("lock", 20, SearchRequest.MAX_OFFSET, null).retrievalHeadSize())
                .isEqualTo(SearchRequest.MAX_RESULTS);
    }

    @Test
    void withAnswerabilityHeadWidensTheWindowAndKeepsThePageOffset() {
        SearchRequest narrow = request("lock", 5, 3, "11.5");
        SearchRequest widened = narrow.withAnswerabilityHead();

        assertThat(widened.retrievalSize()).isEqualTo(10);
        assertThat(widened.offset()).isEqualTo(3);
        assertThat(widened.topK()).isEqualTo(7);
        assertThat(widened.version()).isEqualTo("11.5");
        assertThat(widened.query()).isEqualTo("lock");

        SearchRequest alreadyWide = request("lock", 10, 0, null);
        assertThat(alreadyWide.withAnswerabilityHead()).isSameAs(alreadyWide);
    }

    @Test
    void normalizesVersionAndTreatsBlankAsAbsent() {
        assertThat(request("lock", 5, 0, "  11.5 ").version()).isEqualTo("11.5");
        assertThat(request("lock", 5, 0, "   ").version()).isNull();
    }

    @Test
    void truncatesVersionToMaximumLength() {
        String version = request("lock", 5, 0, "v".repeat(SearchRequest.MAX_VERSION_LENGTH + 10))
                .version();

        assertThat(version).hasSize(SearchRequest.MAX_VERSION_LENGTH);
    }

    @Test
    void compatibilityConstructorKeepsFirstPageWithoutVersion() {
        SearchRequest request = new SearchRequest("lock", 5, "keyword", null, null, null, 200);

        assertThat(request.offset()).isZero();
        assertThat(request.version()).isNull();
        assertThat(request.retrievalSize()).isEqualTo(5);
    }

    private static SearchRequest request(String query) {
        return request(query, null);
    }

    private static SearchRequest request(String query, String licenseTag) {
        return new SearchRequest(query, 5, "keyword", null, null, licenseTag, 200);
    }

    private static SearchRequest request(String query, int topK, int offset, String version) {
        return new SearchRequest(query, topK, "keyword", null, null, null, 200, offset, version);
    }
}
