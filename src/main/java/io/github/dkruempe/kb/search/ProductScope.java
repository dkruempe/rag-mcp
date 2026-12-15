package io.github.dkruempe.kb.search;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Product names and the Db2 platform split.
 *
 * <p>Db2 for z/OS and Db2 LUW are different manuals with different SQLCODE
 * catalogues, so they are separate products ({@code db2-zos}, {@code db2-luw}).
 * {@code db2} stays a valid compatibility alias that covers <em>both</em>
 * platforms: queries keep working, but a caller that needs one platform should
 * name it explicitly. Corpus documents are never tagged {@code db2} after the
 * sidecar migration.</p>
 */
public final class ProductScope {

    public static final String DB2 = "db2";
    public static final String DB2_LUW = "db2-luw";
    public static final String DB2_ZOS = "db2-zos";

    /** Suggestion shown when an aliased request mixes both Db2 platforms. */
    public static final String PLATFORM_AMBIGUITY_SUGGESTION =
            "Hits span Db2 LUW and Db2 for z/OS; set product=db2-luw or product=db2-zos.";

    private static final List<String> DB2_PLATFORMS = List.of(DB2_LUW, DB2_ZOS);
    private static final Set<String> DB2_PLATFORM_SET = Set.copyOf(DB2_PLATFORMS);

    /**
     * Products the query text names, in a stable precedence order. Detection is
     * case-insensitive and matches whole words; the CICS {@code dfh} prefix is
     * matched as a prefix so names such as {@code DFHCOMMAREA} count.
     */
    private static final List<ProductPattern> PRODUCT_PATTERNS = List.of(
            new ProductPattern("spring-batch", word("spring[\\s-]+bat(?:ch)?|itemreader|itemwriter|jobrepository|chunk-oriented")),
            new ProductPattern("spring-boot", word("spring[\\s-]+boot|spring\\.main|springapplication|actuator")),
            new ProductPattern("cics", Pattern.compile(
                    "(?<![\\p{L}\\p{N}])(?:(?:cics|commarea|cemt|ceda|ceci|mapset|"
                            + "transient\\s+data\\s+queue|temporary\\s+storage\\s+queue)"
                            + "(?![\\p{L}\\p{N}])|dfh)",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)),
            new ProductPattern("cobol", word("cobol|identification\\s+division|"
                    + "working-storage|procedure\\s+division|comp-3|perform\\s+varying")),
            new ProductPattern("hlasm", word("hlasm|high[\\s-]+level[\\s-]+assembler|"
                    + "csect|dsect|amode|rmode")),
            new ProductPattern("db2", word("db2|sqlcode|sqlstate|syscat|sysibm|"
                    + "bufferpool|buffer\\s+pool|tablespace|runstats|reorg|hadr|purescale|"
                    + "db2start|db2stop|db2look|db2move|rebind|dbrm|package\\s+cache|"
                    + "catalog\\s+cache")),
            new ProductPattern("zos", word("z/?os|jcl|racf|smf|ispf|sdsf|idcams|dfsms|"
                    + "job\\s+control\\s+language")),
            new ProductPattern("home-assistant",
                    word("home[\\s-]+assistant|homeassistant|hass\\.io|hassio")));

    private ProductScope() {
    }

    /**
     * Products the query names: empty means none, one means unambiguous, more
     * than one means ambiguous. Callers must not pick one when several are
     * returned; only a single match may be applied as a filter.
     */
    public static List<String> detectProducts(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Set<String> detected = new LinkedHashSet<>();
        for (ProductPattern candidate : PRODUCT_PATTERNS) {
            if (candidate.pattern().matcher(query).find()) {
                detected.add(candidate.product());
            }
        }
        return List.copyOf(detected);
    }

    private record ProductPattern(String product, Pattern pattern) {
    }

    private static Pattern word(String alternatives) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + alternatives + ")(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** Lowercase/trimmed form, or {@code null} for blank input. */
    public static String normalize(String product) {
        if (product == null || product.isBlank()) {
            return null;
        }
        return product.strip().toLowerCase(Locale.ROOT);
    }

    /** The two concrete Db2 platform products, in stable order. */
    public static List<String> db2Platforms() {
        return DB2_PLATFORMS;
    }

    /** True for {@code db2-luw} and {@code db2-zos}, not for the alias. */
    public static boolean isDb2Platform(String product) {
        String normalized = normalize(product);
        return normalized != null && DB2_PLATFORM_SET.contains(normalized);
    }

    /** True only for the compatibility alias {@code db2}. */
    public static boolean isDb2Alias(String product) {
        return DB2.equals(normalize(product));
    }

    /**
     * True for the alias and both platforms. Used where behaviour is
     * platform-agnostic (BM25 OR semantics, IBM boosts, reranking).
     */
    public static boolean isDb2(String product) {
        String normalized = normalize(product);
        return normalized != null
                && (DB2.equals(normalized) || DB2_PLATFORM_SET.contains(normalized));
    }

    /**
     * Filter values a request must match. The alias expands to both platforms;
     * every other product is an exact match.
     */
    public static List<String> filterValues(String product) {
        String normalized = normalize(product);
        if (normalized == null) {
            return List.of();
        }
        return DB2.equals(normalized) ? DB2_PLATFORMS : List.of(normalized);
    }

    /**
     * Configuration lookup keys for a product: the exact value first, then the
     * platforms when the request uses the {@code db2} alias. An explicit
     * {@code db2} config entry therefore keeps winning while new deployments
     * can configure {@code db2-luw}/{@code db2-zos} only.
     */
    public static List<String> lookupKeys(String product) {
        String normalized = normalize(product);
        if (normalized == null) {
            return List.of();
        }
        if (DB2.equals(normalized)) {
            return List.of(DB2, DB2_LUW, DB2_ZOS);
        }
        return List.of(normalized);
    }

    /**
     * Scope compatibility for product-scoped data such as glossary aliases and
     * canonical query rules: an entry stored for {@code db2} applies to either
     * platform, an entry stored for a platform applies to an aliased request
     * (which covers both), and otherwise the values must be equal.
     */
    public static boolean appliesToScope(String scope, String requested) {
        String stored = normalize(scope);
        String request = normalize(requested);
        if (stored == null || request == null) {
            return false;
        }
        if (stored.equals(request)) {
            return true;
        }
        return (DB2.equals(stored) && DB2_PLATFORM_SET.contains(request))
                || (DB2.equals(request) && DB2_PLATFORM_SET.contains(stored));
    }

    /**
     * True when a hit product belongs to both sides of the platform split, i.e.
     * an aliased {@code db2} request returned Db2 LUW and Db2 for z/OS hits.
     */
    public static boolean spansPlatforms(Set<String> hitProducts) {
        if (hitProducts == null || hitProducts.isEmpty()) {
            return false;
        }
        boolean luw = false;
        boolean zos = false;
        for (String product : hitProducts) {
            String normalized = normalize(product);
            if (DB2_LUW.equals(normalized)) {
                luw = true;
            } else if (DB2_ZOS.equals(normalized)) {
                zos = true;
            }
        }
        return luw && zos;
    }
}
