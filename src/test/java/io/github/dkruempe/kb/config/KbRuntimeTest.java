package io.github.dkruempe.kb.config;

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
    void resolvesPiLabelsFlagAndTreatsMissingOrEmptyAsDisabled() {
        assertThat(KbRuntime.resolvePiLabels(
                new String[] {"--kb.eval.pi-labels=data/eval/pi-sample.csv"}))
                .isEqualTo("data/eval/pi-sample.csv");
        assertThat(KbRuntime.resolvePiLabels(new String[] {"--kb.eval.pi-labels="}))
                .isEmpty();

        String previous = System.getProperty("KB_PI_LABELS");
        System.clearProperty("KB_PI_LABELS");
        try {
            assertThat(KbRuntime.resolvePiLabels(new String[] {})).isEmpty();
        } finally {
            if (previous != null) {
                System.setProperty("KB_PI_LABELS", previous);
            }
        }
    }

    @Test
    void recognisesDerbyUrlsIncludingTheImplicitDefault() {
        assertThat(KbRuntime.isDerbyUrl(null)).isTrue();
        assertThat(KbRuntime.isDerbyUrl(" ")).isTrue();
        assertThat(KbRuntime.isDerbyUrl("jdbc:derby:./data/derby/kb;create=true")).isTrue();
        assertThat(KbRuntime.isDerbyUrl("jdbc:derby://localhost:1527/kb")).isTrue();
        assertThat(KbRuntime.isDerbyUrl("jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE")).isFalse();
    }

    @Test
    void dbUrlFlagWinsAndSelectsTheBackend() {
        String h2 = KbRuntime.resolveDbUrl(
                new String[] {"--kb.db.url=jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE"});
        assertThat(h2).isEqualTo("jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE");
        assertThat(KbRuntime.isDerbyUrl(h2)).isFalse();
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
