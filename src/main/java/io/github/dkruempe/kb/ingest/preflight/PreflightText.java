package io.github.dkruempe.kb.ingest.preflight;

import java.util.regex.Pattern;

/** Deterministic one-line rendering for report fields that may contain newlines. */
final class PreflightText {

    static final int MAX_TITLE = 100;
    static final int MAX_EXTERNAL_ID = 120;
    static final int MAX_MIME = 80;
    static final int MAX_HEADING = 120;
    static final int MAX_BODY = 200;
    static final int MAX_ERROR = 160;

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private PreflightText() {
    }

    /**
     * Collapses every whitespace run (including newlines) to one space and cuts
     * the result to at most {@code max} characters. An ellipsis is part of the
     * budget, so the returned value is stable for a given max.
     */
    static String oneLine(String value, int max) {
        if (value == null || max <= 0) {
            return "";
        }
        String normalized = WHITESPACE.matcher(value.strip()).replaceAll(" ");
        if (normalized.length() <= max) {
            return normalized;
        }
        if (max <= 3) {
            return normalized.substring(0, max);
        }
        return normalized.substring(0, max - 3) + "...";
    }
}
