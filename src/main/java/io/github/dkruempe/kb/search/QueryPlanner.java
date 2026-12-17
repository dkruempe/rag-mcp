package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.index.IdentifierExtractor;

/**
 * Deterministic, rule-based query plan. No LLM, no index call: the plan is
 * derived from the query text and the same product vocabulary the auto-scope
 * uses. It makes the retrieval intent visible to an agent and gives the
 * multi-query/cluster layers a stable, testable input.
 */
public final class QueryPlanner {

    private static final Pattern GERMAN = Pattern.compile(
            "(?iu)\\b(?:wie|was|warum|wieso|welche[rsn]?|ist|sind|der|die|das|den|dem|ein|"
                    + "eine|einen|einer|mit|und|für|auf|ich|bei|aus|nicht|tabelle|spalte|"
                    + "fehler|sperre|gesperrt)\\b|[äöüß]");

    private static final Pattern ZOS_SIGNAL = Pattern.compile(
            "(?iu)\\b(?:z/?os|jcl|racf|smf|ispf|sdsf|idcams|dfsms|dsnt[a-z0-9]*|"
                    + "job control language)\\b");

    /** Product + version numbers such as "Db2 12", "Java 21", "Spring Boot 3.2". */
    private static final Pattern PRODUCT_VERSION = Pattern.compile(
            "(?iu)\\b(?:db2|cics|cobol|zos|hlasm|spring[\\s-]+boot|java|"
                    + "kubernetes|postgres(?:ql)?|maven|gradle|junit|docker|typescript)"
                    + "\\s+v?(\\d{1,2}(?:\\.\\d+){0,2})\\b");
    /** Dotted version token such as 11.5, 6.4 or 3.2.1, optionally prefixed by v/version. */
    private static final Pattern DOTTED_VERSION = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_.])(?:v(?:ersion)?\\s*)?"
                    + "(\\d{1,2}(?:\\.\\d{1,2}){1,2})(?![\\p{L}\\p{N}_.])");
    private static final Pattern ZOS_PLATFORM = Pattern.compile("(?iu)\\bz/?os\\b");
    private static final Pattern LUW_PLATFORM = Pattern.compile("(?iu)\\b(?:db2\\s+)?luw\\b");
    private static final Pattern KUBERNETES_PLATFORM = Pattern.compile("(?iu)\\b(?:kubernetes|k8s|kubectl)\\b");
    private static final Pattern DOCKER_PLATFORM = Pattern.compile("(?iu)\\b(?:docker|container(?:s|ised|ized)?)\\b");
    private static final Pattern LINUX_PLATFORM = Pattern.compile("(?iu)\\blinux\\b");
    private static final Pattern WINDOWS_PLATFORM = Pattern.compile("(?iu)\\bwindows\\b");

    private static final List<Pattern> HOWTO = List.of(
            Pattern.compile("(?iu)\\bhow\\s+(?:do|can|should|to)\\b"),
            Pattern.compile("(?iu)\\bwie\\b"));
    private static final List<Pattern> COMPARE = List.of(
            Pattern.compile("(?iu)\\b(vs\\.?|versus|difference|differ|compare|comparison)\\b"),
            Pattern.compile("(?iu)\\b(unterschied|vergleich|vergleiche)\\b"));
    private static final List<Pattern> CONFIG = List.of(
            Pattern.compile("(?iu)\\b(configure|configuration|set|setting|parameter|property|"
                    + "properties|option|enable|disable)\\b"),
            Pattern.compile("(?iu)\\b(konfigurieren|einstellung|parameter|eigenschaft|"
                    + "aktivieren|deaktivieren)\\b"));
    private static final List<Pattern> DEFINITION = List.of(
            Pattern.compile("(?iu)\\bwhat\\s+(?:is|are|does)\\b"),
            Pattern.compile("(?iu)\\bwas\\s+(?:ist|sind|bedeutet)\\b"));
    private static final List<Pattern> TROUBLESHOOT = List.of(
            Pattern.compile("(?iu)\\b(?:why\\s+(?:does|do|is|did)|error|exception|fail(?:s|ed|ing)?|"
                    + "failure|problem|troubleshoot|crash(?:es)?|abend|doesn'?t work|"
                    + "not working)\\b"),
            Pattern.compile("(?iu)\\b(?:warum|fehler|fehlschlag\\w*|problem|absturz|"
                    + "funktioniert\\s+nicht)\\b"));

    /** Stable document-type hints, never applied as a filter. */
    private static final List<DocTypePattern> DOC_TYPES = List.of(
            new DocTypePattern("error_codes",
                    Pattern.compile("(?iu)\\b(?:error\\s+codes?|sqlcode|sqlstate|message\\s+ids?|"
                            + "abend\\s+codes?|codes?\\s+(?:manual|book)|return\\s+codes?)\\b")),
            new DocTypePattern("reference",
                    Pattern.compile("(?iu)\\b(?:reference|syntax\\s+(?:reference|diagram)|"
                            + "command\\s+reference|sql\\s+reference)\\b")),
            new DocTypePattern("manual",
                    Pattern.compile("(?iu)\\b(?:manual|handbook|guidebook)\\b")),
            new DocTypePattern("tutorial",
                    Pattern.compile("(?iu)\\b(?:tutorial|walkthrough|getting\\s+started|"
                            + "quick\\s*start)\\b")),
            new DocTypePattern("api_reference",
                    Pattern.compile("(?iu)\\b(?:api\\s+(?:reference|docs?|documentation)|"
                            + "javadoc|method\\s+signature)\\b")),
            new DocTypePattern("release_notes",
                    Pattern.compile("(?iu)\\b(?:release\\s+notes?|changelog|what'?s\\s+new)\\b")),
            new DocTypePattern("configuration",
                    Pattern.compile("(?iu)\\b(?:configuration\\s+reference|config\\s+reference|"
                            + "parameter\\s+reference)\\b")));

    private QueryPlanner() {
    }

    public record SubQuestion(String product, String query) {
    }

    /**
     * Deterministic query representation.
     *
     * <p>{@code products} are product ids (never a guess from corpus
     * statistics; that happens later in {@code ProductEvidence} and is exposed
     * on the search result as the effective scope). {@code platforms},
     * {@code versions} and {@code documentTypes} are hints for transparency and
     * routing experiments; only an explicit request filter restricts retrieval.
     * {@code scopeStrategy} is the query-side strategy:
     * {@code named_product}, {@code multi_product}, {@code unscoped_ambiguous}
     * or {@code evidence_driven}.</p>
     */
    public record Plan(String language, List<String> products, String db2Platform,
            List<String> intents, List<String> entities, List<SubQuestion> subQuestions,
            List<String> ambiguities, boolean comparison, List<String> platforms,
            List<String> versions, List<String> documentTypes, String scopeStrategy) {

        /** Compatibility constructor for callers that predate the extended plan. */
        public Plan(String language, List<String> products, String db2Platform,
                List<String> intents, List<String> entities, List<SubQuestion> subQuestions,
                List<String> ambiguities, boolean comparison) {
            this(language, products, db2Platform, intents, entities, subQuestions, ambiguities,
                    comparison, List.of(), List.of(), List.of(), "evidence_driven");
        }

        public Plan {
            products = products == null ? List.of() : List.copyOf(products);
            intents = intents == null ? List.of() : List.copyOf(intents);
            entities = entities == null ? List.of() : List.copyOf(entities);
            subQuestions = subQuestions == null ? List.of() : List.copyOf(subQuestions);
            ambiguities = ambiguities == null ? List.of() : List.copyOf(ambiguities);
            platforms = platforms == null ? List.of() : List.copyOf(platforms);
            versions = versions == null ? List.of() : List.copyOf(versions);
            documentTypes = documentTypes == null ? List.of() : List.copyOf(documentTypes);
            scopeStrategy = scopeStrategy == null || scopeStrategy.isBlank()
                    ? "evidence_driven" : scopeStrategy;
        }
    }

    private record DocTypePattern(String id, Pattern pattern) {
    }

    public static Plan plan(String query) {
        String text = query == null ? "" : query;
        List<String> products = ProductScope.detectProducts(text);
        String language = looksGerman(text) ? "de" : "en";
        List<String> entities = new ArrayList<>(IdentifierExtractor.extractQuery(text));
        entities.sort(String.CASE_INSENSITIVE_ORDER);

        List<String> intents = new ArrayList<>();
        if (!entities.isEmpty()) {
            intents.add("identifier");
        }
        if (matches(HOWTO, text)) {
            intents.add("howto");
        }
        if (matches(COMPARE, text)) {
            intents.add("compare");
        }
        if (matches(CONFIG, text)) {
            intents.add("config");
        }
        if (matches(DEFINITION, text)) {
            intents.add("definition");
        }
        if (matches(TROUBLESHOOT, text)) {
            intents.add("troubleshoot");
        }
        if (looksLikeTableLookup(text)) {
            intents.add("table_lookup");
        }
        if (intents.isEmpty()) {
            intents.add("lookup");
        }

        boolean comparison = intents.contains("compare");
        List<SubQuestion> subQuestions = new ArrayList<>();
        if (products.size() > 1) {
            for (String product : products) {
                subQuestions.add(new SubQuestion(product, text));
            }
        }

        String db2Platform = null;
        List<String> ambiguities = new ArrayList<>();
        if (products.contains(ProductScope.DB2_ZOS)) {
            db2Platform = ProductScope.DB2_ZOS;
        } else if (products.contains(ProductScope.DB2_LUW)) {
            db2Platform = ProductScope.DB2_LUW;
        } else if (products.contains(ProductScope.DB2)) {
            db2Platform = ZOS_SIGNAL.matcher(text).find()
                    ? ProductScope.DB2_ZOS : ProductScope.DB2_LUW;
            if (!ZOS_SIGNAL.matcher(text).find()) {
                ambiguities.add("Generic Db2: db2-luw is the documented default; pass "
                        + "product=db2-zos for z/OS or product=db2 for both.");
            }
        }
        if (products.isEmpty()) {
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.contains("lock") || lower.contains("sperr") || lower.contains("table")
                    || lower.contains("tabelle")) {
                ambiguities.add("No product named; table/lock vocabulary occurs in several "
                        + "products. Set product= when the evidence must be product-scoped.");
            }
        }
        if (products.size() > 1) {
            ambiguities.add("Multiple products named (" + String.join(", ", products)
                    + "); retrieval keeps all of them in scope.");
        }

        List<String> platforms = platforms(text, products, db2Platform);
        List<String> versions = versions(text);
        List<String> documentTypes = documentTypes(text);
        String scopeStrategy;
        if (products.size() > 1) {
            scopeStrategy = "multi_product";
        } else if (products.size() == 1) {
            scopeStrategy = "named_product";
        } else if (!ambiguities.isEmpty()) {
            scopeStrategy = "unscoped_ambiguous";
        } else {
            scopeStrategy = "evidence_driven";
        }
        return new Plan(language, products, db2Platform, List.copyOf(intents), List.copyOf(entities),
                List.copyOf(subQuestions), List.copyOf(ambiguities), comparison,
                List.copyOf(platforms), List.copyOf(versions), List.copyOf(documentTypes),
                scopeStrategy);
    }

    /** German detection shares the retrieval-side heuristic so plan and search agree. */
    private static boolean looksGerman(String text) {
        return GERMAN.matcher(text).find() || ZeroHitDiagnosis.looksGerman(text);
    }

    private static List<String> platforms(String text, List<String> products,
            String db2Platform) {
        Set<String> platforms = new LinkedHashSet<>();
        if (ZOS_PLATFORM.matcher(text).find() || products.contains("zos")) {
            platforms.add("z/os");
        }
        if (LUW_PLATFORM.matcher(text).find() || "db2-luw".equals(db2Platform)
                || products.contains("db2-luw")) {
            // Only report LUW as a platform hint when it is either the explicit
            // wording, a named platform or the documented generic-Db2 default.
            if (LUW_PLATFORM.matcher(text).find()
                    || products.contains("db2-luw")
                    || (!ZOS_PLATFORM.matcher(text).find() && products.contains(ProductScope.DB2))) {
                platforms.add("luw");
            }
        }
        if (KUBERNETES_PLATFORM.matcher(text).find()) {
            platforms.add("kubernetes");
        }
        if (DOCKER_PLATFORM.matcher(text).find()) {
            platforms.add("docker");
        }
        if (LINUX_PLATFORM.matcher(text).find()) {
            platforms.add("linux");
        }
        if (WINDOWS_PLATFORM.matcher(text).find()) {
            platforms.add("windows");
        }
        return List.copyOf(platforms);
    }

    private static List<String> versions(String text) {
        Set<String> versions = new LinkedHashSet<>();
        Matcher product = PRODUCT_VERSION.matcher(text);
        while (product.find()) {
            versions.add(product.group(1));
        }
        Matcher dotted = DOTTED_VERSION.matcher(text);
        while (dotted.find()) {
            versions.add(dotted.group(1));
        }
        return List.copyOf(versions);
    }

    private static List<String> documentTypes(String text) {
        List<String> types = new ArrayList<>();
        for (DocTypePattern candidate : DOC_TYPES) {
            if (candidate.pattern().matcher(text).find()) {
                types.add(candidate.id());
            }
        }
        return List.copyOf(types);
    }

    private static boolean matches(List<Pattern> patterns, String text) {
        return patterns.stream().anyMatch(pattern -> pattern.matcher(text).find());
    }

    private static boolean looksLikeTableLookup(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return (lower.contains("which") || lower.contains("what is") || lower.contains("welche"))
                && (lower.contains("value") || lower.contains("column") || lower.contains("spalte")
                        || lower.contains("wert"));
    }
}
