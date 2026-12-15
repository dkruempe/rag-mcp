package io.github.dkruempe.kb.web;

import java.util.Locale;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.search.StatsService.KbStats;

/**
 * Read-only HTML for the runtime status page. The page uses the shared layout
 * from {@link PageChrome} and static assets from {@code /assets/}; every dynamic
 * value is HTML-escaped and there are no mutating controls.
 */
public final class StatusPageRenderer {

    private StatusPageRenderer() {
    }

    /**
     * @param stats      nullable; the page keeps rendering when stats are unavailable
     * @param statsError nullable; shown escaped when {@code stats} is null
     */
    public static String render(RuntimeStatus status, KbStats stats, String statsError) {
        return render(status, stats, statsError, null, false);
    }

    /**
     * @param capturedAt when the shown values were measured; may be null
     * @param stale      true when a persisted snapshot is past its stale window
     */
    public static String render(RuntimeStatus status, KbStats stats, String statsError,
            java.time.Instant capturedAt, boolean stale) {
        StringBuilder html = new StringBuilder(8192);
        html.append(PageChrome.head("kb status"));
        html.append(PageChrome.header("status"));
        html.append("<main id=\"main\" class=\"site-main\">\n");

        appendHero(html, status, stale);
        html.append(StatusPresentation.summary(status, stale,
                capturedAt == null ? null : capturedAt.toString(), false, false));
        appendNextStep(html, status);
        appendReasons(html, status);
        appendCounts(html, stats, statsError);
        appendDetails(html, status);
        appendQuickLinks(html);

        html.append("</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static void appendHero(StringBuilder html, RuntimeStatus status, boolean stale) {
        String state = status.status().name();
        html.append("<section class=\"hero hero-status\">\n")
                .append("<div class=\"hero-copy\">\n")
                .append("<p class=\"eyebrow\">Runtime status</p>\n")
                .append("<h1>Knowledge base is ")
                .append(PageChrome.escape(state.toLowerCase(Locale.ROOT)))
                .append("</h1>\n")
                .append("<p class=\"lead\">Read-only runtime view of Derby, Lucene and the index. ")
                .append("The banner explains what the current state means; the technical ")
                .append("checks stay available further down.</p>\n")
                .append("<div class=\"page-head-actions\">\n")
                .append("<a class=\"btn btn-primary\" href=\"/search\">Search the knowledge base</a>\n")
                .append("<a class=\"btn\" href=\"/dashboard\">Back to dashboard</a>\n")
                .append("<a class=\"btn btn-ghost\" href=\"/actuator/health\">Health endpoint</a>\n")
                .append("</div>\n")
                .append("</div>\n")
                .append("<div class=\"hero-status\" role=\"status\">\n")
                .append("<span class=\"hero-status-label\">Current state</span>\n")
                .append(PageChrome.badge(state)).append('\n');
        if (stale) {
            html.append("<span class=\"badge badge-warning\" title=\"Persisted snapshot is "
                    + "older than the stale window\">STALE</span>\n");
        }
        html.append(checkedAt(status))
                .append("</div>\n")
                .append("</section>\n");
    }

    private static void appendNextStep(StringBuilder html, RuntimeStatus status) {
        String tone = switch (status.status()) {
            case READY -> "callout-success";
            case DEGRADED -> "callout-warning";
            case DOWN -> "callout-danger";
        };
        String icon = switch (status.status()) {
            case READY -> "&#10003;";
            case DEGRADED -> "!";
            case DOWN -> "&times;";
        };
        String nextStep = status.nextStep() == null || status.nextStep().isBlank()
                ? "No action required." : status.nextStep();
        html.append("<section class=\"callout ").append(tone)
                .append("\" aria-labelledby=\"next-step-title\">\n")
                .append("<span class=\"callout-icon\" aria-hidden=\"true\">").append(icon)
                .append("</span>\n")
                .append("<div class=\"callout-body\">\n")
                .append("<h2 id=\"next-step-title\">Next step</h2>\n")
                .append("<p>").append(PageChrome.escape(nextStep)).append("</p>\n")
                .append("</div>\n</section>\n");
    }

    private static void appendReasons(StringBuilder html, RuntimeStatus status) {
        html.append("<section class=\"card\" aria-labelledby=\"reasons-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"reasons-title\">Reasons</h2>\n")
                .append("<p class=\"card-subtitle\">What the runtime check reported.</p>\n")
                .append("</div>\n");
        if (!status.reasons().isEmpty()) {
            html.append("<span class=\"badge badge-neutral\">")
                    .append(status.reasons().size()).append("</span>\n");
        }
        html.append("</div>\n");
        if (status.reasons().isEmpty()) {
            if (status.status() == RuntimeStatus.Status.READY) {
                html.append("<p class=\"empty-state empty-state-success\">")
                        .append("No issues reported. Derby and Lucene agree.</p>\n");
            } else {
                html.append("<p class=\"empty-state\">No reasons reported.</p>\n");
            }
        } else {
            html.append("<ul class=\"reason-list\">\n");
            for (String reason : status.reasons()) {
                html.append("<li>").append(PageChrome.escape(reason)).append("</li>\n");
            }
            html.append("</ul>\n");
        }
        html.append("</section>\n");
    }

    private static void appendCounts(StringBuilder html, KbStats stats, String statsError) {
        html.append("<section class=\"card\" aria-labelledby=\"counts-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"counts-title\">At a glance</h2>\n")
                .append("<p class=\"card-subtitle\">Documents, chunks, sources and query activity.</p>\n")
                .append("</div>\n</div>\n");
        if (stats == null) {
            html.append("<p class=\"empty-state empty-state-warning\">Stats unavailable");
            if (statsError != null && !statsError.isBlank()) {
                html.append(": ").append(PageChrome.escape(statsError));
            }
            html.append(".</p>\n</section>\n");
            return;
        }

        String indexedChunks = stats.indexedChunks() < 0
                ? null : Long.toString(stats.indexedChunks());
        long coverage = stats.embeddingCoverageRatio() > 0
                ? Math.round(stats.embeddingCoverageRatio() * 100)
                : (stats.chunks() > 0
                        ? Math.round(100.0 * Math.min(stats.coveredChunks(), stats.chunks())
                                / stats.chunks())
                        : 0);
        html.append("<div class=\"metric-grid\">\n")
                .append(PageChrome.metricCard("Documents", Long.toString(stats.documents())))
                .append(PageChrome.metricCard("Chunks (Derby)", Long.toString(stats.chunks()),
                        "derby_rev=" + stats.derbyRev()))
                .append(PageChrome.metricCard("Indexed chunks (Lucene)", indexedChunks,
                        "lucene_gen=" + stats.luceneGen()))
                .append(PageChrome.metricCard("Index coverage", coverage + " %",
                        stats.derbyRev() == 0 ? "No index generation yet"
                                : "lucene_gen=" + stats.luceneGen()))
                .append(PageChrome.metricCard("Sources",
                        Integer.toString(stats.sources() == null ? 0 : stats.sources().size())))
                .append(PageChrome.metricCard("Embedded chunks",
                        Long.toString(stats.coveredChunks()),
                        "Embedded vectors: " + stats.embeddedVectors()))
                .append(PageChrome.metricCard("Queries logged",
                        Long.toString(stats.queryCount())))
                .append(PageChrome.metricCard("Failed documents",
                        Long.toString(stats.failedDocuments()),
                        stats.unresolvedSkippedItems() + " unresolved skipped items"))
                .append(PageChrome.metricCard("Embeddings",
                        stats.embeddingAvailable() ? "Available" : "Unavailable",
                        embeddingsHint(stats)))
                .append("</div>\n")
                .append("</section>\n");
    }

    private static void appendDetails(StringBuilder html, RuntimeStatus status) {
        html.append("<section class=\"card\" aria-labelledby=\"details-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"details-title\">Runtime details</h2>\n")
                .append("<p class=\"card-subtitle\">Raw checks from the same source as ")
                .append("<code>/actuator/health</code>.</p>\n")
                .append("</div>\n</div>\n");
        Map<String, Object> details = status.details();
        if (details.isEmpty()) {
            html.append("<p class=\"empty-state\">No runtime details reported.</p>\n");
        } else {
            html.append("<details class=\"details-panel\">\n")
                    .append("<summary>Show raw runtime checks <span class=\"summary-hint\">(")
                    .append(details.size()).append(" values)</span></summary>\n")
                    .append("<div class=\"details-body\">\n")
                    .append("<dl class=\"facts\">\n");
            details.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> html.append("<dt>").append(PageChrome.escape(entry.getKey()))
                            .append("</dt><dd>")
                            .append(PageChrome.escape(entry.getValue() == null
                                    ? "-" : String.valueOf(entry.getValue())))
                            .append("</dd>\n"));
            html.append("</dl>\n</div>\n</details>\n");
        }
        html.append("</section>\n");
    }

    private static void appendQuickLinks(StringBuilder html) {
        html.append("<section class=\"card\" aria-labelledby=\"explore-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"explore-title\">Explore</h2>\n")
                .append("<p class=\"card-subtitle\">Read-only views with no actions.</p>\n")
                .append("</div>\n</div>\n")
                .append("<div class=\"link-grid\">\n")
                .append("<a class=\"link-card\" href=\"/dashboard\">")
                .append("<span class=\"link-card-title\">Dashboard</span>")
                .append("<span class=\"link-card-desc\">Index health, sources and recent ingest jobs.</span>")
                .append("</a>\n")
                .append("<a class=\"link-card\" href=\"/search\">")
                .append("<span class=\"link-card-title\">Search</span>")
                .append("<span class=\"link-card-desc\">Query the knowledge base and open cited documents.</span>")
                .append("</a>\n")
                .append("<a class=\"link-card\" href=\"/documents\">")
                .append("<span class=\"link-card-title\">Documents</span>")
                .append("<span class=\"link-card-desc\">Browse the corpus by source, product ")
                .append("and language.</span>")
                .append("</a>\n")
                .append("<a class=\"link-card\" href=\"/actuator/health\">")
                .append("<span class=\"link-card-title\">Health endpoint</span>")
                .append("<span class=\"link-card-desc\">The machine-readable view used by monitoring.</span>")
                .append("</a>\n")
                .append("</div>\n</section>\n");
    }

    private static String checkedAt(RuntimeStatus status) {
        Object checkedAt = status.details().get("checked_at");
        if (checkedAt == null || String.valueOf(checkedAt).isBlank()) {
            return "<p class=\"meta\">Checked just now.</p>\n";
        }
        return "<p class=\"meta\">Checked at <span class=\"checked-at\">"
                + PageChrome.escape(String.valueOf(checkedAt)) + "</span></p>\n";
    }

    private static String embeddingsHint(KbStats stats) {
        if (stats.embeddingAvailable()) {
            return stats.embeddingModel() == null || stats.embeddingModel().isBlank()
                    ? "Vector search enabled" : "Model " + stats.embeddingModel();
        }
        return "Keyword search only";
    }
}
