package io.github.dkruempe.kb.admin;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Eval set allowlist and recent report summaries for the admin UI. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminEvalService {

    /**
     * One YAML file in the eval directories.
     *
     * @param runnable true when the file has a top-level {@code questions:}
     *     list and can be started by the eval runner. Probe-only sets such as
     *     {@code answerability-negatives.yaml} are listed for reference but
     *     must not be offered as a normal evaluation run.
     */
    public record EvalFile(String name, boolean runnable) {
    }

    public record EvalRun(String name, String generatedAt, double recall, double mrr,
            long p95Ms) {
    }

    private final AdminJobService jobs;
    private final Path homeEval;
    private final Path devEval;
    private final List<String> bundledEval;
    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    public AdminEvalService(KbProperties properties, AdminJobService jobs) {
        this(properties, jobs,
                Path.of("src/test/resources/eval").toAbsolutePath().normalize(),
                List.of("questions.yaml", "questions-ibm.yaml",
                        "questions-ibm-chunking.yaml", "questions-spring-batch.yaml",
                        "questions-home-assistant.yaml"));
    }

    AdminEvalService(KbProperties properties, AdminJobService jobs, Path devEval,
            List<String> bundledEval) {
        this.jobs = jobs;
        this.homeEval = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("eval");
        this.devEval = devEval;
        this.bundledEval = List.copyOf(bundledEval);
    }

    public List<EvalFile> files() throws IOException {
        List<EvalFile> result = new ArrayList<>();
        addYaml(result, homeEval);
        addYaml(result, devEval);
        for (String name : bundledEval) {
            ClassPathResource resource = new ClassPathResource("eval/" + name);
            if (resource.exists()
                    && result.stream().noneMatch(item -> item.name().equals(name))) {
                result.add(new EvalFile(name, isRunnable(resource)));
            }
        }
        result.sort(Comparator.comparing(EvalFile::name));
        return result;
    }

    public List<EvalRun> runs() throws IOException {
        if (!Files.isDirectory(homeEval)) {
            return List.of();
        }
        List<EvalRun> result = new ArrayList<>();
        try (var stream = Files.list(homeEval)) {
            for (Path path : stream.toList()) {
                if (!Files.isDirectory(path) || !path.getFileName().toString().startsWith("admin-")) {
                    continue;
                }
                Path report = path.resolve("eval-report.json");
                if (!Files.isRegularFile(report)) {
                    continue;
                }
                try {
                    JsonNode node = mapper.readTree(report.toFile());
                    result.add(new EvalRun(path.getFileName().toString(),
                            node.path("generatedAt").asText(""),
                            node.path("recallAtK").asDouble(0),
                            node.path("mrrAtK").asDouble(0),
                            node.path("p95LatencyMs").asLong(0)));
                } catch (JacksonException ignored) {
                    // Ignore a half-written report.
                }
            }
        }
        result.sort(Comparator.comparing(EvalRun::generatedAt).reversed());
        return result;
    }

    public String report(String name) throws IOException {
        Path report = runDirectory(name).resolve("eval-report.md");
        if (!Files.isRegularFile(report)) {
            throw new IllegalArgumentException("Report not found: " + name);
        }
        return Files.readString(report);
    }

    /** Full report JSON for comparisons and quality gates in the React lab. */
    public JsonNode reportJson(String name) throws IOException {
        Path report = runDirectory(name).resolve("eval-report.json");
        if (!Files.isRegularFile(report)) {
            throw new IllegalArgumentException("Report not found: " + name);
        }
        return mapper.readTree(report.toFile());
    }

    private Path runDirectory(String name) {
        if (name == null || !name.startsWith("admin-") || name.contains("/")
                || name.contains("\\") || name.contains("..")) {
            throw new IllegalArgumentException("Invalid eval run");
        }
        return homeEval.resolve(name);
    }

    public AdminJob start(String file, String mode, int topK, boolean diagnostics, String user) {
        return jobs.start(AdminJobType.EVAL, Map.of(
                "file", file == null ? "" : file,
                "mode", mode == null ? "hybrid" : mode,
                "topK", Integer.toString(topK),
                "diagnostics", Boolean.toString(diagnostics)), user);
    }

    private static boolean isRunnable(Path path) {
        try (var lines = Files.lines(path)) {
            return lines.anyMatch(line -> line.startsWith("questions:"));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean isRunnable(ClassPathResource resource) {
        try (var lines = new java.io.BufferedReader(
                new java.io.InputStreamReader(resource.getInputStream(),
                        java.nio.charset.StandardCharsets.UTF_8)).lines()) {
            return lines.anyMatch(line -> line.startsWith("questions:"));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private void addYaml(List<EvalFile> result, Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var stream = Files.list(directory)) {
            for (Path path : stream.toList()) {
                String name = path.getFileName().toString();
                if (Files.isRegularFile(path) && name.endsWith(".yaml")
                        && result.stream().noneMatch(item -> item.name().equals(name))) {
                    result.add(new EvalFile(name, isRunnable(path)));
                }
            }
        }
        result.sort(Comparator.comparing(EvalFile::name));
    }
}
