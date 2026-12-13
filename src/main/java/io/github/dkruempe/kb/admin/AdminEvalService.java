package io.github.dkruempe.kb.admin;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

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

    /**
     * How many eval questions cover one product and which sets contain them.
     * {@code documents} is the number of ACTIVE corpus documents for that
     * product; zero with questions &gt; 0 means the set targets a product that
     * is not ingested here. {@code unscoped} marks questions without a product.
     */
    public record ProductCoverage(String product, long documents, int questions,
            List<String> sets, boolean unscoped) {
    }

    public record EvalRun(String name, String generatedAt, double recall, double mrr,
            long p95Ms) {
    }

    private static final String BUNDLED_PATTERN = "classpath*:eval/*.y*ml";
    private static final List<String> FALLBACK_BUNDLED = List.of("questions.yaml",
            "questions-ibm.yaml", "questions-ibm-chunking.yaml",
            "questions-spring-batch.yaml", "questions-home-assistant.yaml");
    private static final Pattern SAFE_SET_NAME = Pattern.compile("[A-Za-z0-9._-]+\\.ya?ml");

    private final AdminJobService jobs;
    private final DocumentRepository documents;
    private final EvalSetLoader loader;
    private final Path homeEval;
    private final Path devEval;
    private final List<String> bundledEval;
    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    public AdminEvalService(KbProperties properties, AdminJobService jobs,
            DocumentRepository documents, EvalSetLoader loader) {
        this(properties, jobs, documents, loader,
                Path.of("src/test/resources/eval").toAbsolutePath().normalize(),
                discoverBundled());
    }

    AdminEvalService(KbProperties properties, AdminJobService jobs, DocumentRepository documents,
            EvalSetLoader loader, Path devEval, List<String> bundledEval) {
        this.jobs = jobs;
        this.documents = documents;
        this.loader = loader;
        this.homeEval = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("eval");
        this.devEval = devEval;
        this.bundledEval = List.copyOf(bundledEval);
    }

    /**
     * Every eval YAML in the deployed jar, not just a hardcoded subset. The
     * packaged Docker image has no {@code src/test/resources}, so without this
     * scan only the five fallback names would be visible in the lab.
     */
    private static List<String> discoverBundled() {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources(BUNDLED_PATTERN);
            List<String> names = new ArrayList<>();
            for (Resource resource : resources) {
                String name = resource.getFilename();
                if (name != null && (name.endsWith(".yaml") || name.endsWith(".yml"))
                        && !names.contains(name)) {
                    names.add(name);
                }
            }
            names.sort(Comparator.naturalOrder());
            return names.isEmpty() ? FALLBACK_BUNDLED : List.copyOf(names);
        } catch (IOException e) {
            return FALLBACK_BUNDLED;
        }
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

    /**
     * Question and set counts grouped by product. Products come from the corpus
     * and from the eval sets, so a product without any question is visible as a
     * gap instead of being absent.
     */
    public List<ProductCoverage> productCoverage() throws IOException {
        Map<String, Set<String>> setsByProduct = new TreeMap<>();
        Map<String, Integer> questionsByProduct = new TreeMap<>();
        Set<String> unscopedSets = new TreeSet<>();
        int unscopedQuestions = 0;

        for (EvalFile file : files()) {
            if (!file.runnable()) {
                continue;
            }
            EvalQuestionSet set;
            try {
                set = loadQuestions(file.name());
            } catch (RuntimeException e) {
                // A broken set stays visible in the file list; it must not hide
                // the coverage of the other sets.
                continue;
            }
            for (EvalQuestion question : set.questions()) {
                String product = ProductScope.normalize(question.product());
                if (product == null) {
                    unscopedQuestions++;
                    unscopedSets.add(file.name());
                    continue;
                }
                for (String target : ProductScope.filterValues(product)) {
                    questionsByProduct.merge(target, 1, Integer::sum);
                    setsByProduct.computeIfAbsent(target, key -> new TreeSet<>())
                            .add(file.name());
                }
            }
        }

        Set<String> products = new TreeSet<>(documents.findDistinctProducts());
        products.addAll(questionsByProduct.keySet());
        List<ProductCoverage> result = new ArrayList<>();
        for (String product : products) {
            long docs = documents.countSummaries(null, List.of(product), null,
                    DocumentStatus.ACTIVE);
            result.add(new ProductCoverage(product, docs,
                    questionsByProduct.getOrDefault(product, 0),
                    List.copyOf(setsByProduct.getOrDefault(product, Set.of())), false));
        }
        if (unscopedQuestions > 0) {
            long docs = documents.countSummaries(null, List.of(), null, DocumentStatus.ACTIVE);
            result.add(new ProductCoverage("unscoped", docs, unscopedQuestions,
                    List.copyOf(unscopedSets), true));
        }
        return result;
    }

    private EvalQuestionSet loadQuestions(String name) throws IOException {
        Path home = homeEval.resolve(name);
        if (Files.isRegularFile(home)) {
            return loader.load(home);
        }
        Path dev = devEval.resolve(name);
        if (Files.isRegularFile(dev)) {
            return loader.load(dev);
        }
        ClassPathResource resource = new ClassPathResource("eval/" + name);
        if (resource.exists()) {
            return loader.load(resource.getInputStream(), name);
        }
        throw new IllegalArgumentException("Unknown eval set: " + name);
    }

    /**
     * Validated read access to one eval set (Home, then Dev, then Bundled).
     *
     * <p>The name is rejected before it reaches any path or classpath lookup so
     * that a caller-supplied value can never traverse out of the eval
     * directories. Bundled sets are resolved in place and never copied to
     * {@code KB_HOME}; the admin MCP read tools rely on that.
     *
     * @throws IllegalArgumentException when the name is not a plain
     *     {@code *.yaml}/{@code *.yml} file name
     * @throws IOException when a matching file cannot be read
     */
    public EvalQuestionSet questions(String name) throws IOException {
        if (name == null || !SAFE_SET_NAME.matcher(name.strip()).matches()) {
            throw new IllegalArgumentException(
                    "Eval set name must match [A-Za-z0-9._-]+.yaml");
        }
        String safe = name.strip();
        if (safe.contains("/") || safe.contains("\\") || safe.contains("..")) {
            throw new IllegalArgumentException("Invalid eval set name: " + name);
        }
        return loadQuestions(safe);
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
                if (Files.isRegularFile(path)
                        && (name.endsWith(".yaml") || name.endsWith(".yml"))
                        && result.stream().noneMatch(item -> item.name().equals(name))) {
                    result.add(new EvalFile(name, isRunnable(path)));
                }
            }
        }
        result.sort(Comparator.comparing(EvalFile::name));
    }
}
