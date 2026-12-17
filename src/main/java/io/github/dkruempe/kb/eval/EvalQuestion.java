package io.github.dkruempe.kb.eval;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * One gold-standard retrieval question. The expected answer is identified by a
 * document (stable source + external id, or a title regex as a fallback) and,
 * optionally, a section heading. Matching is deliberately section-level: a hit
 * on the right page but the wrong section does not count.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record EvalQuestion(
        String id,
        String question,
        Category category,
        String source,
        String product,
        String externalId,
        String titleRegex,
        String headingContains,
        List<String> mustContainTerms,
        String activateVia) {

    /**
     * Compatibility constructor for callers without the optional
     * {@code activate_via} annotation (all existing eval sets).
     */
    public EvalQuestion(String id, String question, Category category, String source,
            String product, String externalId, String titleRegex, String headingContains,
            List<String> mustContainTerms) {
        this(id, question, category, source, product, externalId, titleRegex, headingContains,
                mustContainTerms, null);
    }

    public enum Category {
        IDENTIFIER("identifier"),
        NATURAL_EN("en-natural"),
        PARAPHRASE_DE("de-paraphrase"),
        TABLE("table"),
        CODE("code"),
        ERROR("error"),
        MULTI_PAGE("multi-page"),
        SYNTAX("syntax"),
        HEADING("heading");

        private final String slug;

        Category(String slug) {
            this.slug = slug;
        }

        @JsonValue
        public String slug() {
            return slug;
        }

        @JsonCreator
        public static Category from(String value) {
            if (value == null) {
                return null;
            }
            String normalized = value.strip().toLowerCase(java.util.Locale.ROOT);
            for (Category category : values()) {
                if (category.slug.equals(normalized) || category.name().equalsIgnoreCase(normalized)) {
                    return category;
                }
            }
            throw new IllegalArgumentException("Unknown category '" + value
                    + "' (expected identifier, en-natural, de-paraphrase, table, code, "
                    + "error, multi-page, syntax or heading)");
        }
    }

    public EvalQuestion {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question is required");
        }
        category = category == null ? Category.NATURAL_EN : category;
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source is required");
        }
        product = blankToNull(product);
        boolean hasExternalId = externalId != null && !externalId.isBlank();
        boolean hasTitleRegex = titleRegex != null && !titleRegex.isBlank();
        if (hasExternalId == hasTitleRegex) {
            throw new IllegalArgumentException(
                    "exactly one of external_id or title_regex is required");
        }
        headingContains = blankToNull(headingContains);
        if (mustContainTerms == null) {
            mustContainTerms = List.of();
        } else {
            List<String> terms = new java.util.ArrayList<>(mustContainTerms.size());
            for (String term : mustContainTerms) {
                if (term == null || term.isBlank()) {
                    throw new IllegalArgumentException(
                            "must_contain_terms must not contain blank entries");
                }
                terms.add(term.strip());
            }
            mustContainTerms = List.copyOf(terms);
        }
        activateVia = blankToNull(activateVia);
        if (activateVia != null && !List.of("lookup", "identifier", "cell").contains(activateVia)) {
            throw new IllegalArgumentException(
                    "activate_via must be one of lookup, identifier or cell");
        }
    }

    public String expectedDescription() {
        return externalId != null ? externalId : "title ~ /" + titleRegex + "/";
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
