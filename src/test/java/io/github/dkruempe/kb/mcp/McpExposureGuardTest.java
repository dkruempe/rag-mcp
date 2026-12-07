package io.github.dkruempe.kb.mcp;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpExposureGuardTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(McpExposureGuard.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
    }

    @Test
    void refusesToExposeAnUnauthenticatedEndpointOnANonLoopbackHost() {
        KbProperties properties = properties("0.0.0.0", "");

        assertThatThrownBy(() -> new McpExposureGuard(properties).enforce())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("0.0.0.0")
                .hasMessageContaining("KB_MCP_TOKEN")
                .hasMessageContaining("allow-unauthenticated")
                .hasMessageNotContaining("secret");
        // The token is absent here; more importantly the guard never logs one.
        assertThat(appender.list).isEmpty();
    }

    @Test
    void allowsAnExplicitOptOutButWarns() {
        KbProperties properties = properties("0.0.0.0", "");
        properties.getMcp().setAllowUnauthenticated(true);

        boolean exposed = new McpExposureGuard(properties).enforce();

        assertThat(exposed).isTrue();
        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel().toString()).isEqualTo("WARN");
        assertThat(event.getFormattedMessage())
                .contains("0.0.0.0", "allow-unauthenticated", "ingest");
    }

    @Test
    void allowsLoopbackWithoutAToken() {
        for (String host : new String[] { "127.0.0.1", "localhost", "::1", "[::1]",
                "0:0:0:0:0:0:0:1" }) {
            assertThatCode(() -> new McpExposureGuard(properties(host, "")).enforce())
                    .as("host %s", host)
                    .doesNotThrowAnyException();
        }
        assertThat(appender.list).isEmpty();
    }

    @Test
    void allowsANonLoopbackHostWithAToken() {
        assertThatCode(() -> new McpExposureGuard(properties("0.0.0.0", "secret-token"))
                .enforce()).doesNotThrowAnyException();
        assertThat(appender.list).isEmpty();
    }

    @Test
    void validatesABoundEnvironmentBeforeTheWebServerStarts() {
        org.springframework.mock.env.MockEnvironment exposed =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("kb.mcp.host", "0.0.0.0")
                        .withProperty("kb.mcp.port", "8080")
                        .withProperty("kb.mcp.token", "");
        assertThatThrownBy(() -> McpExposureGuard.validate(exposed))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Refusing to start");

        org.springframework.mock.env.MockEnvironment serverOverride =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("kb.mcp.host", "127.0.0.1")
                        .withProperty("server.address", "0.0.0.0");
        assertThatThrownBy(() -> McpExposureGuard.validate(serverOverride))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("0.0.0.0");

        org.springframework.mock.env.MockEnvironment loopback =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("kb.mcp.host", "127.0.0.1");
        assertThatCode(() -> McpExposureGuard.validate(loopback)).doesNotThrowAnyException();

        org.springframework.mock.env.MockEnvironment allowed =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("kb.mcp.host", "0.0.0.0")
                        .withProperty("kb.mcp.allow-unauthenticated", "true");
        assertThatCode(() -> McpExposureGuard.validate(allowed)).doesNotThrowAnyException();
    }

    @Test
    void treatsUnknownAndWildcardHostsAsExternallyReachable() {
        assertThat(McpExposureGuard.isLoopback("0.0.0.0")).isFalse();
        assertThat(McpExposureGuard.isLoopback("192.0.2.20")).isFalse();
        assertThat(McpExposureGuard.isLoopback("kb.internal")).isFalse();
        assertThat(McpExposureGuard.isLoopback("")).isFalse();
        assertThat(McpExposureGuard.isLoopback("127.0.0.2")).isTrue();
    }

    private static KbProperties properties(String host, String token) {
        KbProperties properties = new KbProperties();
        properties.getMcp().setHost(host);
        properties.getMcp().setPort(8080);
        properties.getMcp().setToken(token);
        return properties;
    }
}
