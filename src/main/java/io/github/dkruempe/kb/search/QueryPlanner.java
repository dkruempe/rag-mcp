package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    private QueryPlanner() {
    }

    public record SubQuestion(String product, String query) {
    }

    public record Plan(String language, List<String> products, String db2Platform,
            List<String> intents, List<String> entities, List<SubQuestion> subQuestions,
            List<String> ambiguities, boolean comparison) {

        public Plan {
            products = products == null ? List.of() : List.copyOf(products);
            intents = intents == null ? List.of() : List.copyOf(intents);
            entities = entities == null ? List.of() : List.copyOf(entities);
            subQuestions = subQuestions == null ? List.of() : List.copyOf(subQuestions);
            ambiguities = ambiguities == null ? List.of() : List.copyOf(ambiguities);
        }
    }

    public static Plan plan(String query) {
        String text = query == null ? "" : query;
        List<String> products = ProductScope.detectProducts(text);
        String language = GERMAN.matcher(text).find() ? "de" : "en";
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
        if (products.contains(ProductScope.DB2)) {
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
        return new Plan(language, products, db2Platform, List.copyOf(intents), List.copyOf(entities),
                List.copyOf(subQuestions), List.copyOf(ambiguities), comparison);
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
