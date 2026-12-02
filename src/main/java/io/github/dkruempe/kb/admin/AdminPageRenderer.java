package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.web.PageChrome;

import java.time.Instant;
import java.util.List;

/** Server-rendered pages for the admin area. */
final class AdminPageRenderer {

    private AdminPageRenderer() {
    }

    static String overview(RuntimeStatus status, KbStats stats, List<AdminJob> jobs,
            List<SourceSummary> sources, String user, String csrf) {
        StringBuilder html = new StringBuilder(16384);
        html.append(AdminPageChrome.head("kb admin"));
        html.append(AdminPageChrome.header("overview", user, csrf));
        html.append("<section class=\"hero hero-dashboard\">\n<div class=\"hero-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p><h1>Operations</h1>")
                .append("<p class=\"lead\">Start and observe ingest, index, backup, eval and ")
                .append("preflight jobs in this JVM. Admin jobs run one at a time. ")
                .append("Starting or stopping the container stays a Docker/Compose ")
                .append("action.</p>")
                .append("</div><div class=\"hero-status\">")
                .append(PageChrome.badge(status.status().name())).append("</div></section>\n");
        html.append(quickActions(sources, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Active and recent jobs</h2>")
                .append("<p class=\"card-subtitle\">Newest first; the active job blocks ")
                .append("other mutating jobs.</p></div></div>\n");
        html.append(jobsTable(jobs, csrf));
        html.append("</section>\n");
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Sources</h2><p class=\"card-subtitle\">Configured ingest sources.")
                .append("</p></div></div>\n");
        html.append(sourcesTable(sources, csrf));
        html.append("</section>\n");
        if (stats != null) {
            html.append("<section class=\"card\"><div class=\"metric-grid\">\n")
                    .append(PageChrome.metricCard("Documents", Long.toString(stats.documents())))
                    .append(PageChrome.metricCard("Chunks", Long.toString(stats.chunks())))
                    .append(PageChrome.metricCard("Indexed chunks",
                            stats.indexedChunks() < 0 ? null : Long.toString(stats.indexedChunks())))
                    .append(PageChrome.metricCard("Embedding model",
                            stats.embeddingAvailable() ? stats.embeddingModel() : "keyword"))
                    .append("</div></section>\n");
        }
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String jobs(List<AdminJob> jobs, String user, String csrf) {
        StringBuilder html = new StringBuilder(8192);
        html.append(AdminPageChrome.head("kb admin jobs"));
        html.append(AdminPageChrome.header("jobs", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Jobs</h2><p class=\"card-subtitle\">Admin actions and their ")
                .append("state.</p></div></div>\n");
        html.append(jobsTable(jobs, csrf));
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String job(AdminJob job, String user, String csrf) {
        StringBuilder html = new StringBuilder(8192);
        html.append(AdminPageChrome.head("kb admin job"));
        html.append(AdminPageChrome.header("jobs", user, csrf));
        html.append("<section class=\"card\" data-job-detail data-job-url=\"/api/admin/jobs/")
                .append(PageChrome.escape(job.id())).append("\" data-job-status=\"")
                .append(PageChrome.escape(job.status().name()))
                .append("\"><div class=\"card-header\"><div>")
                .append("<h2>").append(PageChrome.escape(job.type().name()))
                .append("</h2><p class=\"card-subtitle\">Job ")
                .append(PageChrome.escape(job.id())).append("</p></div>")
                .append("<span data-job-status-badge>")
                .append(PageChrome.badge(job.status().name())).append("</span></div>\n");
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
        html.append("<p class=\"metric-hint\">Parameters: <code>")
                .append(PageChrome.escape(job.paramsJson())).append("</code></p>\n");
        if (job.running()) {
            if (job.type() == AdminJobType.BACKUP || job.type() == AdminJobType.EVAL) {
                html.append("<p class=\"metric-hint\">Cancel is cooperative: a backup or ")
                        .append("evaluation already in progress may finish before the job ")
                        .append("actually stops.</p>\n");
            }
            html.append(actionForm("/admin/jobs/" + PageChrome.escape(job.id()) + "/cancel",
                    csrf, "Cancel job"));
        } else {
            html.append(actionForm("/admin/jobs/" + PageChrome.escape(job.id()) + "/retry",
                    csrf, "Run again"));
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String settings(String dbUrl, String indexPath, String embeddingModel,
            String user, String csrf) {
        StringBuilder html = new StringBuilder(4096);
        html.append(AdminPageChrome.head("kb admin settings"));
        html.append(AdminPageChrome.header("settings", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Settings</h2><p class=\"card-subtitle\">Read-only runtime ")
                .append("configuration. Security-sensitive changes require env/restart.</p>")
                .append("</div></div><dl class=\"facts\">\n")
                .append("<dt>Database URL</dt><dd>").append(PageChrome.escape(dbUrl)).append("</dd>\n")
                .append("<dt>Index path</dt><dd>").append(PageChrome.escape(indexPath)).append("</dd>\n")
                .append("<dt>Embedding model</dt><dd>").append(PageChrome.escape(embeddingModel))
                .append("</dd>\n</dl></section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static String quickActions(List<SourceSummary> sources, String csrf) {
        StringBuilder html = new StringBuilder(8192);
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Start a job</h2><p class=\"card-subtitle\">All actions are ")
                .append("audited. Full rescan and restore-like actions can take a long time.")
                .append("</p></div></div>\n");
        html.append("<form method=\"post\" action=\"/admin/jobs\" class=\"admin-form\">\n");
        hidden(html, csrf);
        html.append("<label>Type<select name=\"type\" required>");
        for (AdminJobType type : AdminJobType.values()) {
            if (type == AdminJobType.DOCUMENT_STATUS) {
                // Parameterised from the Documents page; not usable as a free-form job.
                continue;
            }
            html.append("<option value=\"").append(type.name()).append("\">")
                    .append(type.name()).append("</option>");
        }
        html.append("</select></label>\n");
        html.append("<label>Source (blank = all enabled)<input name=\"source\" ")
                .append("list=\"admin-sources\" autocomplete=\"off\"></label>\n");
        html.append("<datalist id=\"admin-sources\">");
        for (SourceSummary source : sources) {
            html.append("<option value=\"").append(PageChrome.escape(source.name())).append("\">");
        }
        html.append("</datalist>\n");
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"fullRescan\" ")
                .append("value=\"true\"> Full rescan</label>\n");
        html.append("<label>Preflight limit<input name=\"limit\" type=\"number\" min=\"1\" ")
                .append("max=\"100\" value=\"5\"></label>\n");
        html.append("<label>Preview chunks<input name=\"previewChunks\" type=\"number\" ")
                .append("min=\"0\" max=\"20\" value=\"3\"></label>\n");
        html.append("<label>Eval set<input name=\"file\" placeholder=\"questions.yaml\"></label>\n");
        html.append("<label>Eval mode<select name=\"mode\">")
                .append("<option>hybrid</option><option>keyword</option><option>vector</option>")
                .append("</select></label>\n");
        html.append("<label>Eval Top-K<input name=\"topK\" type=\"number\" min=\"1\" ")
                .append("max=\"20\" value=\"10\"></label>\n");
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"diagnostics\" ")
                .append("value=\"true\"> Eval diagnostics</label>\n");
        html.append("<button type=\"submit\">Start</button></form>\n</section>\n");
        return html.toString();
    }

    private static String jobsTable(List<AdminJob> jobs, String csrf) {
        if (jobs.isEmpty()) {
            return "<p class=\"empty-state\">No admin jobs yet.</p>\n";
        }
        StringBuilder html = new StringBuilder(8192);
        html.append("<div class=\"table-wrap\"><table class=\"data-table\" data-jobs-table ")
                .append("data-jobs-url=\"/api/admin/jobs\" data-jobs-active=\"")
                .append(jobs.stream().anyMatch(AdminJob::running))
                .append("\"><thead><tr>")
                .append("<th>Type</th><th>Status</th><th>Progress</th><th>Started</th>")
                .append("<th>Message</th><th></th></tr></thead><tbody>\n");
        for (AdminJob job : jobs) {
            html.append("<tr data-job-id=\"").append(PageChrome.escape(job.id()))
                    .append("\"><td><a href=\"/admin/jobs/")
                    .append(PageChrome.escape(job.id())).append("\">")
                    .append(job.type().name()).append("</a></td><td data-job-status>")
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
            }
            html.append("</td></tr>\n");
        }
        return html.append("</tbody></table></div>\n").toString();
    }

    private static String sourcesTable(List<SourceSummary> sources, String csrf) {
        if (sources.isEmpty()) {
            return "<p class=\"empty-state\">No sources configured.</p>\n";
        }
        StringBuilder html = new StringBuilder(8192);
        html.append("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
                .append("<th>Name</th><th>Kind</th><th>License</th><th>Enabled</th>")
                .append("<th>Docs</th><th>Last sync</th><th></th></tr></thead><tbody>\n");
        for (SourceSummary source : sources) {
            html.append("<tr><td>").append(PageChrome.escape(source.name())).append("</td><td>")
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
                    .append("</form></td></tr>\n");
        }
        return html.append("</tbody></table></div>\n").toString();
    }

    private static String actionForm(String action, String csrf, String label) {
        StringBuilder html = new StringBuilder(512);
        html.append("<form method=\"post\" action=\"").append(action)
                .append("\" class=\"inline-form\">");
        hidden(html, csrf);
        html.append("<button type=\"submit\">").append(label).append("</button></form>\n");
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
