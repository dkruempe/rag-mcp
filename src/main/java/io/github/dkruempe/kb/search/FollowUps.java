package io.github.dkruempe.kb.search;

import java.util.ArrayList;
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
 * action, de-duplicates by meaning (case, punctuation and whitespace are
 * normalised) and keeps the longest wording while preserving the priority of
 * the first occurrence.</p>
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
                || lower.contains("set product=")) {
            action = ACTION_SET_PRODUCT;
        } else if (lower.contains("version") || lower.contains("platform")
                || lower.contains("db2-luw") || lower.contains("db2-zos")) {
            action = ACTION_NARROW;
        } else if (lower.contains("verify") || lower.contains("kb_get_document")
                || lower.contains("not enough evidence") || lower.contains("answerab")) {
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
            if (!seen.add(key)) {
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
            }
            if (!merged) {
                kept.add(suggestion);
            }
            if (kept.size() >= MAX_FOLLOW_UPS) {
                break;
            }
        }
        return List.copyOf(kept);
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

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
    }
}
