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
    private static final Pattern DB2_ZOS_PHRASE = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{N}])db2(?:\\s+v?\\d+(?:\\.\\d+)*)?"
                    + "\\s+(?:for\\s+|on\\s+)?z/?os(?![\\p{L}\\p{N}])");
    private static final Pattern DB2_LUW_PHRASE = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{N}])db2(?:\\s+v?\\d+(?:\\.\\d+)*)?"
                    + "\\s+(?:for\\s+)?(?:luw|"
                    + "linux[,\\s]+unix[,\\s]+(?:and\\s+)?windows)(?![\\p{L}\\p{N}])");

    private static final List<ProductPattern> PRODUCT_PATTERNS = List.of(
            new ProductPattern("spring-batch", word("spring[\\s-]+bat(?:ch)?|itemreader|itemwriter|jobrepository|chunk-oriented")),
            new ProductPattern("spring-boot", word("spring[\\s-]+boot|spring\\.main|springapplication|actuator|testcontainers")),
            new ProductPattern("cics", Pattern.compile(
                    "(?<![\\p{L}\\p{N}])(?:(?:cics|commarea|cemt|ceda|ceci|mapset|"
                            + "transient\\s+data\\s+queue|temporary\\s+storage\\s+queue)"
                            + "(?![\\p{L}\\p{N}])|dfh)",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)),
            new ProductPattern("cobol", word("cobol|identification\\s+division|"
                    + "working-storage|procedure\\s+division|comp-3|perform\\s+varying|"
                    + "vsam\\s+file|figurative\\s+constants?|else\\s+clause")),
            new ProductPattern("hlasm", word("hlasm|high[\\s-]+level[\\s-]+assembler|"
                    + "csect|dsect|amode|rmode")),
            new ProductPattern("db2-luw", DB2_LUW_PHRASE),
            new ProductPattern("db2-zos", DB2_ZOS_PHRASE),
            new ProductPattern("db2", word("db2|sqlcode|syscat|sysibm|"
                    + "bufferpool|buffer\\s+pool|tablespace|runstats|reorg|hadr|purescale|"
                    + "db2start|db2stop|db2look|db2move|rebind|dbrm|package\\s+cache|"
                    + "catalog\\s+cache|lbac|pl/sql|plsql|access\\s+plan|"
                    + "restore\\s+(?:a\\s+)?database|reorg(?:anize)?")),
            new ProductPattern("zos", word("z/?os|jcl|racf|smf|ispf|sdsf|idcams|dfsms|"
                    + "job\\s+control\\s+language|vtoc|volume\\s+table\\s+of\\s+contents|"
                    + "link\\s+pack\\s+area|lpa|load\\s+librar(?:y|ies)|object\\s+deck|"
                    + "binder|coupling\\s+facility|data\\s+spaces?|z/arch(?:itecture)?|"
                    + "dd\\s+statement")),
            new ProductPattern("postgresql", word("postgres(?:ql)?|psql|pg_[a-z0-9_]+|"
                    + "autovacuum|mvcc|exclusive mode")),
            new ProductPattern("docker", word("docker|dockerfile|docker-compose|dockerd|"
                    + "bind\\s+mount|named\\s+volume|overlay\\s+network|storage\\s+driver|"
                    + "container\\s+port")),
            new ProductPattern("kubernetes", word("kubernetes|k8s|kubectl|configmap|"
                    + "kubeconfig|kubelet|statefulset|daemonset|replicaset|"
                    + "persistentvolume(?:claim)?")),
            new ProductPattern("maven", word("maven|mvn|pom\\.xml|pom")),
            new ProductPattern("gradle", word("gradle|gradlew|build\\.gradle")),
            new ProductPattern("junit", word("junit|jupiter")),
            new ProductPattern("typescript", word("typescript|tsconfig")),
            new ProductPattern("clean-code", word("clean[\\s-]+code|uncle\\s+bob")),
            new ProductPattern("home-assistant",
                    word("home[\\s-]+assistant|homeassistant|hass\\.io|hassio")));

    /**
     * Product-name patterns only. Used to tell explicit product mentions from
     * generic technical vocabulary: when a question names a product, weaker
     * signals of other products (for example "execution plan" for PostgreSQL,
     * or upper-case English words that happen to be COBOL verb names) must not
     * turn it into an ambiguous multi-product question.
     */
    private static final List<ProductPattern> EXPLICIT_NAME_PATTERNS = List.of(
            new ProductPattern("spring-batch", word("spring[\\s-]+bat(?:ch)?")),
            new ProductPattern("spring-boot", word("spring[\\s-]+boot")),
            new ProductPattern("cics", word("cics")),
            new ProductPattern("cobol", word("cobol")),
            new ProductPattern("hlasm", word("hlasm|high[\\s-]+level[\\s-]+assembler")),
            new ProductPattern("db2-luw", DB2_LUW_PHRASE),
            new ProductPattern("db2-zos", DB2_ZOS_PHRASE),
            new ProductPattern("db2", word("db2")),
            new ProductPattern("zos", word("z/?os")),
            new ProductPattern("postgresql", word("postgres(?:ql)?|psql")),
            new ProductPattern("docker", word("docker|dockerfile|docker-compose|dockerd")),
            new ProductPattern("kubernetes", word("kubernetes|k8s|kubectl")),
            new ProductPattern("maven", word("maven|mvn")),
            new ProductPattern("gradle", word("gradle|gradlew")),
            new ProductPattern("junit", word("junit|jupiter")),
            new ProductPattern("typescript", word("typescript")),
            new ProductPattern("clean-code", word("clean[\\s-]+code|uncle\\s+bob")),
            new ProductPattern("home-assistant",
                    word("home[\\s-]+assistant|homeassistant|hass\\.io|hassio")));

    /**
     * Ambiguous signals that occur in ordinary English or in more than one
     * product's documentation. They still scope when the question names no
     * product, but yield to an explicit mention of another product.
     */
    private static final List<ProductPattern> WEAK_SIGNAL_PATTERNS = List.of(
            // Upper-case COBOL statement/keyword tokens are strong product
            // signals; the case-sensitive match keeps English prose ("inspect",
            // "call", "sort" in lowercase) from scoping to COBOL.
            new ProductPattern("cobol", Pattern.compile(
                    "(?<![\\p{L}\\p{N}])(?:INSPECT|EVALUATE|INITIALIZE|PERFORM|UNSTRING|"
                            + "GOBACK|COMPUTE|PICTURE|DECLARATIVES|MOVE|SORT|CALL|STRING|"
                            + "SEARCH|COPY|REDEFINES|BINARY|SEARCH|SET|ADD|SUBTRACT|MULTIPLY|"
                            + "DIVIDE|IF|ELSE|END-IF|END-PERFORM|END-EVALUATE)(?![\\p{L}\\p{N}])")),
            // Db2/z/OS SQL vocabulary - IBM-specific terms that signal Db2/z/OS.
            // Generic SQL terms (merge, truncate, create index, savepoint, rename, lock table)
            // are NOT included here because they're shared with PostgreSQL and other SQL dialects.
            // SQLCODE and SQLSTATE are generic Db2 terms that map to the generic "db2" alias
            // via the explicit name patterns, not to specific platforms.
            new ProductPattern("db2-zos", word("dbrm|"
                            + "rebind|package\\s+cache|runstats|reorg|load\\s+utility")),
            new ProductPattern("db2-luw", word("dbrm|"
                            + "rebind|package\\s+cache|runstats|reorg|load\\s+utility")),
            // VSAM is z/OS-specific storage terminology, but also used in COBOL programming.
            // Kept out of weak signals to avoid ambiguity with COBOL VSAM programming questions.
            new ProductPattern("zos", word("ksds|esds|rrds|idcams|"
                            + "catalog|dataset\\s+naming|qualifier|generation\\s+data\\s+group")),
            // CICS-specific terms beyond the product name
            new ProductPattern("cics", word("commarea|channel|link|xctl|return|"
                            + "getmain|free_main|dp|function\\s+shipping|transaction\\s+routing|"
                            + "ceda|ceci|dfhcsdup|mxt|akpfreq|sos|dsa|eib|dfh|"
                            + "resource\\s+definition|program\\s+control\\s+table")),
            // z/OS program management and JCL
            new ProductPattern("zos", word("program\\s+object|link\\s+pack|"
                            + "binder|linkage\\s+editor|pdse|pds|sms|storage\\s+management\\s+subsystem")),
            // "execution plan" is generic SQL vocabulary; "access plan" (Db2)
            // and product names remain explicit/strong.
            new ProductPattern("postgresql", word("execution\\s+plan")),
            // PostgreSQL-specific configuration and administration vocabulary.
            new ProductPattern("postgresql", word("log_statement")),
            new ProductPattern("postgresql", word("set\\s+session")),
            new ProductPattern("postgresql", word("create\\s+database"))
    );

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
        String genericText = genericText(query);
        Set<String> explicitNames = explicitProductNames(query, genericText);
        Set<String> detected = new LinkedHashSet<>();
        for (ProductPattern candidate : PRODUCT_PATTERNS) {
            String haystack = isGenericDb2OrZos(candidate.product()) ? genericText : query;
            if (candidate.pattern().matcher(haystack).find()) {
                detected.add(candidate.product());
            }
        }
        Set<String> strongSignals = Set.copyOf(detected);
        for (ProductPattern candidate : WEAK_SIGNAL_PATTERNS) {
            // Weak signals yield to any strong signal (explicit name or product
            // pattern). Among themselves they still accumulate so two weak
            // signals of different products remain ambiguous instead of the
            // first list entry silently winning.
            if (!strongSignals.isEmpty() && !strongSignals.contains(candidate.product())) {
                continue;
            }
            String haystack = isGenericDb2OrZos(candidate.product()) ? genericText : query;
            if (candidate.pattern().matcher(haystack).find()) {
                detected.add(candidate.product());
            }
        }
        // A concrete Db2 platform already names the product family; a shared
        // signal such as SQLCODE must not add the generic alias as a second
        // product and turn a single-platform question into an ambiguous one.
        if (detected.contains(DB2_ZOS) || detected.contains(DB2_LUW)) {
            detected.remove(DB2);
        }
        return List.copyOf(detected);
    }

    private static Set<String> explicitProductNames(String query, String maskedText) {
        Set<String> names = new LinkedHashSet<>();
        for (ProductPattern candidate : EXPLICIT_NAME_PATTERNS) {
            String haystack = isGenericDb2OrZos(candidate.product()) ? maskedText : query;
            if (candidate.pattern().matcher(haystack).find()) {
                names.add(candidate.product());
            }
        }
        if (names.contains(DB2_ZOS) || names.contains(DB2_LUW)) {
            names.remove(DB2);
        }
        return names;
    }

    private static String genericText(String query) {
        return withoutDb2PlatformPhrases(query);
    }

    private static boolean isGenericDb2OrZos(String product) {
        return "db2".equals(product) || "zos".equals(product);
    }

    /**
     * Compound platform names ("Db2 for z/OS", "Db2 LUW") name one concrete
     * Db2 platform, not the generic Db2 product plus the z/OS product. Mask
     * those phrases before the generic db2/zos patterns run so a Db2 platform
     * question is not misread as a multi-product question.
     */
    private static String withoutDb2PlatformPhrases(String query) {
        String masked = DB2_ZOS_PHRASE.matcher(query).replaceAll(" ");
        return DB2_LUW_PHRASE.matcher(masked).replaceAll(" ");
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
