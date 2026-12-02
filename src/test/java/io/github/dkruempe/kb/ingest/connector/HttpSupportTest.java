package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class HttpSupportTest {

    @Test
    void readBoundedReturnsBodiesUnderTheLimit() throws Exception {
        InputStream input = new ByteArrayInputStream(
                "0123456789".getBytes(StandardCharsets.UTF_8));

        assertThat(HttpSupport.readBounded(input, 10, "test body"))
                .isEqualTo("0123456789".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readBoundedRejectsBodiesOverTheLimit() {
        InputStream input = new ByteArrayInputStream(
                "01234567890123456789".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> HttpSupport.readBounded(input, 10, "test body"))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("10-byte limit");
    }

    @Test
    void safeUrlDropsUserinfoQueryAndFragment() {
        assertThat(HttpSupport.safeUrl(
                "https://user:pass@example.com:8443/docs/page?token=secret#frag"))
                .isEqualTo("https://example.com:8443/docs/page");
    }

    @Test
    void safeUrlMarksUnparseableUrls() {
        assertThat(HttpSupport.safeUrl("not a url")).isEqualTo("<invalid-url>");
    }

    @Test
    void safeUrlDoesNotEchoThePathOfAHostlessHttpUrl() {
        assertThat(HttpSupport.safeUrl("https:///etc/passwd")).isEqualTo("<invalid-url>");
        assertThat(HttpSupport.safeUrl("http://?token=secret")).isEqualTo("<invalid-url>");
    }

    @Test
    void sameOriginIgnoresPathAndWwwPrefix() {
        assertThat(HttpSupport.sameOrigin(
                URI.create("https://example.com/a"),
                URI.create("https://example.com/b"))).isTrue();
        assertThat(HttpSupport.sameOrigin(
                URI.create("https://www.example.com/a"),
                URI.create("https://example.com/b"))).isTrue();
    }

    @Test
    void sameOriginRejectsDifferentHostPortAndScheme() {
        assertThat(HttpSupport.sameOrigin(
                URI.create("https://example.com/a"),
                URI.create("https://other.example.com/a"))).isFalse();
        assertThat(HttpSupport.sameOrigin(
                URI.create("https://example.com/a"),
                URI.create("https://example.com:8443/a"))).isFalse();
        assertThat(HttpSupport.sameOrigin(
                URI.create("http://example.com/a"),
                URI.create("https://example.com/a"))).isFalse();
    }

    @Test
    void retryAfterIsCappedAtTenSeconds() {
        assertThat(HttpSupport.retryAfterMillis("86400", 1)).isEqualTo(10_000L);
    }

    @Test
    void retryAfterFallsBackToBackoffWhenAbsent() {
        assertThat(HttpSupport.retryAfterMillis(null, 2)).isEqualTo(1_000L);
        assertThat(HttpSupport.retryAfterMillis("", 3)).isEqualTo(1_500L);
    }
}
