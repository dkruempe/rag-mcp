package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.web.PageChrome;

import java.util.List;

final class AdminEvalPageRenderer {

    private AdminEvalPageRenderer() {
    }

    static String render(List<AdminEvalService.EvalFile> files,
            List<AdminEvalService.EvalRun> runs, String user, String csrf) {
        StringBuilder html = new StringBuilder(10240);
        html.append(AdminPageChrome.head("kb admin evals"));
        html.append(AdminPageChrome.header("evals", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div><h2>Evaluations</h2>")
                .append("<p class=\"card-subtitle\">Allowlisted YAML sets from KB_HOME/eval ")
                .append("or the development tree.</p></div></div>\n");
        html.append("<form method=\"post\" action=\"/admin/evals\" class=\"admin-form\">\n");
        hidden(html, csrf);
        html.append("<label>Set<select name=\"file\" required>");
        for (AdminEvalService.EvalFile file : files) {
            html.append("<option value=\"").append(PageChrome.escape(file.name())).append("\">")
                    .append(PageChrome.escape(file.name())).append("</option>");
        }
        html.append("</select></label>\n");
        html.append("<label>Mode<select name=\"mode\">")
                .append("<option>hybrid</option><option>keyword</option><option>vector</option>")
                .append("</select></label>\n");
        html.append("<label>Top-K<input type=\"number\" name=\"topK\" min=\"1\" max=\"20\" ")
                .append("value=\"10\"></label>\n");
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"diagnostics\" ")
                .append("value=\"true\"> Diagnostics</label>\n");
        html.append("<button type=\"submit\">Run evaluation</button></form>\n</section>\n");
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Recent runs</h2></div></div>\n");
        if (runs.isEmpty()) {
            html.append("<p class=\"empty-state\">No admin eval runs yet.</p>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
                    .append("<th>Run</th><th>Recall</th><th>MRR</th><th>p95</th><th></th>")
                    .append("</tr></thead><tbody>\n");
            for (AdminEvalService.EvalRun run : runs) {
                html.append("<tr><td>").append(PageChrome.escape(run.name())).append("</td><td>")
                        .append(String.format(java.util.Locale.ROOT, "%.3f", run.recall()))
                        .append("</td><td>")
                        .append(String.format(java.util.Locale.ROOT, "%.3f", run.mrr()))
                        .append("</td><td>").append(run.p95Ms()).append(" ms</td><td>")
                        .append("<a class=\"button-link\" href=\"/admin/evals/")
                        .append(PageChrome.escape(run.name())).append("/report\">Report</a>")
                        .append("</td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }
}
