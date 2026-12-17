package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One place for every next-step suggestion a search response carries.
 *
 * <p>Suggestions arrive from different layers: an empty page, an unanswerable
 * verdict, a mixed Db2 platform, several candidate products and the query
 * planner's ambiguities. Rendering them independently produced duplicates and
 * occasionally two product hints for the same question. This class assigns an
 * action, de-duplicates by action + meaning (case, punctuation and whitespace
 * are normalised) and keeps the longest wording while preserving the priority
 * of the first occurrence. Identical wording with a different action is never
 * dropped as a duplicate.</p>
 *
 * <p>Limitation: the six-item cap drops lower-priority suggestions without a
 * truncation flag in the current response shape.</p>
 */
public final class FollowUps {

    public static final String ACTION_SET_PRODUCT = "set_product";
    public static final String ACTION_CLARIFY = "clarify";
    public static final String ACTION_VERIFY = "verify_evidence";
    public static final String ACTION_SEARCH = "search";
    public static final String ACTION_NARROW = "narrow";

    /** @param action machine-readable next step, {@code text} the caller-facing wording */
    public record FollowUp(String action, String text) {
        public FollowUp {
            action = action == null ? ACTION_CLARIFY : action;
            text = text == null ? "" : text.strip();
        }
    }

    private static final int MAX_FOLLOW_UPS = 6;

    private FollowUps() {
    }

    /** Classifies a raw suggestion by its wording. */
    public static FollowUp classify(String suggestion) {
        String lower = suggestion == null ? "" : suggestion.toLowerCase(Locale.ROOT);
        String action;
        if (lower.contains("set product") || lower.contains("product=")
                || lower.contains("add product") || lower.contains("product name")
                || lower.contains("change the product filter")
                || (lower.contains("belongs to") && lower.contains("asks for"))) {
            action = ACTION_SET_PRODUCT;
        } else if (lower.contains("verify") || lower.contains("kb_get_document")) {
            // Explicit verification wording wins over version/platform wording:
            // "verify the version with kb_get_document" asks to verify evidence.
            action = ACTION_VERIFY;
        } else if (lower.contains("version") || lower.contains("platform")
                || lower.contains("db2-luw") || lower.contains("db2-zos")) {
            action = ACTION_NARROW;
        } else if (lower.contains("not enough evidence") || lower.contains("answerab")) {
            action = ACTION_VERIFY;
        } else if (lower.contains("remove the") || lower.contains("narrow")
                || lower.contains("filter")) {
            action = ACTION_NARROW;
        } else {
            action = ACTION_SEARCH;
        }
        return new FollowUp(action, suggestion);
    }

    /**
     * Normalises and merges suggestions. A later suggestion whose normalised
     * text is already present (or contained in a kept one) is dropped; for the
     * same action, a longer wording replaces the shorter one in place.
     */
    public static List<FollowUp> unify(List<FollowUp> suggestions) {
        List<FollowUp> kept = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (FollowUp suggestion : suggestions) {
            if (suggestion == null || suggestion.text().isBlank()) {
                continue;
            }
            String key = normalize(suggestion.text());
            String dedupKey = suggestion.action() + "\u0000" + key;
            if (!seen.add(dedupKey)) {
                continue;
            }
            boolean merged = false;
            for (int index = 0; index < kept.size(); index++) {
                FollowUp existing = kept.get(index);
                if (!existing.action().equals(suggestion.action())) {
                    continue;
                }
                String existingKey = normalize(existing.text());
                if (key.contains(existingKey) || existingKey.contains(key)) {
                    if (suggestion.text().length() > existing.text().length()) {
                        kept.set(index, suggestion);
                    }
                    merged = true;
                    break;
                }
                if (ACTION_SET_PRODUCT.equals(existing.action())) {
                    Set<String> existingProducts = productValues(existing.text());
                    Set<String> suggestionProducts = productValues(suggestion.text());
                    if (existingProducts.isEmpty() && suggestionProducts.isEmpty()) {
                        if (suggestion.text().length() > existing.text().length()) {
                            kept.set(index, suggestion);
                        }
                        merged = true;
                        break;
                    }
                    if (existingProducts.equals(suggestionProducts)
                            || existingProducts.isEmpty() || suggestionProducts.isEmpty()) {
                        if (existingProducts.isEmpty() && !suggestionProducts.isEmpty()) {
                            kept.set(index, suggestion);
                        }
                        merged = true;
                        break;
                    }
                }
            }
            if (!merged) {
                kept.add(suggestion);
            }
        }
        List<FollowUp> prioritized = new ArrayList<>(kept);
        prioritized.sort(Comparator.comparingInt(
                (FollowUp followUp) -> priority(followUp.action())));
        return List.copyOf(prioritized.subList(0,
                Math.min(MAX_FOLLOW_UPS, prioritized.size())));
    }

    /** Convenience for callers that only have strings. */
    public static List<FollowUp> unifyStrings(List<String> suggestions) {
        List<FollowUp> classified = new ArrayList<>();
        for (String suggestion : suggestions) {
            if (suggestion != null && !suggestion.isBlank()) {
                classified.add(classify(suggestion));
            }
        }
        return unify(classified);
    }

    public static List<String> render(List<FollowUp> followUps) {
        List<String> texts = new ArrayList<>(followUps.size());
        for (FollowUp followUp : followUps) {
            if (!followUp.text().isBlank()) {
                texts.add(followUp.text());
            }
        }
        return List.copyOf(texts);
    }

    public static List<Map<String, Object>> toMaps(List<FollowUp> followUps) {
        List<Map<String, Object>> maps = new ArrayList<>(followUps.size());
        for (FollowUp followUp : followUps) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("action", followUp.action());
            map.put("text", followUp.text());
            maps.add(map);
        }
        return List.copyOf(maps);
    }

    private static Set<String> productValues(String text) {
        Set<String> values = new LinkedHashSet<>();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)product\\s*=\\s*([a-z0-9-]+)").matcher(text);
        while (matcher.find()) {
            values.add(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return values;
    }

    private static int priority(String action) {
        return switch (action == null ? "" : action) {
            case ACTION_SET_PRODUCT -> 0;
            case ACTION_CLARIFY -> 1;
            case ACTION_VERIFY -> 2;
            case ACTION_NARROW -> 3;
            case ACTION_SEARCH -> 4;
            default -> 5;
        };
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
    }
}
