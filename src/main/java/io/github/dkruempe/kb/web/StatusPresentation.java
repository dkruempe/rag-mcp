package io.github.dkruempe.kb.web;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.dkruempe.kb.config.RuntimeStatus;

/**
 * Shared, explained health banner for the dashboard and the status page.
 *
 * <p>The runtime status is honest but terse: {@code DEGRADED} plus a list of
 * reasons and one next step. Normal users need to know what that means for
 * them, which component is affected and what to do next. This class turns the
 * existing {@link RuntimeStatus} into that view without adding any new probe or
 * database query. It never invents a cause: the reasons and the recommended
 * action are rendered verbatim.</p>
 */
public final class StatusPresentation {

    private StatusPresentation() {
    }

    /**
     * @param status      current runtime status from the snapshot service
     * @param stale       true when the snapshot is older than the stale window
     * @param capturedAt  measured timestamp, may be null or blank
     * @param showDetails true to include the raw list of reported reasons
     * @return trusted HTML for the complete health banner
     */
    public static String summary(RuntimeStatus status, boolean stale, String capturedAt,
            boolean showDetails) {
        return summary(status, stale, capturedAt, showDetails, true);
    }

    /**
     * @param includeNextStep true to render the recommended action inside the
     *                        banner; false when the page renders its own
     *                        step-by-step action block
     */
    public static String summary(RuntimeStatus status, boolean stale, String capturedAt,
            boolean showDetails, boolean includeNextStep) {
        RuntimeStatus.Status state = status == null ? RuntimeStatus.Status.DOWN
                : status.status();
        String tone = tone(state);
        String icon = icon(state);
        StringBuilder html = new StringBuilder(4096);
        html.append("<section class=\"status-banner status-banner-").append(tone)
                .append(" callout-")
                .append(switch (state) {
                    case READY -> "success";
                    case DEGRADED -> "warning";
                    case DOWN -> "danger";
                })
                .append("\" aria-labelledby=\"status-summary-title\">\n")
                .append("<div class=\"status-banner-head\">\n")
                .append("<span class=\"status-orb\" aria-hidden=\"true\">").append(icon)
                .append("</span>\n")
                .append("<div class=\"status-banner-copy\">\n")
                .append("<p class=\"eyebrow\">System health</p>\n")
                .append("<h2 id=\"status-summary-title\">")
                .append(PageChrome.escape(headline(state))).append("</h2>\n")
                .append("<p class=\"status-lead\">").append(PageChrome.escape(impact(state)))
                .append("</p>\n")
                .append("</div>\n")
                .append("<span class=\"status-banner-badges\">")
                .append(PageChrome.badge(state.name()));
        if (stale) {
            html.append("<span class=\"badge badge-warning\" title=\"Persisted snapshot is "
                    + "older than the stale window\">STALE</span>");
        }
        html.append("</span>\n</div>\n");

        List<String> reasons = status == null ? List.of() : status.reasons();
        String nextStep = status == null || status.nextStep() == null
                || status.nextStep().isBlank() ? "No action required." : status.nextStep();
        List<String> components = components(status);

        html.append("<div class=\"status-facts\">\n")
                .append(fact("What this means", impact(state), false))
                .append(fact("Affected components",
                        components.isEmpty() ? "No component is reporting a problem."
                                : String.join(", ", components), false));
        if (includeNextStep) {
            html.append(fact("Recommended next step", nextStep, true));
        }
        html.append("</div>\n");

        if (showDetails && !reasons.isEmpty()) {
            html.append("<details class=\"details-panel status-reasons\">\n")
                    .append("<summary>What the runtime check reported (")
                    .append(reasons.size())
                    .append(reasons.size() == 1 ? " issue)" : " issues)")
                    .append("</summary>\n<div class=\"details-body\">\n")
                    .append("<ul class=\"reason-list\">\n");
            for (String reason : reasons) {
                html.append("<li>").append(PageChrome.escape(reason)).append("</li>\n");
            }
            html.append("</ul>\n</div>\n</details>\n");
        } else if (showDetails && state == RuntimeStatus.Status.READY) {
            html.append("<p class=\"empty-state empty-state-success\">")
                    .append("No issues reported. Derby and Lucene agree.</p>\n");
        }

        html.append("<p class=\"status-foot\">")
                .append("<span>").append(checkedAt(capturedAt, status)).append("</span>")
                .append("<a href=\"/status\">Open system diagnostics ")
                .append("<span aria-hidden=\"true\">&rarr;</span></a>")
                .append("</p>\n")
                .append("</section>\n");
        return html.toString();
    }

    /** Short status headline used in banners and page intros. */
    public static String headline(RuntimeStatus.Status state) {
        return switch (state) {
            case READY -> "All systems operational";
            case DEGRADED -> "Running with limitations";
            case DOWN -> "Service unavailable";
        };
    }

    /** Plain-language consequence of the current state. */
    public static String impact(RuntimeStatus.Status state) {
        return switch (state) {
            case READY -> "Search, document reading and ingestion are available.";
            case DEGRADED -> "Search stays available, but index freshness, embeddings or "
                    + "ingestion may be incomplete until the listed checks pass.";
            case DOWN -> "Search and document updates may fail until the failing component "
                    + "is reachable again.";
        };
    }

    /**
     * Components named by the existing reasons or by the well-known runtime
     * detail keys. The mapping only groups vocabulary the status service already
     * emits; it does not diagnose anything beyond that.
     */
    public static List<String> components(RuntimeStatus status) {
        if (status == null) {
            return List.of();
        }
        Set<String> found = new LinkedHashSet<>();
        for (String reason : status.reasons()) {
            String lower = reason == null ? "" : reason.toLowerCase(Locale.ROOT);
            if (lower.contains("derby") || lower.contains("database")) {
                found.add("Database (Derby)");
            }
            if (lower.contains("lucene") || lower.contains("index")
                    || lower.contains("chunk counts") || lower.contains("ann")) {
                found.add("Search index (Lucene)");
            }
            if (lower.contains("embedding") || lower.contains("rerank")
                    || lower.contains("model") || lower.contains("onnx")) {
                found.add("Embeddings and reranking");
            }
            if (lower.contains("failed documents") || lower.contains("skipped")
                    || lower.contains("ingest")) {
                found.add("Ingestion");
            }
        }
        Map<String, Object> details = status.details();
        if ("unreachable".equals(String.valueOf(details.get("lucene")))
                || "unreachable".equals(String.valueOf(details.get("derby")))) {
            found.add("Database (Derby)");
        }
        if (found.isEmpty() && status.status() == RuntimeStatus.Status.READY) {
            found.add("Database and search index");
        }
        return new ArrayList<>(found);
    }

    private static String fact(String label, String value, boolean strong) {
        return "<div class=\"status-fact\">\n<p class=\"status-fact-label\">"
                + PageChrome.escape(label) + "</p>\n<p class=\"status-fact-value"
                + (strong ? " status-fact-strong" : "") + "\">"
                + PageChrome.escape(value) + "</p>\n</div>\n";
    }

    private static String checkedAt(String capturedAt, RuntimeStatus status) {
        String value = capturedAt;
        if ((value == null || value.isBlank()) && status != null) {
            Object detail = status.details().get("checked_at");
            value = detail == null ? null : String.valueOf(detail);
        }
        if (value == null || value.isBlank()) {
            return "Checked just now.";
        }
        return "Checked at " + value;
    }

    private static String tone(RuntimeStatus.Status state) {
        return switch (state) {
            case READY -> "ready";
            case DEGRADED -> "degraded";
            case DOWN -> "down";
        };
    }

    private static String icon(RuntimeStatus.Status state) {
        return switch (state) {
            case READY -> "&#10003;";
            case DEGRADED -> "!";
            case DOWN -> "&times;";
        };
    }
}
