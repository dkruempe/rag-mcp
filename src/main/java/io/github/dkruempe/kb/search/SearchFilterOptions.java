package io.github.dkruempe.kb.search;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Snapshot of the values offered by the read-only search filter dropdowns.
 *
 * <p>Every option carries the raw filter value (the query parameter sent back to
 * {@code /search}) and a human label. Known products and languages are always
 * present so the page stays useful when document metadata is sparse; unknown
 * values found in the database are merged in and sorted case-insensitively.</p>
 */
public record SearchFilterOptions(
        List<FilterOption> products,
        List<FilterOption> languages,
        List<FilterOption> licenseTags) {

    /** Products that are always offered, in canonical order before sorting. */
    static final List<String> DEFAULT_PRODUCTS = List.of(
            "db2-luw", "db2-zos", "cics", "cobol", "hlasm", "zos", "spring-boot", "spring-batch",
            "home-assistant", "postgresql", "docker", "kubernetes", "maven", "gradle", "junit",
            "typescript", "clean-code", "internal");

    /** Languages that are always offered. */
    static final List<String> DEFAULT_LANGUAGES = List.of("en", "de");

    static final Map<String, String> PRODUCT_LABELS = Map.ofEntries(
            Map.entry("db2", "Db2"),
            Map.entry("db2-luw", "Db2 LUW"),
            // One codes manual only: the label must not promise general Db2
            // for z/OS coverage.
            Map.entry("db2-zos", "Db2 for z/OS (codes only)"),
            Map.entry("cics", "CICS"),
            Map.entry("cobol", "COBOL"),
            Map.entry("hlasm", "HLASM"),
            Map.entry("zos", "z/OS"),
            Map.entry("spring-boot", "Spring Boot"),
            Map.entry("spring-batch", "Spring Batch"),
            Map.entry("home-assistant", "Home Assistant"),
            Map.entry("postgresql", "PostgreSQL"),
            Map.entry("docker", "Docker"),
            Map.entry("kubernetes", "Kubernetes"),
            Map.entry("maven", "Maven"),
            Map.entry("gradle", "Gradle"),
            Map.entry("junit", "JUnit"),
            Map.entry("typescript", "TypeScript"),
            Map.entry("clean-code", "Clean Code"),
            Map.entry("internal", "Internal"));

    static final Map<String, String> LANGUAGE_LABELS = Map.of(
            "en", "English",
            "de", "Deutsch");

    public SearchFilterOptions {
        products = immutable(products);
        languages = immutable(languages);
        licenseTags = immutable(licenseTags);
    }

    /** Snapshot containing only the built-in products and languages. */
    public static SearchFilterOptions defaults() {
        return merge(List.of(), List.of(), List.of());
    }

    /**
     * Builds a snapshot from raw database values plus the built-in defaults.
     *
     * @param products   distinct products found in the database; may be null
     * @param languages  distinct languages found in the database; may be null
     * @param licenseTags distinct license tags found in the database; may be null
     */
    public static SearchFilterOptions merge(List<String> products, List<String> languages,
            List<String> licenseTags) {
        return new SearchFilterOptions(
                options(products, DEFAULT_PRODUCTS, PRODUCT_LABELS),
                options(languages, DEFAULT_LANGUAGES, LANGUAGE_LABELS),
                options(licenseTags, List.of(), Map.of()));
    }

    private static List<FilterOption> options(List<String> stored, List<String> known,
            Map<String, String> labels) {
        // Case-insensitive so "DB2" from the database does not duplicate "db2".
        TreeMap<String, FilterOption> merged = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String value : known) {
            merged.put(value, new FilterOption(value, label(value, labels)));
        }
        if (stored != null) {
            for (String value : stored) {
                if (value == null || value.isBlank()) {
                    continue;
                }
                String cleaned = value.strip();
                merged.putIfAbsent(cleaned, new FilterOption(cleaned, label(cleaned, labels)));
            }
        }
        return List.copyOf(merged.values());
    }

    private static String label(String value, Map<String, String> labels) {
        String known = labels.get(value.toLowerCase(Locale.ROOT));
        return known == null ? value : known;
    }

    private static List<FilterOption> immutable(List<FilterOption> options) {
        return options == null ? List.of() : List.copyOf(options);
    }

    /** One dropdown entry: the raw filter value and its display label. */
    public record FilterOption(String value, String label) {

        public FilterOption {
            value = value == null ? "" : value;
            label = label == null || label.isBlank() ? value : label;
        }
    }
}
