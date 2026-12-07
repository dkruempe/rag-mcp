package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;


class McpHttpConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @EnableConfigurationProperties(KbProperties.class)
    static class PropertiesConfig {
    }

    @Test
    void bindsDefaultSessionTimings() {
        runner.run(context -> {
            KbProperties.Mcp mcp = context.getBean(KbProperties.class).getMcp();
            assertThat(mcp.getKeepAliveSeconds()).isEqualTo(30);
            assertThat(mcp.getSessionSweepSeconds()).isEqualTo(1800);
            assertThat(mcp.keepAliveInterval()).hasSeconds(30);
            assertThat(mcp.sessionSweepInterval()).hasSeconds(1800);
        });
    }

    @Test
    void bindsSessionTimingOverrides() {
        runner.withPropertyValues(
                "kb.mcp.keep-alive-seconds=45",
                "kb.mcp.session-sweep-seconds=60")
                .run(context -> {
                    KbProperties.Mcp mcp = context.getBean(KbProperties.class).getMcp();
                    assertThat(mcp.getKeepAliveSeconds()).isEqualTo(45);
                    assertThat(mcp.getSessionSweepSeconds()).isEqualTo(60);
                    assertThat(mcp.keepAliveInterval()).hasSeconds(45);
                    assertThat(mcp.sessionSweepInterval()).hasSeconds(60);
                });
    }

    @Test
    void zeroAndNegativeValuesDisableTheSchedulers() {
        KbProperties properties = new KbProperties();
        properties.getMcp().setKeepAliveSeconds(0);
        properties.getMcp().setSessionSweepSeconds(-1);

        assertThat(properties.getMcp().keepAliveInterval()).isNull();
        assertThat(properties.getMcp().sessionSweepInterval()).isNull();
    }

    @Test
    void transportProviderIsStateless() {
        var provider = new McpHttpConfiguration().mcpTransportProvider(new KbProperties());
        try {
            assertThat(provider)
                    .isInstanceOf(
                            io.modelcontextprotocol.server.transport
                                    .HttpServletStatelessServerTransport.class);
        } finally {
            provider.destroy();
        }
    }

}
