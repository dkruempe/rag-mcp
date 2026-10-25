package org.example.kb.web;

import java.util.List;
import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.domain.SourceSummary;
import org.example.kb.search.StatsService.KbStats;

/**
 * Minimal, dependency-free HTML for the read-only dashboard. No JavaScript, no
 * external assets and no template engine; every dynamic value is HTML-escaped.
 * The page only reads status, stats and batch job history.
 */
public final class DashboardPageRenderer {

    private DashboardPageRenderer() {
    }

    /**
     * @param stats      nullable; metrics fall back to {@link RuntimeStatus#details()}
     * @param statsError nullable; shown escaped when {@code stats} is null
     * @param jobs       recent ingest executions, newest first
     * @param jobsError  nullable; when set, the job table is replaced by a note
     */
    public static String render(RuntimeStatus status, KbStats stats, String statsError,
            List<JobRun> jobs, String jobsError) {
        List<JobRun> runs = jobs == null ? List.of() : jobs;
        String state = status.status().name();
        String css = state.toLowerCase(java.util.Locale.ROOT);
        StringBuilder html = new StringBuilder(8192);
        html.append("""
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>kb dashboard</title>
                <style>
                :root { color-scheme: light dark; }
                * { box-sizing: border-box; }
                body { margin: 0; background: #f5f6f8; color: #1b1f24;
                  font-family: system-ui, -apple-system, "Segoe UI", sans-serif; line-height: 1.55; }
                main { max-width: 62rem; margin: 0 auto; padding: 2rem 1.25rem 3rem; }
                h1 { margin: 0 0 .25rem; font-size: 1.55rem; }
                h2 { margin: 0 0 .75rem; font-size: 1.05rem; }
                p { margin: .4rem 0; }
                .muted { color: #5c6672; font-size: .9rem; }
                .card { background: #ffffff; border: 1px solid #dfe3e8; border-radius: .65rem;
                  padding: 1.1rem 1.2rem; margin-top: 1rem; }
                .badge { display: inline-block; padding: .15rem .6rem; border-radius: 999px;
                  font-weight: 700; letter-spacing: .02em; }
                .ready { background: #e6f4ea; color: #1e6b34; }
                .degraded { background: #fff4e5; color: #8a4b00; }
                .down { background: #fde8e8; color: #9b1c1c; }
                ul { margin: .3rem 0 .3rem 1.2rem; padding: 0; }
                table { width: 100%; border-collapse: collapse; font-size: .92rem; }
                th, td { text-align: left; padding: .35rem .5rem; border-bottom: 1px solid #eceff2;
                  vertical-align: top; word-break: break-word; }
                thead th { color: #3c4650; font-weight: 600; }
                dl { display: grid; grid-template-columns: max-content 1fr; gap: .25rem 1rem; margin: 0; }
                dt { color: #3c4650; }
                dd { margin: 0; font-variant-numeric: tabular-nums; word-break: break-word; }
                code { font-family: ui-monospace, "SFMono-Regular", Consolas, monospace;
                  font-size: .9em; background: #f0f2f5; padding: .05rem .25rem; border-radius: .25rem; }
                .warn { color: #8a4b00; }
                footer { margin-top: 1.5rem; }
                </style>
                <style>
                """);
        html.append(PageChrome.NAV_CSS);
        html.append("""
                </style>
                </head>
                <body>
                <main>
                """);
        html.append(PageChrome.nav());
        html.append("""
                <h1>kb <span class="muted">/ dashboard</span></h1>
                <p class="muted">Read-only overview of the knowledge base, the Lucene index and recent
                ingest runs. No actions are available here.</p>
                """);

        appendStatus(html, status, css);
        appendMetrics(html, status, stats, statsError);
        appendSources(html, stats, statsError);
        appendJobs(html, runs, jobsError);
        appendLinks(html);

        html.append("""
                <footer class="muted">
                <p>Refresh the page to re-check runtime state. Health endpoint:
                <code>/actuator/health</code>. Job history comes from the Spring Batch metadata tables.</p>
                </footer>
                </main>
                </body>
                </html>
                """);
        return html.toString();
    }

    private static void appendStatus(StringBuilder html, RuntimeStatus status, String css) {
        html.append("<section class=\"card\">\n<h2>Status: <span class=\"badge ")
                .append(css).append("\">").append(escape(status.status().name()))
                .append("</span></h2>\n");
        Object checkedAt = status.details().get("checked_at");
        if (checkedAt != null) {
            html.append("<p class=\"muted\">Checked at ").append(escape(String.valueOf(checkedAt)))
                    .append("</p>\n");
        }
        html.append("<h2 style=\"margin-top:1rem\">Next step</h2>\n<p>")
                .append(escape(status.nextStep())).append("</p>\n");
        if (status.reasons().isEmpty()) {
            html.append("<p class=\"muted\" style=\"margin-top:1rem\">Reasons: none.</p>\n");
        } else {
            html.append("<h2 style=\"margin-top:1rem\">Reasons</h2>\n<ul>\n");
            for (String reason : status.reasons()) {
                html.append("<li>").append(escape(reason)).append("</li>\n");
            }
            html.append("</ul>\n");
        }
        html.append("</section>\n");
    }

    private static void appendMetrics(StringBuilder html, RuntimeStatus status, KbStats stats,
            String statsError) {
        Map<String, Object> details = status.details();
        html.append("<section class=\"card\">\n<h2>Metrics</h2>\n<dl>\n");
        metric(html, "Documents", text(stats == null ? null : stats.documents(),
                number(details.get("documents"))));
        metric(html, "Chunks (Derby)", text(stats == null ? null : stats.chunks(),
                number(details.get("chunks"))));
        metric(html, "Chunks (Lucene)", text(stats == null ? null : stats.indexedChunks(),
                number(details.get("indexed_chunks"))));
        metric(html, "Index lag", indexLag(status, stats));
        metric(html, "Embedded chunks", text(stats == null ? null : stats.embeddedChunks(), null));
        metric(html, "Embedding model", embeddings(stats));
        metric(html, "Queries logged", text(stats == null ? null : stats.queryCount(), null));
        html.append("</dl>\n");
        if (stats == null) {
            html.append("<p class=\"warn\">Stats unavailable");
            if (statsError != null && !statsError.isBlank()) {
                html.append(": ").append(escape(statsError));
            }
            html.append(".</p>\n");
        }
        html.append("</section>\n");
    }

    private static void appendSources(StringBuilder html, KbStats stats, String statsError) {
        html.append("<section class=\"card\">\n<h2>Sources</h2>\n");
        List<SourceSummary> sources = stats == null || stats.sources() == null
                ? List.of() : stats.sources();
        if (sources.isEmpty()) {
            if (stats == null) {
                html.append("<p class=\"warn\">Source list unavailable");
                if (statsError != null && !statsError.isBlank()) {
                    html.append(": ").append(escape(statsError));
                }
                html.append(".</p>\n");
            } else {
                html.append("<p>No sources registered.</p>\n");
            }
        } else {
            html.append("""
                    <table>
                    <thead><tr><th>Name</th><th>Kind</th><th>License</th><th>Enabled</th>
                    <th>Last sync</th><th>Documents</th></tr></thead>
                    <tbody>
                    """);
            for (SourceSummary source : sources) {
                html.append("<tr><td>").append(escape(source.name()));
                if (source.baseUri() != null && !source.baseUri().isBlank()) {
                    html.append("<div class=\"muted\">").append(escape(source.baseUri()))
                            .append("</div>");
                }
                html.append("</td><td>").append(source.kind() == null ? "-"
                        : escape(source.kind().name()))
                        .append("</td><td>").append(escape(source.licenseTag()))
                        .append("</td><td>").append(source.enabled() ? "yes" : "no")
                        .append("</td><td>").append(source.lastSyncAt() == null ? "-"
                                : escape(source.lastSyncAt().toString()))
                        .append("</td><td>").append(source.documentCount())
                        .append("</td></tr>\n");
            }
            html.append("</tbody>\n</table>\n");
        }
        html.append("</section>\n");
    }

    private static void appendJobs(StringBuilder html, List<JobRun> jobs, String jobsError) {
        html.append("<section class=\"card\">\n<h2>Recent ingest jobs</h2>\n");
        if (jobsError != null && !jobsError.isBlank()) {
            html.append("<p class=\"warn\">Job history unavailable: ")
                    .append(escape(jobsError)).append(".</p>\n");
        } else if (jobs.isEmpty()) {
            html.append("<p>No <code>ingestJob</code> executions recorded yet.</p>\n");
        } else {
            html.append("""
                    <table>
                    <thead><tr><th>Execution</th><th>Status</th><th>Started</th><th>Ended</th>
                    <th>Exit code</th></tr></thead>
                    <tbody>
                    """);
            for (JobRun job : jobs) {
                html.append("<tr><td>").append(job.id() == null ? "-" : job.id())
                        .append("</td><td>").append(escape(job.status()))
                        .append("</td><td>").append(blankAsDash(job.startedAt()))
                        .append("</td><td>").append(blankAsDash(job.endedAt()))
                        .append("</td><td>").append(escape(job.exitCode()))
                        .append("</td></tr>\n");
            }
            html.append("</tbody>\n</table>\n");
        }
        html.append("</section>\n");
    }

    private static void appendLinks(StringBuilder html) {
        html.append("""
                <section class="card">
                <h2>Views</h2>
                <ul>
                <li><a href="/status">Runtime status</a> &mdash; Derby, Lucene and detailed runtime checks.</li>
                <li><a href="/search">Search</a> &mdash; read-only search and document deep links.</li>
                <li><a href="/">Home</a> &mdash; the same status page as <code>/status</code>.</li>
                </ul>
                </section>
                """);
    }

    private static void metric(StringBuilder html, String label, String value) {
        html.append("<dt>").append(escape(label)).append("</dt><dd>");
        if (value == null) {
            html.append("<span class=\"muted\">unknown</span>");
        } else {
            html.append(escape(value));
        }
        html.append("</dd>\n");
    }

    private static String indexLag(RuntimeStatus status, KbStats stats) {
        Map<String, Object> details = status.details();
        Long derbyRev = number(details.get("derby_rev"));
        Long maxRev = number(details.get("max_document_rev"));
        if (derbyRev == null && stats != null) {
            derbyRev = stats.derbyRev();
        }
        Boolean lag = details.get("index_lag") instanceof Boolean value ? value : null;
        if (lag == null && derbyRev != null && maxRev != null) {
            lag = derbyRev < maxRev;
        }
        String flag = lag == null ? "unknown" : (lag ? "yes" : "no");
        return flag + " (derby_rev=" + (derbyRev == null ? "?" : derbyRev)
                + ", max_document_rev=" + (maxRev == null ? "?" : maxRev) + ")";
    }

    private static String embeddings(KbStats stats) {
        if (stats == null) {
            return null;
        }
        return stats.embeddingAvailable()
                ? "available (" + stats.embeddingModel() + ")"
                : "unavailable; keyword search only";
    }

    private static Long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String text(Long primary, Long fallback) {
        Long value = primary != null ? primary : fallback;
        return value == null ? null : String.valueOf(value);
    }

    private static String blankAsDash(String value) {
        return value == null || value.isBlank() ? "-" : escape(value);
    }

    private static String escape(String value) {
        return PageChrome.escape(value);
    }

    /**
     * One Spring Batch execution shown in the recent-jobs table.
     */
    public record JobRun(Long id, String status, String startedAt, String endedAt, String exitCode) {
    }
}
