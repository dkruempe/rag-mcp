package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.web.PageChrome;
import io.github.dkruempe.kb.web.StatusPresentation;

import java.time.Instant;
import java.util.List;

/** Server-rendered pages for the admin area. */
final class AdminPageRenderer {

    private AdminPageRenderer() {
    }

    static String overview(RuntimeStatus status, KbStats stats, List<AdminJob> jobs,
            List<SourceSummary> sources, String user, String csrf) {
        return overview(status, stats, jobs, sources, user, csrf, null, false);
    }

    static String overview(RuntimeStatus status, KbStats stats, List<AdminJob> jobs,
            List<SourceSummary> sources, String user, String csrf,
            java.time.Instant capturedAt, boolean stale) {
        StringBuilder html = new StringBuilder(16384);
        html.append(AdminPageChrome.head("kb admin"));
        html.append(AdminPageChrome.header("overview", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p>\n<h1>Operations</h1>\n")
                .append("<p class=\"lead\">Run ingestion and maintenance jobs, manage sources ")
                .append("and documents, and keep an eye on the last results. Jobs run one at a ")
                .append("time; every action is audited.</p>\n")
                .append("</div>\n<div class=\"page-head-actions\">\n")
                .append("<a class=\"btn btn-primary\" href=\"/admin/sources/new\">Add a source</a>\n")
                .append("<a class=\"btn\" href=\"/admin/evals\">Run an evaluation</a>\n")
                .append("</div>\n</section>\n");
        html.append(StatusPresentation.summary(status, stale,
                capturedAt == null ? null : capturedAt.toString(), false, true));
        if (stats != null) {
            html.append(metricStrip(stats));
        }
        html.append(quickActions(sources, stats, csrf));
        html.append("<section class=\"card\" aria-labelledby=\"recent-jobs-title\">")
                .append("<div class=\"admin-section-head\"><div>")
                .append("<h2 id=\"recent-jobs-title\">Active and recent jobs</h2>")
                .append("<p class=\"card-subtitle\">Newest first. A running job blocks other ")
                .append("mutating jobs; finished jobs keep their result for review.</p></div>")
                .append("<a class=\"btn btn-sm\" href=\"/admin/jobs\">All jobs</a>")
                .append("</div>\n");
        html.append(jobsTable(jobs, csrf));
        html.append("</section>\n");
        html.append("<section class=\"card\" aria-labelledby=\"sources-title\">")
                .append("<div class=\"admin-section-head\"><div>")
                .append("<h2 id=\"sources-title\">Sources</h2>")
                .append("<p class=\"card-subtitle\">Configured ingest sources. Open a source ")
                .append("to test it, change metadata or start a targeted ingest.</p></div>")
                .append("<a class=\"btn btn-sm\" href=\"/admin/sources\">Manage sources</a>")
                .append("</div>\n");
        html.append(sourcesTable(sources, csrf));
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static String metricStrip(KbStats stats) {
        return "<section class=\"card\" aria-label=\"Knowledge base totals\">\n"
                + "<div class=\"metric-grid\">\n"
                + PageChrome.metricCard("Documents", Long.toString(stats.documents()),
                        "Stored in Derby")
                + PageChrome.metricCard("Active chunks", Long.toString(stats.chunks()),
                        "derby_rev=" + stats.derbyRev())
                + PageChrome.metricCard("Indexed chunks",
                        stats.indexedChunks() < 0 ? null : Long.toString(stats.indexedChunks()),
                        "lucene_gen=" + stats.luceneGen())
                + PageChrome.metricCard("Embedding model",
                        stats.embeddingAvailable() ? stats.embeddingModel() : "keyword fallback",
                        stats.embeddingAvailable() ? "Vector search enabled"
                                : "Keyword search only")
                + "</div>\n</section>\n";
    }

    static String jobs(List<AdminJob> jobs, String user, String csrf) {
        StringBuilder html = new StringBuilder(8192);
        html.append(AdminPageChrome.head("kb admin jobs"));
        html.append(AdminPageChrome.header("jobs", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p>\n<h1>Jobs</h1>\n")
                .append("<p class=\"lead\">Start, observe and retry ingestion, index, backup, ")
                .append("evaluation and preflight jobs. Open a job for its progress and detail.</p>\n")
                .append("</div>\n<div class=\"page-head-actions\">\n")
                .append("<a class=\"btn btn-primary\" href=\"/admin#run-a-job\">Start a job</a>\n")
                .append("</div>\n</section>\n");
        html.append("<section class=\"card\"><div class=\"admin-section-head\"><div>")
                .append("<h2>Job history</h2><p class=\"card-subtitle\">Admin actions and their ")
                .append("current state. Progress updates in place while a job is active.</p>")
                .append("</div></div>\n");
        html.append(jobsTable(jobs, csrf));
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String job(AdminJob job, String user, String csrf) {
        StringBuilder html = new StringBuilder(8192);
        html.append(AdminPageChrome.head("kb admin job"));
        html.append(AdminPageChrome.header("jobs", user, csrf));
        html.append(PageChrome.breadcrumbs(List.of(
                new PageChrome.Breadcrumb("Admin", "/admin"),
                new PageChrome.Breadcrumb("Jobs", "/admin/jobs"),
                new PageChrome.Breadcrumb(job.type().name() + " " + job.id()))));
        html.append("<section class=\"card\" data-job-detail data-job-url=\"/api/admin/jobs/")
                .append(PageChrome.escape(job.id())).append("\" data-job-status=\"")
                .append(PageChrome.escape(job.status().name()))
                .append("\"><div class=\"card-header\"><div>")
                .append("<p class=\"eyebrow\">Job ").append(PageChrome.escape(job.id()))
                .append("</p><h2>").append(PageChrome.escape(job.type().name()))
                .append("</h2><p class=\"card-subtitle\">Started by ")
                .append(PageChrome.escape(job.createdBy())).append(" · ")
                .append(job.running() ? "polling every two seconds" : "finished")
                .append("</p></div>")
                .append("<span data-job-status-badge>")
                .append(PageChrome.badge(job.status().name())).append("</span></div>\n");
        html.append(jobHint(job));
        html.append("<div class=\"metric-grid\">\n")
                .append(jobMetricCard("Created", text(job.createdAt()), null, "created"))
                .append(jobMetricCard("Started", text(job.startedAt()), null, "started"))
                .append(jobMetricCard("Finished", text(job.finishedAt()), null, "finished"))
                .append(jobMetricCard("Progress", job.total() > 0
                        ? job.percent() + " %" : "n/a",
                        job.total() > 0
                                ? job.processed() + " / " + job.total() + " " + job.unit()
                                : null, "progress"))
                .append(jobMetricCard("Rate", job.ratePerSecond() > 0
                        ? String.format(java.util.Locale.ROOT, "%.1f / s", job.ratePerSecond())
                        : "-", null, "rate"))
                .append(jobMetricCard("ETA", job.etaSeconds() == null
                        ? "-" : IngestProgressDisplay.duration(job.etaSeconds()), null, "eta"))
                .append("</div>\n");
        int percent = job.percent();
        html.append("<div class=\"lag-bar\" role=\"progressbar\" aria-valuemin=\"0\" ")
                .append("aria-valuemax=\"100\" aria-valuenow=\"").append(percent)
                .append("\" data-job-progress-bar><span class=\"lag-bar-fill\" ")
                .append("data-job-progress-fill data-width=\"").append(percent)
                .append("\"></span></div>\n");
        html.append("<p class=\"metric-hint\" data-job-message>")
                .append(PageChrome.escape(job.message())).append("</p>\n");
        boolean hasDetail = job.detail() != null && !job.detail().isBlank();
        html.append("<pre class=\"admin-detail\" data-job-detail-text");
        if (!hasDetail) {
            html.append(" hidden");
        }
        html.append(">").append(hasDetail ? PageChrome.escape(job.detail()) : "")
                .append("</pre>\n");
        if (job.type() == AdminJobType.EVAL && job.status() == AdminJobStatus.COMPLETED) {
            html.append("<p><a class=\"button-link\" href=\"/admin/evals/admin-")
                    .append(PageChrome.escape(job.id())).append("/report\">Open eval report</a></p>\n");
        }
        html.append("<details class=\"details-panel\"><summary>Stored job parameters</summary>")
                .append("<div class=\"details-body\"><p class=\"metric-hint\">Only parameters ")
                .append("this job type understands are persisted. Raw JSON:</p>")
                .append("<pre class=\"admin-detail\">")
                .append(PageChrome.escape(job.paramsJson())).append("</pre></div></details>\n");
        if (job.running()) {
            if (job.type() == AdminJobType.BACKUP || job.type() == AdminJobType.EVAL) {
                html.append("<p class=\"metric-hint\">Cancel is cooperative: a backup or ")
                        .append("evaluation already in progress may finish before the job ")
                        .append("actually stops.</p>\n");
            }
            html.append(actionForm("/admin/jobs/" + PageChrome.escape(job.id()) + "/cancel",
                    csrf, "Cancel job", "btn-danger"));
        } else {
            html.append(actionForm("/admin/jobs/" + PageChrome.escape(job.id()) + "/retry",
                    csrf, "Run again", "btn"));
        }
        html.append("<div class=\"form-actions\"><a class=\"btn btn-ghost\" href=\"/admin/jobs\">")
                .append("Back to all jobs</a> <a class=\"btn btn-ghost\" href=\"/admin\">")
                .append("Back to admin overview</a></div>\n");
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static String jobHint(AdminJob job) {
        String tone;
        String title;
        String message;
        switch (job.status()) {
            case RUNNING, QUEUED -> {
                tone = "callout-info";
                title = "Job is active";
                message = "You can leave this page; the job continues in this JVM. "
                        + "Polling refreshes the counters while the job runs.";
            }
            case COMPLETED -> {
                tone = "callout-success";
                title = "Job completed";
                message = "Review the detail below. Use Run again to repeat the same "
                        + "parameters, or return to the overview for the next task.";
            }
            case FAILED -> {
                tone = "callout-danger";
                title = "Job failed";
                message = "Open the detail and KB_HOME/logs/kb.log, fix the cause, then use "
                        + "Run again. Do not restart serve while an index or embedding step "
                        + "is still active.";
            }
            case CANCELLED -> {
                tone = "callout-warning";
                title = "Job cancelled";
                message = "A cancelled backup, evaluation or preflight may have finished its "
                        + "current unit of work before stopping. Check the detail before retrying.";
            }
            default -> {
                tone = "callout-info";
                title = "Job state";
                message = "The latest state is shown below.";
            }
        }
        return PageChrome.notice(tone, title, message, job.running());
    }

    static String settings(String dbUrl, String indexPath, String embeddingModel,
            String user, String csrf) {
        StringBuilder html = new StringBuilder(4096);
        html.append(AdminPageChrome.head("kb admin settings"));
        html.append(AdminPageChrome.header("settings", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p>\n<h1>Settings</h1>\n")
                .append("<p class=\"lead\">Read-only runtime configuration. Security-sensitive ")
                .append("changes require environment variables and a restart; this page never ")
                .append("accepts secrets.</p>\n</div>\n</section>\n");
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Active configuration</h2><p class=\"card-subtitle\">Values the ")
                .append("running JVM resolved at startup.</p>")
                .append("</div></div><dl class=\"facts\">\n")
                .append("<dt>Database URL</dt><dd>").append(PageChrome.escape(dbUrl)).append("</dd>\n")
                .append("<dt>Index path</dt><dd>").append(PageChrome.escape(indexPath)).append("</dd>\n")
                .append("<dt>Embedding model</dt><dd>").append(PageChrome.escape(embeddingModel))
                .append("</dd>\n</dl>\n")
                .append("<p class=\"metric-hint\">Change database, index, embedding, admin and ")
                .append("MCP settings through the documented environment variables. See ")
                .append("<code>docs/CONFIGURATION.md</code> in the repository.</p>\n")
                .append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static String quickActions(List<SourceSummary> sources, KbStats stats, String csrf) {
        StringBuilder html = new StringBuilder(8192);
        html.append("<section class=\"card\" id=\"run-a-job\" aria-labelledby=\"run-job-title\">")
                .append("<div class=\"admin-section-head\"><div>")
                .append("<h2 id=\"run-job-title\">Start a job</h2>")
                .append("<p class=\"card-subtitle\">Choose the operation first. Advanced ")
                .append("options such as evaluation sets and preflight limits stay collapsed ")
                .append("until you need them.</p></div></div>\n");
        html.append("<div class=\"admin-quick-actions\">\n");

        html.append("<article class=\"admin-action-card\"><h3>Ingest a source</h3>")
                .append("<p>Fetch, parse, chunk and index one source, or all enabled sources.</p>")
                .append("<form method=\"post\" action=\"/admin/jobs\" class=\"admin-form\">\n");
        hidden(html, csrf);
        html.append("<input type=\"hidden\" name=\"type\" value=\"INGEST\">")
                .append("<label>Source<select name=\"source\"><option value=\"\">All enabled sources</option>");
        for (SourceSummary source : sources) {
            html.append("<option value=\"").append(PageChrome.escape(source.name())).append("\">")
                    .append(PageChrome.escape(source.name())).append("</option>");
        }
        html.append("</select></label>")
                .append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"fullRescan\" ")
                .append("value=\"true\"> Full rescan (re-parse and re-chunk)</label>")
                .append("<button type=\"submit\">Start ingest</button></form></article>\n");

        html.append("<article class=\"admin-action-card\"><h3>Rebuild the search index</h3>")
                .append("<p>Recreate Lucene from stored chunks and the embedding cache. "
                        + "Search keeps serving the previous index until the final commit.</p>")
                .append("<form method=\"post\" action=\"/admin/jobs\" class=\"admin-form\">\n");
        hidden(html, csrf);
        html.append("<input type=\"hidden\" name=\"type\" value=\"REBUILD_INDEX\">")
                .append("<button type=\"submit\">Rebuild index</button></form></article>\n");

        html.append("<article class=\"admin-action-card\"><h3>Retry failed items</h3>")
                .append("<p>Reset failed documents and unresolved skipped items so the next ")
                .append("ingest can try them again.</p>")
                .append("<form method=\"post\" action=\"/admin/jobs\" class=\"admin-form\">\n");
        hidden(html, csrf);
        html.append("<input type=\"hidden\" name=\"type\" value=\"RETRY_FAILED\">")
                .append("<label>Source<select name=\"source\"><option value=\"\">All sources</option>");
        for (SourceSummary source : sources) {
            html.append("<option value=\"").append(PageChrome.escape(source.name())).append("\">")
                    .append(PageChrome.escape(source.name())).append("</option>");
        }
        html.append("</select></label><button type=\"submit\">Retry failed</button>")
                .append("</form></article>\n");

        html.append("<article class=\"admin-action-card\"><h3>Create a backup</h3>")
                .append("<p>Write a consistent online database copy under KB_HOME/backup. ")
                .append("Restore stays a CLI/container action.</p>")
                .append("<form method=\"post\" action=\"/admin/jobs\" class=\"admin-form\">\n");
        hidden(html, csrf);
        html.append("<input type=\"hidden\" name=\"type\" value=\"BACKUP\">")
                .append("<button type=\"submit\">Create backup</button></form>")
                .append("<p class=\"metric-hint\"><a href=\"/admin/backups\">Review backups</a>")
                .append("</p></article>\n");
        html.append("</div>\n");

        html.append("<details class=\"details-panel\">")
                .append("<summary>Advanced job launcher <span class=\"summary-hint\">")
                .append("evaluation, preflight, preview and source test</span></summary>")
                .append("<div class=\"details-body\">\n")
                .append("<p class=\"card-subtitle\">All parameters are validated and audited. ")
                .append("Preflight and preview read and parse without writing to Derby or Lucene.")
                .append("</p>\n")
                .append("<form method=\"post\" action=\"/admin/jobs\" class=\"admin-form\" ")
                .append("data-job-launcher>\n");
        hidden(html, csrf);
        html.append("<label>Type<select name=\"type\" required data-job-type>");
        for (AdminJobType type : AdminJobType.values()) {
            if (type == AdminJobType.DOCUMENT_STATUS || type == AdminJobType.INGEST
                    || type == AdminJobType.REBUILD_INDEX || type == AdminJobType.BACKUP
                    || type == AdminJobType.RETRY_FAILED) {
                continue;
            }
            html.append("<option value=\"").append(type.name()).append("\">")
                    .append(type.name()).append("</option>");
        }
        html.append("</select></label>\n");
        html.append("<label data-job-for=\"PREFLIGHT,PREVIEW,SOURCE_TEST\">Source (blank = all ")
                .append("enabled)<input name=\"source\" ")
                .append("list=\"admin-sources\" autocomplete=\"off\"></label>\n");
        html.append("<datalist id=\"admin-sources\">");
        for (SourceSummary source : sources) {
            html.append("<option value=\"").append(PageChrome.escape(source.name())).append("\">");
        }
        html.append("</datalist>\n");
        html.append("<label data-job-for=\"PREFLIGHT,PREVIEW,SOURCE_TEST\">Preflight limit")
                .append("<input name=\"limit\" type=\"number\" min=\"1\" ")
                .append("max=\"100\" value=\"5\"></label>\n")
                .append("<label data-job-for=\"PREVIEW,SOURCE_TEST\">Preview chunks")
                .append("<input name=\"previewChunks\" type=\"number\" ")
                .append("min=\"0\" max=\"20\" value=\"3\"></label>\n")
                .append("<label data-job-for=\"EVAL\">Eval set")
                .append("<input name=\"file\" placeholder=\"questions.yaml\"></label>\n")
                .append("<label data-job-for=\"EVAL\">Eval mode<select name=\"mode\">")
                .append("<option>hybrid</option><option>keyword</option><option>vector</option>")
                .append("</select></label>\n")
                .append("<label data-job-for=\"EVAL\">Eval Top-K<input name=\"topK\" type=\"number\" ")
                .append("min=\"1\" max=\"20\" value=\"10\"></label>\n")
                .append("<label class=\"checkbox\" data-job-for=\"EVAL\">")
                .append("<input type=\"checkbox\" name=\"diagnostics\" ")
                .append("value=\"true\"> Eval diagnostics</label>\n")
                .append("<button type=\"submit\">Start advanced job</button></form>\n")
                .append("</div></details>\n</section>\n");
        return html.toString();
    }

    private static String jobsTable(List<AdminJob> jobs, String csrf) {
        if (jobs.isEmpty()) {
            return "<p class=\"empty-state\">No admin jobs yet. Start one above or open "
                    + "<a href=\"/admin/evals\">Evaluations</a>.</p>\n";
        }
        StringBuilder html = new StringBuilder(8192);
        html.append("<div class=\"table-wrap\"><table class=\"data-table\" data-jobs-table ")
                .append("data-jobs-url=\"/api/admin/jobs\" data-jobs-active=\"")
                .append(jobs.stream().anyMatch(AdminJob::running))
                .append("\"><caption class=\"visually-hidden\">Admin jobs</caption><thead><tr>")
                .append("<th scope=\"col\">Type</th><th scope=\"col\">Status</th>")
                .append("<th scope=\"col\">Progress</th><th scope=\"col\">Started</th>")
                .append("<th scope=\"col\">Message</th><th scope=\"col\">Action</th>")
                .append("</tr></thead><tbody>\n");
        for (AdminJob job : jobs) {
            html.append("<tr data-job-id=\"").append(PageChrome.escape(job.id()))
                    .append("\"><td><a href=\"/admin/jobs/")
                    .append(PageChrome.escape(job.id())).append("\">")
                    .append(job.type().name()).append("</a>")
                    .append("<span class=\"cell-sub\">").append(PageChrome.escape(job.id()))
                    .append("</span></td><td data-job-status>")
                    .append(PageChrome.badge(job.status().name())).append("</td>")
                    .append("<td data-job-progress>")
                    .append(job.total() > 0 ? job.processed() + "/" + job.total() + " ("
                            + job.percent() + "%)" : "-")
                    .append("</td><td>").append(text(job.startedAt()))
                    .append("</td><td data-job-message>")
                    .append(PageChrome.escape(job.message())).append("</td><td>");
            if (job.running()) {
                html.append("<form method=\"post\" action=\"/admin/jobs/")
                        .append(PageChrome.escape(job.id()))
                        .append("/cancel\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">Cancel</button></form>");
            } else {
                html.append("<a class=\"button-link\" href=\"/admin/jobs/")
                        .append(PageChrome.escape(job.id())).append("\">Details</a>");
            }
            html.append("</td></tr>\n");
        }
        return html.append("</tbody></table></div>\n").toString();
    }

    private static String sourcesTable(List<SourceSummary> sources, String csrf) {
        if (sources.isEmpty()) {
            return "<div class=\"empty-state\"><p>No sources configured.</p>"
                    + "<p class=\"empty-actions\"><a class=\"btn btn-primary\" "
                    + "href=\"/admin/sources/new\">Add the first source</a></p></div>\n";
        }
        StringBuilder html = new StringBuilder(8192);
        html.append("<div class=\"table-wrap\"><table class=\"data-table\">")
                .append("<caption class=\"visually-hidden\">Configured sources</caption><thead><tr>")
                .append("<th scope=\"col\">Name</th><th scope=\"col\">Kind</th>")
                .append("<th scope=\"col\">License</th><th scope=\"col\">Status</th>")
                .append("<th scope=\"col\">Docs</th><th scope=\"col\">Last sync</th>")
                .append("<th scope=\"col\">Actions</th></tr></thead><tbody>\n");
        for (SourceSummary source : sources) {
            html.append("<tr><td><a href=\"/admin/sources/").append(source.id()).append("\">")
                    .append(PageChrome.escape(source.name())).append("</a></td><td>")
                    .append(source.kind() == null ? "-" : source.kind().name()).append("</td><td>")
                    .append(PageChrome.escape(source.licenseTag())).append("</td><td>")
                    .append(PageChrome.badge(source.enabled() ? "ENABLED" : "DISABLED"))
                    .append("</td><td>").append(source.documentCount()).append("</td><td>")
                    .append(text(source.lastSyncAt())).append("</td><td>")
                    .append("<form method=\"post\" action=\"/admin/jobs\" class=\"inline-form\">");
            hidden(html, csrf);
            html.append("<input type=\"hidden\" name=\"type\" value=\"INGEST\">")
                    .append("<input type=\"hidden\" name=\"source\" value=\"")
                    .append(PageChrome.escape(source.name())).append("\">")
                    .append("<button class=\"button-link\" type=\"submit\">Ingest</button>")
                    .append("</form> <a class=\"button-link\" href=\"/admin/sources/")
                    .append(source.id()).append("\">Edit</a>")
                    .append("</td></tr>\n");
        }
        return html.append("</tbody></table></div>\n").toString();
    }

    private static String actionForm(String action, String csrf, String label, String css) {
        StringBuilder html = new StringBuilder(512);
        html.append("<form method=\"post\" action=\"").append(action)
                .append("\" class=\"inline-form\">");
        hidden(html, csrf);
        html.append("<button type=\"submit\" class=\"").append(css).append("\">")
                .append(label).append("</button></form>\n");
        return html.toString();
    }

    /**
     * Metric card with a stable {@code data-job-field} hook so the admin pages
     * can refresh a running job in place without replacing the whole DOM.
     */
    private static String jobMetricCard(String label, String value, String hint, String field) {
        StringBuilder html = new StringBuilder(256);
        html.append("<article class=\"metric-card\" data-job-field=\"")
                .append(field).append("\">\n")
                .append("<p class=\"metric-label\">").append(PageChrome.escape(label))
                .append("</p>\n<p class=\"metric-value\" data-job-value>");
        if (value == null || value.isBlank()) {
            html.append("<span class=\"text-muted\">unknown</span>");
        } else {
            html.append(PageChrome.escape(value));
        }
        html.append("</p>\n<p class=\"metric-hint\" data-job-hint");
        if (hint == null || hint.isBlank()) {
            html.append(" hidden");
        }
        html.append(">").append(hint == null || hint.isBlank()
                ? "" : PageChrome.escape(hint)).append("</p>\n</article>\n");
        return html.toString();
    }

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }

    private static String text(Instant instant) {
        return instant == null ? "-" : PageChrome.escape(instant.toString());
    }

    private static final class IngestProgressDisplay {
        private static String duration(long seconds) {
            long value = Math.max(0, seconds);
            long hours = value / 3600;
            long minutes = (value % 3600) / 60;
            if (hours > 0) {
                return hours + "h " + String.format(java.util.Locale.ROOT, "%02dm", minutes);
            }
            return minutes > 0 ? minutes + " min" : "< 1 min";
        }
    }
}
