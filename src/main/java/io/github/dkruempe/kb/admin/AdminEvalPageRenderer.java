package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.web.PageChrome;

import java.util.List;

final class AdminEvalPageRenderer {

    private AdminEvalPageRenderer() {
    }

    static String render(List<AdminEvalService.EvalFile> files,
            List<AdminEvalService.EvalRun> runs, String user, String csrf) {
        StringBuilder html = new StringBuilder(12288);
        html.append(AdminPageChrome.head("kb admin evals"));
        html.append(AdminPageChrome.header("evals", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Quality</p><h1>Evaluations</h1>\n")
                .append("<p class=\"lead\">Run an allowlisted question set against the live ")
                .append("index with the same evaluation engine and quality gates as the CLI. ")
                .append("A run is a background job, so progress and failures follow the normal ")
                .append("Jobs page.</p>\n")
                .append("</div>\n</section>\n");

        html.append("<section class=\"card\" aria-labelledby=\"run-eval-title\">")
                .append("<div class=\"admin-section-head\"><div>")
                .append("<h2 id=\"run-eval-title\">Run an evaluation</h2>")
                .append("<p class=\"card-subtitle\">")
                .append(files.size() == 1 ? "1 set available." : files.size() + " sets available.")
                .append(" Sets come from KB_HOME/eval, the development tree and the bundled ")
                .append("resources; nothing outside that allowlist can be selected.</p></div></div>\n");
        if (files.isEmpty()) {
            html.append("<div class=\"empty-state\"><p>No evaluation sets are available.</p>")
                    .append("<p>Place a YAML question set in <code>KB_HOME/eval</code>, then ")
                    .append("reload this page.</p></div>\n</section>\n");
        } else {
            html.append("<form method=\"post\" action=\"/admin/evals\" class=\"admin-form\">\n");
            hidden(html, csrf);
            html.append("<label>Evaluation set<span class=\"field-hint\">Tuning and holdout ")
                    .append("sets are files, not GUI entities. Choose the exact file to run.")
                    .append("</span><select name=\"file\" required>");
            for (AdminEvalService.EvalFile file : files) {
                html.append("<option value=\"").append(PageChrome.escape(file.name())).append("\">")
                        .append(PageChrome.escape(file.name())).append("</option>");
            }
            html.append("</select></label>\n")
                    .append("<label>Mode<span class=\"field-hint\">Use hybrid for the ")
                    .append("documented metrics; keyword is the cheapest regression check.")
                    .append("</span><select name=\"mode\">")
                    .append("<option value=\"hybrid\">Hybrid</option>")
                    .append("<option value=\"keyword\">Keyword</option>")
                    .append("<option value=\"vector\">Vector</option>")
                    .append("</select></label>\n")
                    .append("<label>Top-K<span class=\"field-hint\">Cut-off for Recall@K. ")
                    .append("Keep it equal across compared runs.</span>")
                    .append("<input type=\"number\" name=\"topK\" min=\"1\" max=\"20\" ")
                    .append("value=\"10\"></label>\n")
                    .append("<label class=\"checkbox\"><input type=\"checkbox\" ")
                    .append("name=\"diagnostics\" value=\"true\"> Include diagnostics")
                    .append("<span class=\"field-hint\">Adds per-question detail to the ")
                    .append("report; useful for investigating misses.</span></label>\n")
                    .append("<button class=\"btn btn-primary\" type=\"submit\">Run evaluation")
                    .append("</button></form>\n")
                    .append("<p class=\"metric-hint\">A run writes ")
                    .append("<code>eval/admin-&lt;job&gt;/eval-report.json</code> and ")
                    .append("<code>.md</code>. The report stays available after the job ends.")
                    .append("</p>\n</section>\n");
        }

        html.append("<section class=\"card\" aria-labelledby=\"metric-help-title\">")
                .append("<div class=\"card-header\"><div><h2 id=\"metric-help-title\">")
                .append("How to read the metrics</h2><p class=\"card-subtitle\">The same ")
                .append("figures the CLI and eval gate use.</p></div></div>\n")
                .append("<dl class=\"facts\">\n")
                .append("<dt>Recall@K</dt><dd>Share of questions whose expected document or ")
                .append("section appears in the first K results. Higher is better.</dd>\n")
                .append("<dt>MRR</dt><dd>Mean reciprocal rank of the first relevant hit. ")
                .append("Rewards putting the right answer near the top.</dd>\n")
                .append("<dt>p95</dt><dd>95th percentile retrieval latency. Compare only on ")
                .append("the same machine and corpus.</dd>\n")
                .append("<dt>Comparability</dt><dd>Never compare runs from different corpora, ")
                .append("modes or Top-K values. The eval script refuses corpus drift unless ")
                .append("explicitly allowed.</dd>\n")
                .append("</dl>\n</section>\n");

        html.append("<section class=\"card\"><div class=\"admin-section-head\"><div>")
                .append("<h2>Recent runs</h2><p class=\"card-subtitle\">Newest first. ")
                .append("Open the report for per-question evidence and failures.</p></div></div>\n");
        if (runs.isEmpty()) {
            html.append("<div class=\"empty-state\"><p>No admin eval runs yet.</p>")
                    .append("<p>Start a run above; it appears here when the job finishes.</p>")
                    .append("</div>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\">")
                    .append("<caption class=\"visually-hidden\">Recent evaluation runs</caption>")
                    .append("<thead><tr><th scope=\"col\">Run</th><th scope=\"col\">Generated</th>")
                    .append("<th scope=\"col\">Recall@K</th><th scope=\"col\">MRR</th>")
                    .append("<th scope=\"col\">p95</th><th scope=\"col\">Report</th>")
                    .append("</tr></thead><tbody>\n");
            for (AdminEvalService.EvalRun run : runs) {
                html.append("<tr><td><span class=\"cell-title\">")
                        .append(PageChrome.escape(run.name())).append("</span></td><td>")
                        .append(PageChrome.escape(run.generatedAt())).append("</td><td>")
                        .append(String.format(java.util.Locale.ROOT, "%.3f", run.recall()))
                        .append("</td><td>")
                        .append(String.format(java.util.Locale.ROOT, "%.3f", run.mrr()))
                        .append("</td><td>").append(run.p95Ms()).append(" ms</td><td>")
                        .append("<a class=\"button-link\" href=\"/admin/evals/")
                        .append(PageChrome.escape(run.name())).append("/report\">Open report</a>")
                        .append("</td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");

        html.append("<section class=\"card\" aria-labelledby=\"eval-next-title\">")
                .append("<div class=\"card-header\"><div><h2 id=\"eval-next-title\">")
                .append("Evaluation lab roadmap</h2><p class=\"card-subtitle\">What this build ")
                .append("supports, and what still needs a backend contract.</p></div></div>\n")
                .append("<div class=\"quality-grid\">\n")
                .append(roadmapItem("Available now", "Select an existing set, choose mode and "
                        + "Top-K, run it as a job and open the Markdown report."))
                .append(roadmapItem("Available now", "Inspect per-question failures with "
                        + "diagnostics enabled; regression runs reuse the same engine."))
                .append(roadmapItem("Next step", "GUI question editing, gold-hit marking and "
                        + "set management need a persistence contract; they are not part of "
                        + "this build."))
                .append(roadmapItem("Next step", "Side-by-side run comparison needs corpus and "
                        + "set fingerprints in the admin view; today the eval script owns "
                        + "that gate."))
                .append("</div></section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static String roadmapItem(String label, String text) {
        return "<article class=\"quality-item\"><p class=\"quality-label\">"
                + PageChrome.escape(label) + "</p><p class=\"quality-hint\">"
                + PageChrome.escape(text) + "</p></article>\n";
    }

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }
}
