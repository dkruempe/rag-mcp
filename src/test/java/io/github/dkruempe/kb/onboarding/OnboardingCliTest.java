package io.github.dkruempe.kb.onboarding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OnboardingCliTest {

    @TempDir
    Path home;

    @Test
    void initCreatesLayoutConfigAndDemoCorpus() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        int exit = OnboardingCli.init(home, "127.0.0.1", 8080, printStream(output));

        assertThat(exit).isZero();
        for (String directory : List.of("derby", "lucene", "raw", "logs", "backup", "models")) {
            assertThat(home.resolve(directory)).as(directory).isDirectory();
        }
        Path config = home.resolve(OnboardingCli.CONFIG_FILE);
        assertThat(config).isRegularFile();
        String yaml = Files.readString(config, StandardCharsets.UTF_8);
        assertThat(yaml).contains("kind: HTML_DIR");
        assertThat(yaml).contains("name: demo");
        assertThat(yaml).contains("baseUri: \"" + home.toAbsolutePath().normalize()
                + "/" + OnboardingCli.DEMO_DIR + "\"");

        try (var demos = Files.list(home.resolve(OnboardingCli.DEMO_DIR))) {
            assertThat(demos.filter(Files::isRegularFile).count()).isEqualTo(3);
        }
        assertThat(home.resolve(OnboardingCli.DEMO_DIR).resolve("getting-started.html"))
                .isRegularFile();
        assertThat(home.resolve(OnboardingCli.DEMO_DIR).resolve("search-basics.html"))
                .isRegularFile();
        assertThat(home.resolve(OnboardingCli.DEMO_DIR).resolve("operations.html"))
                .isRegularFile();

        String text = output.toString(StandardCharsets.UTF_8);
        assertThat(text).contains("Next steps");
        assertThat(text).contains("--kb.mode=batch");
        assertThat(text).contains("--kb.mode=probe");
        assertThat(text).contains("--kb.mode=connect");
    }

    @Test
    void initIsIdempotentAndNeverOverwrites() throws Exception {
        assertThat(OnboardingCli.init(home, "127.0.0.1", 8080, printStream(
                new ByteArrayOutputStream()))).isZero();

        Path config = home.resolve(OnboardingCli.CONFIG_FILE);
        Path demo = home.resolve(OnboardingCli.DEMO_DIR).resolve("operations.html");
        Files.writeString(config, "# local edit\n", StandardCharsets.UTF_8);
        Files.writeString(demo, "local demo edit", StandardCharsets.UTF_8);
        long demoFiles;
        try (var files = Files.list(home.resolve(OnboardingCli.DEMO_DIR))) {
            demoFiles = files.filter(Files::isRegularFile).count();
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exit = OnboardingCli.init(home, "127.0.0.1", 8080, printStream(output));

        assertThat(exit).isZero();
        assertThat(Files.readString(config, StandardCharsets.UTF_8)).isEqualTo("# local edit\n");
        assertThat(Files.readString(demo, StandardCharsets.UTF_8)).isEqualTo("local demo edit");
        try (var files = Files.list(home.resolve(OnboardingCli.DEMO_DIR))) {
            assertThat(files.filter(Files::isRegularFile)).hasSize((int) demoFiles);
        }
        assertThat(output.toString(StandardCharsets.UTF_8))
                .contains("Kept (already present, never overwritten)")
                .contains("application.yml")
                .contains("demo-docs/operations.html");
    }

    @Test
    void connectPrintsOpenCodeAndClaudeSnippets() {
        String text = OnboardingCli.connectText("127.0.0.1", 8080, "", home);

        assertThat(text).contains("\"mcp\"");
        assertThat(text).contains("\"servers\"");
        assertThat(text).contains("\"type\"").contains("\"remote\"");
        assertThat(text).contains("\"oauth\"").contains("false");
        assertThat(text).contains("http://127.0.0.1:8080/mcp");
        assertThat(text).contains("mcpServers");
        assertThat(text).contains("--kb.mode=stdio");
        assertThat(text).contains("print-only");
        assertThat(text).doesNotContain("\"enabled\"");
        assertThat(text).doesNotContain("Authorization");
    }

    @Test
    void connectIncludesBearerTokenWhenConfigured() {
        String text = OnboardingCli.connectText("localhost", 9090, "secret", home);

        assertThat(text).contains("http://localhost:9090/mcp");
        assertThat(text).contains("Authorization");
        assertThat(text).contains("Bearer secret");
    }

    @Test
    void connectTextUsesNormalizedConfiguredMcpPath() {
        String text = OnboardingCli.connectText("127.0.0.1", 8080, "", home, "api/mcp/");

        assertThat(text).contains("http://127.0.0.1:8080/api/mcp");
        assertThat(text).doesNotContain("http://127.0.0.1:8080/mcp");
    }

    @Test
    void initWritesConfiguredMcpPathIntoTemplate() throws Exception {
        int exit = OnboardingCli.init(home, "127.0.0.1", 8080, "custom/mcp",
                printStream(new ByteArrayOutputStream()));

        assertThat(exit).isZero();
        String yaml = Files.readString(home.resolve(OnboardingCli.CONFIG_FILE),
                StandardCharsets.UTF_8);
        assertThat(yaml).contains("path: /custom/mcp");
        assertThat(yaml).doesNotContain("path: /mcp");
        assertThat(yaml).contains("Bearer <token>\" on this path");
    }

    private static PrintStream printStream(ByteArrayOutputStream output) {
        return new PrintStream(output, true, StandardCharsets.UTF_8);
    }
}
