package io.github.dkruempe.kb.eval;

import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * One negative probe for the answerability gate: a question the corpus must
 * report as unanswerable. {@code anchor_terms} are the tokens that would prove
 * coverage; if any of them starts matching, the corpus grew and the probe has
 * to be replaced instead of relabelled.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record AnswerabilityProbe(
        String id,
        String question,
        Kind kind,
        String lang,
        String product,
        List<String> anchorTerms,
        String why) {

    public enum Kind {
        OFF_CORPUS("off-corpus"),
        NEAR_MISS("near-miss"),
        AMBIGUOUS("ambiguous"),
        WRONG_PRODUCT("wrong-product"),
        INSUFFICIENT_EVIDENCE("insufficient-evidence");

        private final String slug;

        Kind(String slug) {
            this.slug = slug;
        }

        @JsonValue
        public String slug() {
            return slug;
        }

        @JsonCreator
        public static Kind from(String value) {
            if (value == null) {
                return null;
            }
            String normalized = value.strip().toLowerCase(Locale.ROOT);
            for (Kind kind : values()) {
                if (kind.slug.equals(normalized) || kind.name().equalsIgnoreCase(normalized)) {
                    return kind;
                }
            }
            throw new IllegalArgumentException("Unknown kind '" + value
                    + "' (expected one of " + java.util.Arrays.stream(values())
                            .map(Kind::slug).toList() + ")");
        }
    }

    public AnswerabilityProbe {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question is required");
        }
        if (kind == null) {
            throw new IllegalArgumentException("kind is required");
        }
        lang = blankToNull(lang);
        lang = lang == null ? "en" : lang.toLowerCase(Locale.ROOT);
        if (!"en".equals(lang) && !"de".equals(lang)) {
            throw new IllegalArgumentException("lang must be 'en' or 'de', was '" + lang + "'");
        }
        product = blankToNull(product);
        if (anchorTerms == null || anchorTerms.isEmpty()) {
            throw new IllegalArgumentException("anchor_terms must not be empty");
        }
        List<String> anchors = new java.util.ArrayList<>(anchorTerms.size());
        for (String anchor : anchorTerms) {
            String stripped = blankToNull(anchor);
            if (stripped == null) {
                throw new IllegalArgumentException("anchor_terms must not contain blank entries");
            }
            anchors.add(stripped);
        }
        anchorTerms = List.copyOf(anchors);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
