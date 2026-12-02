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

class McpExposureWarningTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(McpExposureWarning.class);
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
    void warnsWhenTokenIsEmptyAndTheHostIsNotLoopback() {
        KbProperties properties = properties("0.0.0.0", "");

        boolean warned = new McpExposureWarning(properties).warnIfExposed();

        assertThat(warned).isTrue();
        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel().toString()).isEqualTo("WARN");
        assertThat(event.getFormattedMessage())
                .contains("0.0.0.0", "KB_MCP_TOKEN", "kb.mcp.host", "ingest");
    }

    @Test
    void doesNotWarnForLoopbackEvenWithoutAToken() {
        for (String host : new String[] { "127.0.0.1", "localhost", "::1", "[::1]",
                "0:0:0:0:0:0:0:1" }) {
            assertThat(new McpExposureWarning(properties(host, "")).warnIfExposed())
                    .as("host %s", host)
                    .isFalse();
        }
        assertThat(appender.list).isEmpty();
    }

    @Test
    void doesNotWarnWhenATokenIsConfigured() {
        assertThat(new McpExposureWarning(properties("0.0.0.0", "secret-token")).warnIfExposed())
                .isFalse();
        assertThat(appender.list).isEmpty();
    }

    @Test
    void treatsUnknownAndWildcardHostsAsExternallyReachable() {
        assertThat(McpExposureWarning.isLoopback("0.0.0.0")).isFalse();
        assertThat(McpExposureWarning.isLoopback("192.0.2.20")).isFalse();
        assertThat(McpExposureWarning.isLoopback("kb.internal")).isFalse();
        assertThat(McpExposureWarning.isLoopback("")).isFalse();
        assertThat(McpExposureWarning.isLoopback("127.0.0.2")).isTrue();
    }

    private static KbProperties properties(String host, String token) {
        KbProperties properties = new KbProperties();
        properties.getMcp().setHost(host);
        properties.getMcp().setPort(8080);
        properties.getMcp().setToken(token);
        return properties;
    }
}
