package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.SearchHit;

/**
 * Groups ranked hits into document/section evidence clusters and marks
 * conflicts between them.
 *
 * <p>Two conflict levels are reported and neither decides which source is
 * right:</p>
 * <ul>
 *   <li><b>metadata</b> — the same heading exists under a different product or
 *       version; the documents may legitimately describe different releases.</li>
 *   <li><b>value</b> — two clusters state a different number, code or version
 *       for the same entity (for example "maximum length 255" versus "maximum
 *       length 32767"). The extractor is deliberately conservative: a value
 *       only counts when a quantity or technical code is preceded by an
 *       entity phrase, and values are normalised before comparison.</li>
 * </ul>
 *
 * <p>Every conflict carries the cluster keys, the entity, the competing
 * values and the scope (product/version/heading) as context. A caller can
 * therefore present the disagreement to a human instead of silently picking
 * one side.</p>
 */
public final class EvidenceClusters {

    /** One document/section group with lexical support and conflicts. */
    public record Cluster(String key, long docId, String product, String version,
            String headingPath, List<Long> chunkIds, List<Long> alsoIn, double support,
            String bestCitation, List<Conflict> conflicts) {

        public Cluster {
            chunkIds = chunkIds == null ? List.of() : List.copyOf(chunkIds);
            alsoIn = alsoIn == null ? List.of() : List.copyOf(alsoIn);
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }

        /** The first conflict of a type, for clients that only read one. */
        public Conflict firstOfType(String type) {
            for (Conflict conflict : conflicts) {
                if (conflict.type().equals(type)) {
                    return conflict;
                }
            }
            return null;
        }
    }

    /**
     * @param type      {@code metadata}, {@code value}, {@code version} or {@code product}
     * @param with      cluster keys that state a different value/scope
     * @param entity    normalised entity phrase, null for metadata conflicts
     * @param value     the value this cluster states, null for metadata conflicts
     * @param otherValues competing values keyed by cluster key
     * @param context   scope of this cluster (product/version/heading)
     * @param reason    machine-readable explanation
     */
    public record Conflict(String type, List<String> with, String entity, String value,
            Map<String, String> otherValues, String context, String reason) {

        public Conflict {
            with = with == null ? List.of() : List.copyOf(with);
            otherValues = otherValues == null ? Map.of() : Map.copyOf(otherValues);
        }
    }

    /**
     * A quantity or technical code with the entity phrase that introduces it.
     *
     * @param entity normalised words before the value
     * @param value  normalised value
     * @param raw    the matched text, for display
     */
    public record Claim(String entity, String value, String raw) {
    }

    private static final Pattern UNIT_VALUE = Pattern.compile(
            "(?iu)(\\d+(?:[.,]\\d+)?)\\s*(KB|MB|GB|TB|ms|sec(?:onds)?|min(?:utes)?|hours?|"
                    + "days?|bytes?|rows?|pages?|%)\\b");
    private static final Pattern VERSION_VALUE = Pattern.compile(
            "(?iu)\\b(?:v(?:ersion)?\\s*)?(\\d{1,2}(?:\\.\\d{1,2}){1,2})\\b");
    private static final Pattern CODE_VALUE = Pattern.compile(
            "(?iu)\\b(?:sqlcode|sqlstate|return code|error code|reason code|message id|"
                    + "abend)\\s*[:=]?\\s*([-+]?[A-Z0-9]{3,})\\b");
    /**
     * Bare numbers only count when the entity phrase names a configurable
     * quantity. Without that gate every page number would look like a value.
     */
    private static final Pattern BARE_VALUE = Pattern.compile(
            "(?iu)(?<![\\w.])(\\d{1,7})(?![\\d.])");
    private static final Set<String> CONFIG_ENTITY_HINTS = Set.of(
            "port", "timeout", "number", "size", "limit", "length", "count", "level",
            "threads", "connections", "rows", "pages", "interval", "capacity", "buffer",
            "memory", "heap", "depth", "width", "retries", "retry", "attempts", "pool",
            "queue", "batch", "chunk", "percentage", "ratio", "factor");
    private static final Pattern ENTITY_TAIL = Pattern.compile(
            "(?iu)([\\p{L}][\\p{L}\\p{N}_-]*(?:\\s+[\\p{L}][\\p{L}\\p{N}_-]*){0,4})\\s*$");
    private static final Set<String> ENTITY_STOPWORDS = Set.of(
            "the", "a", "an", "of", "is", "are", "be", "to", "in", "on", "for", "with", "and",
            "or", "as", "at", "by", "from", "this", "that", "it", "its", "value", "values",
            "maximum", "minimum", "default", "limit", "limits");
    private static final int MAX_CLAIMS_PER_CLUSTER = 24;

    private EvidenceClusters() {
    }

    public static List<Cluster> build(Collection<SearchHit> hits, String query) {
        Set<String> tokens = Answerability.contentTokens(query);
        Map<String, List<SearchHit>> groups = new LinkedHashMap<>();
        for (SearchHit hit : hits) {
            String key = hit.docId() + ":"
                    + (hit.sectionOrdinal() == null ? "-" : hit.sectionOrdinal());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(hit);
        }
        Map<String, List<Cluster>> byHeading = new LinkedHashMap<>();
        List<Cluster> clusters = new ArrayList<>();
        Map<String, List<Claim>> claimsByKey = new HashMap<>();
        for (Map.Entry<String, List<SearchHit>> entry : groups.entrySet()) {
            List<SearchHit> group = entry.getValue();
            SearchHit best = group.get(0);
            List<Claim> claims = claims(group);
            claimsByKey.put(entry.getKey(), claims);
            Cluster cluster = new Cluster(entry.getKey(), best.docId(), best.product(),
                    best.productVersion(), best.headingPath(),
                    group.stream().map(SearchHit::chunkId).toList(),
                    group.stream().skip(1).map(SearchHit::chunkId).toList(),
                    round4(lexicalSupport(tokens, group)), best.citation(), List.of());
            clusters.add(cluster);
            if (best.headingPath() != null && !best.headingPath().isBlank()) {
                byHeading.computeIfAbsent(best.headingPath().strip(), ignored -> new ArrayList<>())
                        .add(cluster);
            }
        }
        Map<String, List<Conflict>> conflicts = new HashMap<>();
        for (List<Cluster> sameHeading : byHeading.values()) {
            metadataConflicts(sameHeading, conflicts);
            valueConflicts(sameHeading, claimsByKey, conflicts);
        }
        List<Cluster> annotated = new ArrayList<>(clusters.size());
        for (Cluster cluster : clusters) {
            annotated.add(new Cluster(cluster.key(), cluster.docId(), cluster.product(),
                    cluster.version(), cluster.headingPath(), cluster.chunkIds(),
                    cluster.alsoIn(), cluster.support(), cluster.bestCitation(),
                    conflicts.getOrDefault(cluster.key(), List.of())));
        }
        return annotated;
    }

    /** Same heading under a different product/version. */
    private static void metadataConflicts(List<Cluster> sameHeading,
            Map<String, List<Conflict>> conflicts) {
        if (sameHeading.size() < 2) {
            return;
        }
        Set<String> scopes = new LinkedHashSet<>();
        for (Cluster cluster : sameHeading) {
            scopes.add(scope(cluster));
        }
        if (scopes.size() < 2) {
            return;
        }
        for (Cluster cluster : sameHeading) {
            List<String> others = sameHeading.stream()
                    .filter(other -> !other.key().equals(cluster.key()))
                    .map(Cluster::key)
                    .toList();
            conflict(conflicts, cluster.key(), new Conflict("metadata", others, null, null,
                    Map.of(), scope(cluster), "same heading, different product/version"));
        }
    }

    /**
     * A value conflict needs the same entity phrase in two clusters with
     * different normalised values. The classification only describes the
     * likely cause; it does not claim that one value is wrong.
     */
    private static void valueConflicts(List<Cluster> sameHeading,
            Map<String, List<Claim>> claimsByKey, Map<String, List<Conflict>> conflicts) {
        if (sameHeading.size() < 2) {
            return;
        }
        Map<String, Map<String, String>> valuesByEntity = new LinkedHashMap<>();
        for (Cluster cluster : sameHeading) {
            for (Claim claim : claimsByKey.getOrDefault(cluster.key(), List.of())) {
                valuesByEntity
                        .computeIfAbsent(claim.entity(), ignored -> new LinkedHashMap<>())
                        .putIfAbsent(cluster.key(), claim.value());
            }
        }
        for (Map.Entry<String, Map<String, String>> entityValues : valuesByEntity.entrySet()) {
            Map<String, String> byCluster = entityValues.getValue();
            Set<String> distinct = new LinkedHashSet<>(byCluster.values());
            if (byCluster.size() < 2 || distinct.size() < 2) {
                continue;
            }
            List<Cluster> claiming = sameHeading.stream()
                    .filter(cluster -> byCluster.containsKey(cluster.key()))
                    .toList();
            for (Cluster cluster : claiming) {
                String value = byCluster.get(cluster.key());
                if (value == null) {
                    continue;
                }
                Map<String, String> others = new LinkedHashMap<>();
                for (Map.Entry<String, String> entry : byCluster.entrySet()) {
                    if (!entry.getKey().equals(cluster.key()) && !entry.getValue().equals(value)) {
                        others.put(entry.getKey(), entry.getValue());
                    }
                }
                String type = byCluster.size() >= 2 && distinctProducts(claiming)
                        ? "product" : distinctVersions(claiming) ? "version" : "value";
                String reason = switch (type) {
                    case "product" -> "same claim, different product scope";
                    case "version" -> "same claim, different version scope";
                    default -> "same entity, different value";
                };
                conflict(conflicts, cluster.key(), new Conflict(type,
                        List.copyOf(others.keySet()), entityValues.getKey(), value,
                        others, scope(cluster), reason));
            }
        }
    }

    private static boolean distinctProducts(List<Cluster> clusters) {
        return clusters.stream().map(Cluster::product).distinct().count() > 1;
    }

    private static boolean distinctVersions(List<Cluster> clusters) {
        return clusters.stream().map(Cluster::version).distinct().count() > 1;
    }

    private static void conflict(Map<String, List<Conflict>> conflicts, String key,
            Conflict conflict) {
        List<Conflict> list = conflicts.computeIfAbsent(key, ignored -> new ArrayList<>());
        for (Conflict existing : list) {
            if (existing.type().equals(conflict.type())
                    && java.util.Objects.equals(existing.entity(), conflict.entity())
                    && java.util.Objects.equals(existing.value(), conflict.value())) {
                return;
            }
        }
        list.add(conflict);
    }

    private static String scope(Cluster cluster) {
        return (cluster.product() == null ? "" : cluster.product()) + "/"
                + (cluster.version() == null ? "" : cluster.version())
                + (cluster.headingPath() == null ? "" : " @" + cluster.headingPath());
    }

    /** Conservative claim extraction from the cluster's snippets. */
    public static List<Claim> claims(List<SearchHit> hits) {
        List<Claim> claims = new ArrayList<>();
        for (SearchHit hit : hits) {
            collectClaims(hit.snippet(), hit.headingPath(), claims);
            if (claims.size() >= MAX_CLAIMS_PER_CLUSTER) {
                break;
            }
        }
        return claims;
    }

    private static void collectClaims(String text, String heading, List<Claim> claims) {
        if (text == null || text.isBlank()) {
            return;
        }
        collect(CODE_VALUE, text, claims, false, false);
        collect(UNIT_VALUE, text, claims, true, false);
        collect(VERSION_VALUE, text, claims, true, false);
        collect(BARE_VALUE, text, claims, false, true);
    }

    /**
     * @param fullMatch use the whole match (keeps the unit) instead of group 1
     * @param configOnly accept only when the entity names a configurable quantity
     */
    private static void collect(Pattern pattern, String text, List<Claim> claims,
            boolean fullMatch, boolean configOnly) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && claims.size() < MAX_CLAIMS_PER_CLUSTER) {
            String value = normalizeValue(fullMatch ? matcher.group() : matcher.group(1));
            if (value.isBlank()) {
                continue;
            }
            String prefix = text.substring(Math.max(0, matcher.start() - 80), matcher.start());
            String entity = entityPhrase(prefix);
            if (entity.isBlank()) {
                continue;
            }
            if (configOnly && !namesConfigurableQuantity(entity)) {
                continue;
            }
            claims.add(new Claim(entity, value, matcher.group().strip()));
        }
    }

    private static boolean namesConfigurableQuantity(String entity) {
        for (String word : entity.split("\\s+")) {
            if (CONFIG_ENTITY_HINTS.contains(word)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Last few content words before the value. A sentence boundary or a
     * separator ends the phrase, so "port 5000" and "timeout 30 seconds" keep
     * distinct entities.
     */
    static String entityPhrase(String prefix) {
        String cleaned = prefix.replaceAll("[\\r\\n.;:()\\[\\]{}|]", " ").strip();
        Matcher matcher = ENTITY_TAIL.matcher(cleaned);
        if (!matcher.find()) {
            return "";
        }
        String[] words = matcher.group(1).toLowerCase(Locale.ROOT).split("\\s+");
        List<String> kept = new ArrayList<>();
        for (String word : words) {
            if (ENTITY_STOPWORDS.contains(word) || word.length() < 2) {
                continue;
            }
            kept.add(word);
        }
        if (kept.size() > 3) {
            kept = kept.subList(kept.size() - 3, kept.size());
        }
        return String.join(" ", kept);
    }

    /** Comma-separated numbers, unit suffixes and code prefixes are folded. */
    static String normalizeValue(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT)
                .replace(",", "")
                .replace("seconds", "sec")
                .replace("second", "sec")
                .replace("minutes", "min")
                .replace("minute", "min")
                .replace("bytes", "b")
                .replace("byte", "b")
                .strip();
    }

    private static double lexicalSupport(Collection<String> tokens, List<SearchHit> hits) {
        if (tokens.isEmpty()) {
            return 0.0;
        }
        int present = 0;
        for (String token : tokens) {
            String needle = token.toLowerCase(Locale.ROOT);
            boolean found = hits.stream().anyMatch(hit ->
                    (String.valueOf(hit.snippet()) + " " + String.valueOf(hit.headingPath()))
                            .toLowerCase(Locale.ROOT).contains(needle));
            if (found) {
                present++;
            }
        }
        return present / (double) tokens.size();
    }

    private static double round4(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
