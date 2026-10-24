package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class KbRuntimeTest {

    @Test
    void acceptsEveryKnownMode() {
        for (String mode : KbRuntime.knownModes()) {
            assertThat(KbRuntime.validateMode(mode)).as(mode).isEmpty();
        }
    }

    @Test
    void rejectsUnknownMode() {
        assertThat(KbRuntime.validateMode("web")).hasValueSatisfying(error -> {
            assertThat(error).contains("Unknown mode 'web'");
            assertThat(error).contains("status", "doctor");
        });
    }

    @Test
    void rejectsMissingMode() {
        assertThat(KbRuntime.validateMode(null)).isPresent();
        assertThat(KbRuntime.validateMode(" ")).isPresent();
    }

    @Test
    void stdioModeRequiresStdioTransport() {
        assertThat(KbRuntime.validateStdio("stdio", "streamable-http")).hasValueSatisfying(error -> {
            assertThat(error).contains("requires transport 'stdio'");
            assertThat(error).contains("--kb.mcp.transport=stdio");
        });
        assertThat(KbRuntime.validateStdio("stdio", null)).isPresent();
        assertThat(KbRuntime.validateStdio("stdio", "stdio")).isEmpty();
        assertThat(KbRuntime.validateStdio("serve", "streamable-http")).isEmpty();
    }

    @Test
    void transportFlagWinsOverEnvironment() {
        assertThat(KbRuntime.resolveTransport(new String[] {"--kb.mcp.transport=stdio"}))
                .isEqualTo("stdio");
    }

    @Test
    void onlyServeStartsAWebServer() {
        assertThat(KbRuntime.isWebMode("serve")).isTrue();
        for (String mode : KbRuntime.knownModes()) {
            if (!"serve".equals(mode)) {
                assertThat(KbRuntime.isWebMode(mode)).as(mode).isFalse();
            }
        }
        assertThat(KbRuntime.isWebMode("unknown")).isFalse();
    }
}
