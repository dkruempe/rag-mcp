package io.github.dkruempe.kb.index;

import java.util.Locale;

/**
 * Query-time downrank for structural pages that are not answers: Antora
 * navigation pages ({@code /index.adoc}, {@code /index.html}) and the generated
 * application-properties appendix. Both remain searchable; the multiplier only
 * stops them from outranking a real section.
 */
final class SourcePenalty {

    private SourcePenalty() {
    }

    /** Combined multiplier; 1.0 when both penalties are disabled. */
    static double factor(String uri, String title, double navigationPenalty,
            double appendixPenalty) {
        double factor = 1.0;
        if (navigationPenalty > 0.0 && isNavigation(uri)) {
            factor *= navigationPenalty;
        }
        if (appendixPenalty > 0.0 && isAppendix(uri, title)) {
            factor *= appendixPenalty;
        }
        return factor;
    }

    static boolean isNavigation(String uri) {
        if (uri == null) {
            return false;
        }
        String lowered = uri.toLowerCase(Locale.ROOT);
        return lowered.endsWith("/index.adoc") || lowered.endsWith("/index.html");
    }

    static boolean isAppendix(String uri, String title) {
        if (title != null && title.equalsIgnoreCase("Common Application Properties")) {
            return true;
        }
        return uri != null
                && uri.toLowerCase(Locale.ROOT).endsWith("application-properties.html");
    }
}
