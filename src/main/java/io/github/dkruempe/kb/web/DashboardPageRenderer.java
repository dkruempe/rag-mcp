package io.github.dkruempe.kb.web;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.progress.IngestProgressTracker.Snapshot;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.util.UrlRedaction;

/**
 * Read-only HTML for the dashboard. The page uses the shared layout from
 * {@link PageChrome} and static assets from {@code /assets/}; every dynamic value
 * is HTML-escaped and there are no mutating controls. It only reads runtime
 * status, stats and Batch job history.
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
        return render(status, stats, statsError, jobs, jobsError, null);
    }

    /**
     * @param progress nullable; when present, a live or last-run progress card is
     *                 rendered above the health section
     */
    public static String render(RuntimeStatus status, KbStats stats, String statsError,
            List<JobRun> jobs, String jobsError, Snapshot progress) {
        return render(status, stats, statsError, jobs, jobsError, progress, false);
    }

    public static String render(RuntimeStatus status, KbStats stats, String statsError,
            List<JobRun> jobs, String jobsError, Snapshot progress, boolean adminEnabled) {
        return render(status, stats, statsError, jobs, jobsError, progress, adminEnabled,
                null, false);
    }

    /**
     * @param capturedAt when the shown values were measured; may be null
     * @param stale      true when a persisted snapshot is past its stale window
     */
    public static String render(RuntimeStatus status, KbStats stats, String statsError,
            List<JobRun> jobs, String jobsError, Snapshot progress, boolean adminEnabled,
            java.time.Instant capturedAt, boolean stale) {
        List<JobRun> runs = jobs == null ? List.of() : jobs;
        StringBuilder html = new StringBuilder(10240);
        html.append(PageChrome.head("kb dashboard"));
        html.append(PageChrome.header("dashboard"));
        html.append("<main id=\"main\" class=\"site-main\">\n");

        appendHero(html, status, stale, adminEnabled);
        html.append(StatusPresentation.summary(status, stale,
                capturedAt == null ? null : capturedAt.toString(), true));
        appendProgress(html, progress);
        appendMetrics(html, status, stats, statsError);
        appendQuality(html, stats, statsError, adminEnabled);
        appendSources(html, stats, statsError, adminEnabled);
        appendJobs(html, runs, jobsError);
        appendActions(html, adminEnabled);

        html.append("</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static void appendHero(StringBuilder html, RuntimeStatus status, boolean stale,
            boolean adminEnabled) {
        html.append("<section class=\"hero hero-dashboard\">\n")
                .append("<div class=\"hero-copy\">\n")
                .append("<p class=\"eyebrow\">Dashboard</p>\n")
                .append("<h1>Knowledge base overview</h1>\n")
                .append("<p class=\"lead\">Documents, index freshness and recent ingestion ")
                .append("at a glance. Start with a search, or open the diagnostics when the ")
                .append("status is not READY.</p>\n")
                .append("<div class=\"page-head-actions\">\n")
                .append("<a class=\"btn btn-primary\" href=\"/search\">Search the knowledge base</a>\n")
                .append("<a class=\"btn\" href=\"/status\">Open system diagnostics</a>\n");
        if (adminEnabled) {
            html.append("<a class=\"btn btn-ghost\" href=\"/admin\">Admin console</a>\n");
        }
        html.append("</div>\n")
                .append("</div>\n")
                .append("<div class=\"hero-status\" role=\"status\">\n")
                .append("<span class=\"hero-status-label\">Runtime</span>\n")
                .append(PageChrome.badge(status.status().name())).append('\n');
        if (stale) {
            html.append("<span class=\"badge badge-warning\" title=\"Persisted snapshot is "
                    + "older than the stale window\">STALE</span>\n");
        }
        html.append(checkedAt(status))
                .append("<p class=\"meta\">Search and reading stay read-only. Ingestion and ")
                .append("maintenance run in the admin console.</p>\n")
                .append("</div>\n")
                .append("</section>\n");
    }

    private static String checkedAt(RuntimeStatus status) {
        Object checkedAt = status.details().get("checked_at");
        if (checkedAt == null || String.valueOf(checkedAt).isBlank()) {
            return "<p class=\"meta\">Checked just now.</p>\n";
        }
        return "<p class=\"meta\">Checked at <span class=\"checked-at\">"
                + PageChrome.escape(String.valueOf(checkedAt)) + "</span></p>\n";
    }

    private static void appendProgress(StringBuilder html, Snapshot progress) {
        if (progress == null || progress.status() == IngestProgressTracker.Status.IDLE) {
            return;
        }
        boolean running = progress.running();
        String phase = phaseLabel(progress.phase());
        String title = running ? "Ingest in progress" : "Last ingest";
        String status = progress.status().name();
        int percent = progress.percent();
        String barClass = switch (progress.status()) {
            case RUNNING -> "";
            case COMPLETED -> " lag-bar-fill-success";
            case FAILED -> " lag-bar-fill-warning";
            default -> " lag-bar-fill-neutral";
        };
        String counts = number(progress.processed()) + " / " + number(progress.total())
                + " " + PageChrome.escape(progress.unit());
        String eta = running
                ? "ETA " + IngestProgressTracker.formatDuration(progress.etaSeconds())
                : "Finished";
        String note = running && IngestProgressTracker.Phase.INDEX.name().equals(progress.phase())
                ? "Search keeps serving the previous index until the final commit."
                : "";

        html.append("<section id=\"ingest-progress\" class=\"card\" ")
                .append("aria-labelledby=\"ingest-progress-title\" ")
                .append("data-progress-url=\"/api/dashboard/progress\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"ingest-progress-title\">").append(title).append("</h2>\n")
                .append("<p class=\"card-subtitle\">").append(PageChrome.escape(phase))
                .append(" · ").append(running
                        ? "updates every two seconds"
                        : "last recorded run")
                .append("</p>\n</div>\n")
                .append("<span class=\"badge ").append(badgeClass(status))
                .append("\" data-progress-status>").append(PageChrome.escape(status))
                .append("</span>\n</div>\n")
                .append("<article class=\"metric-card metric-card-wide\">\n")
                .append("<p class=\"metric-label\">Progress</p>\n")
                .append("<p class=\"metric-value\"><span data-progress-percent>")
                .append(progress.total() > 0 ? percent + " %" : "Preparing…")
                .append("</span></p>\n")
                .append("<div class=\"lag-bar\" role=\"progressbar\" aria-valuemin=\"0\" ")
                .append("aria-valuemax=\"100\" aria-valuenow=\"").append(percent)
                .append("\" aria-label=\"").append(PageChrome.escape(phase))
                .append(" progress\">\n")
                .append("<span class=\"lag-bar-fill").append(barClass)
                .append("\" data-width=\"").append(percent)
                .append("\" data-progress-fill></span>\n</div>\n")
                .append("<div class=\"lag-bar-label\"><span data-progress-counts>")
                .append(counts).append("</span><span data-progress-eta>")
                .append(PageChrome.escape(eta)).append("</span></div>\n")
                .append("<p class=\"metric-hint\" data-progress-message>")
                .append(PageChrome.escape(progress.message())).append("</p>\n")
                .append("<div class=\"metric-grid\">\n")
                .append(progressMetric("Rate", progress.ratePerSecond() > 0
                        ? rate(progress.ratePerSecond()) : "-", "rate"))
                .append(progressMetric("Elapsed",
                        IngestProgressTracker.formatDuration(progress.elapsedSeconds()), "elapsed"))
                .append(progressMetric("Source",
                        progress.source() == null ? "all sources" : progress.source(), "source"))
                .append(progressMetric("Job",
                        progress.jobId() == null ? "-" : "#" + progress.jobId(), "job"))
                .append(progressMetric("Mode",
                        progress.fullRescan() ? "full rescan" : "incremental", "mode"))
                .append("</div>\n")
                .append("<p class=\"metric-hint\" data-progress-note>")
                .append(PageChrome.escape(note)).append("</p>\n")
                .append("</article>\n</section>\n");
    }

    private static String phaseLabel(String phase) {
        if (phase == null) {
            return "Ingest";
        }
        return switch (phase) {
            case "DISCOVER" -> "Discovering sources";
            case "INGEST" -> "Parsing and chunking";
            case "INDEX" -> "Embedding and indexing";
            case "REBUILD" -> "Rebuilding the index";
            default -> phase;
        };
    }

    private static String rate(double rate) {
        if (rate <= 0) {
            return "calculating…";
        }
        return String.format(java.util.Locale.ROOT, "%.1f / s", rate);
    }

    private static String progressMetric(String label, String value, String key) {
        return "<article class=\"metric-card\">\n"
                + "<p class=\"metric-label\">" + PageChrome.escape(label) + "</p>\n"
                + "<p class=\"metric-value\" data-progress-" + PageChrome.escape(key) + ">"
                + PageChrome.escape(value) + "</p>\n"
                + "</article>\n";
    }

    private static String number(long value) {
        return String.format(java.util.Locale.ROOT, "%,d", value);
    }

    private static String badgeClass(String status) {
        return switch (status) {
            case "RUNNING" -> "badge-warning";
            case "COMPLETED" -> "badge-success";
            case "FAILED" -> "badge-danger";
            default -> "badge-neutral";
        };
    }

    private static void appendQuality(StringBuilder html, KbStats stats, String statsError,
            boolean adminEnabled) {
        html.append("<section class=\"card\" aria-labelledby=\"quality-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"quality-title\">Content and search quality</h2>\n")
                .append("<p class=\"card-subtitle\">Ingestion failures, embedding coverage and ")
                .append("the online query log. No extra database probes are made for this card.")
                .append("</p>\n</div>\n</div>\n");
        if (stats == null) {
            html.append("<p class=\"empty-state empty-state-warning\">Quality metrics unavailable");
            if (statsError != null && !statsError.isBlank()) {
                html.append(": ").append(PageChrome.escape(statsError));
            }
            html.append(".</p>\n</section>\n");
            return;
        }
        long failed = stats.failedDocuments();
        long skipped = stats.unresolvedSkippedItems();
        double coverage = coverageRatio(stats);
        StatsService.OnlineMetrics online = stats.onlineMetrics();
        html.append("<div class=\"quality-grid\">\n")
                .append(qualityItem("Failed documents", Long.toString(failed),
                        failed > 0 ? "Retry them from the admin console" : "None recorded",
                        failed > 0))
                .append(qualityItem("Unresolved skipped items", Long.toString(skipped),
                        skipped > 0 ? "Retry-failed resolves them" : "None recorded",
                        skipped > 0))
                .append(qualityItem("Embedding coverage", percent(coverage, 0),
                        number(stats.coveredChunks()) + " of " + number(stats.chunks())
                                + " active chunks", coverage < 0.95))
                .append(qualityItem("Answerable rate", rate(online.answerableRate()),
                        online.rowsWithVerdict() > 0
                                ? number(online.rowsWithVerdict()) + " logged verdicts"
                                : "No verdicts in the query log yet", false))
                .append(qualityItem("Zero-hit rate", rate(online.zeroHitRate()),
                        number(online.queries()) + " logged queries", false))
                .append(qualityItem("p95 search latency", milliseconds(online.latencyP95Ms()),
                        online.latencyP50Ms() == null ? "No samples yet"
                                : "p50 " + online.latencyP50Ms() + " ms", false))
                .append("</div>\n");
        if (failed > 0 || skipped > 0 || coverage < 0.95) {
            if (adminEnabled) {
                html.append("<p class=\"metric-hint\">Open <a href=\"/admin\">Admin console")
                        .append("</a> for job control, or run <code>--kb.mode=retry-failed</code> ")
                        .append("and <code>--kb.mode=rebuild-index</code> on the host.</p>\n");
            } else {
                html.append("<p class=\"metric-hint\">Run <code>--kb.mode=retry-failed</code> ")
                        .append("and <code>--kb.mode=rebuild-index</code> on the host.</p>\n");
            }
        }
        html.append("</section>\n");
    }

    private static double coverageRatio(KbStats stats) {
        if (stats == null || stats.chunks() <= 0) {
            return 0.0;
        }
        double ratio = stats.embeddingCoverageRatio();
        if (ratio > 0.0) {
            return Math.min(1.0, ratio);
        }
        return Math.min(1.0, (double) stats.coveredChunks() / stats.chunks());
    }

    private static String qualityItem(String label, String value, String hint, boolean alert) {
        return "<article class=\"quality-item\">\n"
                + "<p class=\"quality-label\">" + PageChrome.escape(label) + "</p>\n"
                + "<p class=\"quality-value" + (alert ? " text-warning" : "") + "\">"
                + PageChrome.escape(value == null || value.isBlank() ? "unknown" : value)
                + "</p>\n"
                + (hint == null || hint.isBlank() ? ""
                        : "<p class=\"quality-hint\">" + PageChrome.escape(hint) + "</p>\n")
                + "</article>\n";
    }

    private static String percent(double ratio, int digits) {
        if (ratio <= 0.0) {
            return "0 %";
        }
        return String.format(java.util.Locale.ROOT, "%." + digits + "f %%", ratio * 100.0);
    }

    private static String rate(Double ratio) {
        return ratio == null ? "unknown" : percent(ratio, 0);
    }

    private static String milliseconds(Integer value) {
        return value == null ? "unknown" : value + " ms";
    }

    private static void appendMetrics(StringBuilder html, RuntimeStatus status, KbStats stats,
            String statsError) {
        Map<String, Object> details = status.details();
        Long indexedChunks = stats == null ? null : stats.indexedChunks();
        if (indexedChunks != null && indexedChunks < 0) {
            indexedChunks = null;
        }

        html.append("<section class=\"card\" aria-labelledby=\"metrics-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"metrics-title\">Index and embeddings</h2>\n")
                .append("<p class=\"card-subtitle\">Counts from Derby, the derived Lucene index ")
                .append("and the embedding cache. Revisions explain why a count can differ.")
                .append("</p>\n")
                .append("</div>\n</div>\n")
                .append("<div class=\"metric-grid\">\n")
                .append(PageChrome.metricCard("Documents",
                        text(stats == null ? null : stats.documents(),
                                number(details.get("documents"))),
                        "Stored in Derby"))
                .append(PageChrome.metricCard("Chunks (Derby)",
                        text(stats == null ? null : stats.chunks(), number(details.get("chunks"))),
                        stats == null ? null : "derby_rev=" + stats.derbyRev()))
                .append(PageChrome.metricCard("Indexed chunks (Lucene)",
                        text(indexedChunks, number(details.get("indexed_chunks"))),
                        stats == null ? null : "lucene_gen=" + stats.luceneGen()))
                .append(PageChrome.metricCard("Embedded chunks",
                        text(stats == null ? null : stats.coveredChunks(),
                                number(details.get("covered_chunks"))),
                        "Chunks with a vector"))
                .append(PageChrome.metricCard("Embedding coverage",
                        stats == null ? null : percent(coverageRatio(stats), 1),
                        stats == null ? null : number(stats.coveredChunks()) + " chunks covered"))
                .append(PageChrome.metricCard("Sources",
                        stats == null ? null : activeSources(stats),
                        stats == null ? null : "enabled / registered"))
                .append(PageChrome.metricCard("Embedding model",
                        embeddingValue(stats), embeddingHint(stats)))
                .append(PageChrome.metricCard("Queries logged",
                        text(stats == null ? null : stats.queryCount(), null),
                        "All-time query log"))
                .append("</div>\n");
        appendIndexLag(html, status, stats);
        if (stats == null) {
            html.append("<p class=\"empty-state empty-state-warning\">Stats unavailable");
            if (statsError != null && !statsError.isBlank()) {
                html.append(": ").append(PageChrome.escape(statsError));
            }
            html.append(".</p>\n");
        }
        html.append("</section>\n");
    }

    private static String activeSources(KbStats stats) {
        if (stats.sources() == null) {
            return "0 / 0";
        }
        long enabled = stats.sources().stream().filter(SourceSummary::enabled).count();
        return enabled + " / " + stats.sources().size();
    }

    private static void appendIndexLag(StringBuilder html, RuntimeStatus status, KbStats stats) {
        Lag lag = lag(status, stats);
        int percent = lag.percent() == null ? 0 : lag.percent();
        html.append("<article class=\"metric-card metric-card-wide\">\n")
                .append("<p class=\"metric-label\">Index lag</p>\n")
                .append("<p class=\"metric-value\"><span class=\"badge ")
                .append(lag.badgeClass()).append("\">")
                .append(PageChrome.escape(lag.label())).append("</span></p>\n")
                .append("<div class=\"lag-bar\" role=\"img\" aria-label=\"")
                .append(PageChrome.escape(lag.ariaLabel())).append("\">\n")
                .append("<span class=\"lag-bar-fill ").append(lag.barClass())
                .append("\" data-width=\"").append(percent).append("\"></span>\n")
                .append("</div>\n")
                .append("<div class=\"lag-bar-label\"><span>")
                .append(lag.percent() == null ? "Coverage unknown" : "Coverage")
                .append("</span><span>")
                .append(lag.percent() == null ? "" : lag.percent() + "%")
                .append("</span></div>\n")
                .append("<p class=\"metric-hint\">")
                .append(PageChrome.escape(lag.hint())).append("</p>\n")
                .append("</article>\n");
    }

    private static void appendSources(StringBuilder html, KbStats stats, String statsError,
            boolean adminEnabled) {
        List<SourceSummary> sources = stats == null || stats.sources() == null
                ? List.of() : stats.sources();
        html.append("<section class=\"card\" aria-labelledby=\"sources-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"sources-title\">Sources</h2>\n")
                .append("<p class=\"card-subtitle\">Registered ingest sources, whether they are ")
                .append("enabled and when they last synced.</p>\n")
                .append("</div>\n");
        if (adminEnabled) {
            html.append("<a class=\"btn btn-sm\" href=\"/admin/sources\">Manage sources</a>\n");
        } else if (!sources.isEmpty()) {
            html.append("<span class=\"badge badge-neutral\">")
                    .append(sources.size()).append("</span>\n");
        }
        html.append("</div>\n");

        if (sources.isEmpty()) {
            if (stats == null) {
                html.append("<p class=\"empty-state empty-state-warning\">Source list unavailable");
                if (statsError != null && !statsError.isBlank()) {
                    html.append(": ").append(PageChrome.escape(statsError));
                }
                html.append(".</p>\n");
            } else {
                html.append("<div class=\"empty-state\">")
                        .append("<p>No sources registered.</p>\n");
                if (adminEnabled) {
                    html.append("<p class=\"empty-actions\">")
                            .append("<a class=\"btn btn-primary\" href=\"/admin/sources/new\">")
                            .append("Add the first source</a></p>\n");
                }
                html.append("</div>\n");
            }
        } else {
            html.append("<div class=\"table-wrap\">\n")
                    .append("<table class=\"data-table\">\n")
                    .append("<caption class=\"visually-hidden\">Registered ingest sources</caption>\n")
                    .append("<thead><tr><th scope=\"col\">Name</th><th scope=\"col\">Kind</th>")
                    .append("<th scope=\"col\">License</th><th scope=\"col\">Status</th>")
                    .append("<th scope=\"col\">Last sync</th>")
                    .append("<th scope=\"col\" class=\"numeric\">Docs</th></tr></thead>\n")
                    .append("<tbody>\n");
            for (SourceSummary source : sources) {
                html.append("<tr><td><span class=\"cell-title\">")
                        .append(PageChrome.escape(source.name())).append("</span>");
                if (source.baseUri() != null && !source.baseUri().isBlank()) {
                    html.append("<span class=\"cell-sub\">")
                            .append(PageChrome.escape(UrlRedaction.safe(source.baseUri())))
                            .append("</span>");
                }
                html.append("</td><td>");
                if (source.kind() == null) {
                    html.append("-");
                } else {
                    html.append("<span class=\"badge badge-neutral\">")
                            .append(PageChrome.escape(source.kind().name())).append("</span>");
                }
                html.append("</td><td>");
                if (source.licenseTag() == null || source.licenseTag().isBlank()) {
                    html.append("-");
                } else {
                    html.append("<code>").append(PageChrome.escape(source.licenseTag()))
                            .append("</code>");
                }
                html.append("</td><td>")
                        .append(PageChrome.badge(source.enabled() ? "Enabled" : "Disabled"))
                        .append("</td><td>");
                if (source.lastSyncAt() == null) {
                    html.append("<span class=\"text-muted\">&mdash;</span>");
                } else {
                    html.append("<span class=\"nowrap\">")
                            .append(PageChrome.escape(source.lastSyncAt().toString()))
                            .append("</span>");
                }
                html.append("</td><td class=\"numeric\">")
                        .append(source.documentCount())
                        .append("</td></tr>\n");
            }
            html.append("</tbody>\n</table>\n</div>\n");
        }
        html.append("</section>\n");
    }

    private static void appendJobs(StringBuilder html, List<JobRun> jobs, String jobsError) {
        boolean hasError = jobsError != null && !jobsError.isBlank();
        html.append("<section class=\"card\" aria-labelledby=\"jobs-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"jobs-title\">Recent ingest jobs</h2>\n")
                .append("<p class=\"card-subtitle\">Newest Spring Batch executions of ")
                .append("<code>ingestJob</code>.</p>\n")
                .append("</div>\n");
        if (!hasError && !jobs.isEmpty()) {
            html.append("<span class=\"badge badge-neutral\">")
                    .append(jobs.size()).append("</span>\n");
        }
        html.append("</div>\n");

        if (hasError) {
            html.append("<p class=\"empty-state empty-state-warning\">Job history unavailable: ")
                    .append(PageChrome.escape(jobsError)).append(".</p>\n");
        } else if (jobs.isEmpty()) {
            html.append("<p class=\"empty-state\">No <code>ingestJob</code> executions ")
                    .append("recorded yet.</p>\n");
        } else {
            html.append("<div class=\"table-wrap\">\n")
                    .append("<table class=\"data-table\">\n")
                    .append("<thead><tr><th scope=\"col\">Execution</th><th scope=\"col\">Status</th>")
                    .append("<th scope=\"col\">Started</th><th scope=\"col\">Ended</th>")
                    .append("<th scope=\"col\">Duration</th><th scope=\"col\">Exit code</th>")
                    .append("</tr></thead>\n")
                    .append("<tbody>\n");
            for (JobRun job : jobs) {
                html.append("<tr><td class=\"nowrap\">")
                        .append(job.id() == null ? "&mdash;" : job.id())
                        .append("</td><td>").append(PageChrome.badge(job.status()))
                        .append("</td><td>").append(blankAsDash(job.startedAt()))
                        .append("</td><td>").append(blankAsDash(job.endedAt()))
                        .append("</td><td>").append(blankAsDash(job.duration()))
                        .append("</td><td>").append(blankAsDash(job.exitCode()))
                        .append("</td></tr>\n");
            }
            html.append("</tbody>\n</table>\n</div>\n");
        }
        html.append("</section>\n");
    }

    private static void appendActions(StringBuilder html, boolean adminEnabled) {
        html.append("<section class=\"card\" aria-labelledby=\"actions-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"actions-title\">Where to go next</h2>\n")
                .append("<p class=\"card-subtitle\">The three everyday tasks and the matching ")
                .append("destination.</p>\n")
                .append("</div>\n</div>\n")
                .append("<div class=\"action-grid\">\n")
                .append("<a class=\"action-card\" href=\"/search\">")
                .append("<span class=\"action-card-title\">Find an answer</span>")
                .append("<span class=\"action-card-desc\">Search every indexed document with ")
                .append("citations, filters and the same ranking as the MCP tool.</span></a>\n")
                .append("<a class=\"action-card\" href=\"/status\">")
                .append("<span class=\"action-card-title\">Understand the system state</span>")
                .append("<span class=\"action-card-desc\">See the affected components, raw ")
                .append("checks and the recommended next step.</span></a>\n")
                .append("<a class=\"action-card\" href=\"/documents\">")
                .append("<span class=\"action-card-title\">Browse all documents</span>")
                .append("<span class=\"action-card-desc\">Filter the corpus by source, ")
                .append("product and language. Every row opens ")
                .append("<code>/document/{id}</code> with an outline and citations.</span></a>\n");
        if (adminEnabled) {
            html.append("<a class=\"action-card\" href=\"/admin\">")
                    .append("<span class=\"action-card-title\">Operate the knowledge base</span>")
                    .append("<span class=\"action-card-desc\">Add sources, start ingestion, ")
                    .append("rebuild the index, run evaluations and create backups.</span></a>\n");
        }
        html.append("</div>\n</section>\n");
    }

    private static Lag lag(RuntimeStatus status, KbStats stats) {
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
        Integer coverage = coverage(derbyRev, maxRev, stats);
        String revs = "derby_rev=" + (derbyRev == null ? "?" : derbyRev)
                + ", max_document_rev=" + (maxRev == null ? "?" : maxRev);
        String ariaLabel = coverage == null
                ? "Index coverage unknown"
                : "Index coverage " + coverage + " percent";
        if (lag == null) {
            return new Lag("Unknown", "badge-neutral", "lag-bar-fill-neutral",
                    "Index state unknown; " + revs, coverage, ariaLabel);
        }
        if (lag) {
            return new Lag("Behind", "badge-warning", "lag-bar-fill-warning",
                    "Lucene is behind Derby. " + revs, coverage, ariaLabel);
        }
        return new Lag("Up to date", "badge-success", "lag-bar-fill-success",
                "Lucene is caught up. " + revs, coverage, ariaLabel);
    }

    private static Integer coverage(Long derbyRev, Long maxRev, KbStats stats) {
        if (derbyRev != null && maxRev != null && maxRev > 0) {
            long bounded = Math.min(Math.max(derbyRev, 0L), maxRev);
            return clamp(Math.round(bounded * 100.0 / maxRev));
        }
        if (stats != null && stats.chunks() > 0 && stats.indexedChunks() >= 0) {
            long bounded = Math.min(stats.indexedChunks(), stats.chunks());
            return clamp(Math.round(bounded * 100.0 / stats.chunks()));
        }
        return null;
    }

    private static int clamp(long value) {
        return (int) Math.max(0L, Math.min(100L, value));
    }

    private static String embeddingValue(KbStats stats) {
        if (stats == null) {
            return null;
        }
        if (!stats.embeddingAvailable()) {
            return "Unavailable";
        }
        return stats.embeddingModel() == null || stats.embeddingModel().isBlank()
                ? "Available" : stats.embeddingModel();
    }

    private static String embeddingHint(KbStats stats) {
        if (stats == null) {
            return null;
        }
        return stats.embeddingAvailable() ? "Vector search enabled" : "Keyword search only";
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
        return value == null || value.isBlank() ? "&mdash;" : PageChrome.escape(value);
    }

    private record Lag(String label, String badgeClass, String barClass, String hint,
            Integer percent, String ariaLabel) {
    }

    /**
     * One Spring Batch execution shown in the recent-jobs table.
     */
    public record JobRun(Long id, String status, String startedAt, String endedAt,
            String duration, String exitCode) {
    }
}
