package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
    void defaultDbUrlIsDerivedFromTheResolvedHome(@TempDir Path home) {
        String url = KbRuntime.resolveDbUrl(new String[] {"--kb.home=" + home});

        assertThat(url).isEqualTo("jdbc:derby:" + home + "/derby/kb;create=true");
        assertThat(KbRuntime.isDerbyUrl(url)).isTrue();
    }

    @Test
    void additionalConfigCanSelectH2ForThePreSpringGuard(@TempDir Path home) throws Exception {
        Path config = home.resolve("kb-extra.yml");
        Files.writeString(config, """
                kb:
                  db:
                    url: jdbc:h2:file:/tmp/kb-h2;AUTO_SERVER=TRUE
                """);

        String url = KbRuntime.resolveDbUrl(new String[] {
                "--kb.home=" + home,
                "--spring.config.additional-location=file:" + config});

        assertThat(url).isEqualTo("jdbc:h2:file:/tmp/kb-h2;AUTO_SERVER=TRUE");
        assertThat(KbRuntime.isDerbyUrl(url)).isFalse();
    }

    @Test
    void additionalConfigPlaceholdersResolveFromHome(@TempDir Path home) throws Exception {
        Path config = home.resolve("kb-placeholder.yml");
        Files.writeString(config, """
                kb:
                  db:
                    url: ${KB_DB_URL:jdbc:derby:${kb.home}/derby/kb;create=true}
                """);

        String url = KbRuntime.resolveDbUrl(new String[] {
                "--kb.home=" + home,
                "--spring.config.additional-location=file:" + config});

        assertThat(url).isEqualTo("jdbc:derby:" + home + "/derby/kb;create=true");
    }

    @Test
    void mcpPathDefaultsToSlashMcpAndAcceptsFlagAndEnvironment() {
        assertThat(KbRuntime.resolveMcpPath(new String[] {})).isEqualTo("/mcp");
        assertThat(KbRuntime.resolveMcpPath(new String[] {"--kb.mcp.path=api/mcp/"}))
                .isEqualTo("/api/mcp");
        assertThat(KbRuntime.resolveMcpPath(new String[] {"--kb.mcp.path="})).isEqualTo("/mcp");

        String previous = System.getProperty("KB_MCP_PATH");
        System.setProperty("KB_MCP_PATH", "/env/mcp");
        try {
            assertThat(KbRuntime.resolveMcpPath(new String[] {})).isEqualTo("/env/mcp");
            assertThat(KbRuntime.resolveMcpPath(new String[] {"--kb.mcp.path=/flag/mcp"}))
                    .isEqualTo("/flag/mcp");
        } finally {
            if (previous == null) {
                System.clearProperty("KB_MCP_PATH");
            } else {
                System.setProperty("KB_MCP_PATH", previous);
            }
        }
    }

    @Test
    void mcpPathCanComeFromAdditionalConfigWithPlaceholders(@TempDir Path home) throws Exception {
        Path config = home.resolve("kb-path.yml");
        Files.writeString(config, """
                kb:
                  mcp:
                    path: /tenant/mcp
                """);

        assertThat(KbRuntime.resolveMcpPath(new String[] {
                "--kb.home=" + home,
                "--spring.config.additional-location=file:" + config}))
                .isEqualTo("/tenant/mcp");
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
