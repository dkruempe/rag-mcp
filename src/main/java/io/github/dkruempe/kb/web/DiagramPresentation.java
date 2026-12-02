package io.github.dkruempe.kb.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.DocumentAsset;

/** Shared diagram matching and HTML for the reader and search results. */
final class DiagramPresentation {

    static final double MIN_TEXT_SCORE = 0.5;

    private static final Pattern PATH =
            Pattern.compile("^pdf/diagram/page-(\\d+)/\\d+\\.png$");

    private DiagramPresentation() {
    }

    static boolean isDiagram(String logicalPath) {
        return logicalPath != null && PATH.matcher(logicalPath).matches();
    }

    static int page(String logicalPath) {
        if (logicalPath == null) {
            return -1;
        }
        Matcher matcher = PATH.matcher(logicalPath);
        if (!matcher.matches()) {
            return -1;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static boolean covers(Integer pageFrom, Integer pageTo, int page) {
        if (page < 1 || pageFrom == null) {
            return false;
        }
        int from = Math.max(1, pageFrom);
        int to = pageTo == null ? from : Math.max(from, pageTo);
        return page >= from && page <= to;
    }

    /** Share of significant diagram lines found in the chunk text. */
    static double score(String description, String chunkText) {
        if (description == null || description.isBlank()
                || chunkText == null || chunkText.isBlank()) {
            return 0;
        }
        String text = normalize(chunkText);
        int significant = 0;
        int matched = 0;
        for (String line : description.split("\n")) {
            String normalized = normalize(line);
            if (normalized.length() < 3 || "format".equals(normalized)) {
                continue;
            }
            significant++;
            if (text.contains(normalized)) {
                matched++;
            }
        }
        return significant == 0 ? 0 : (double) matched / significant;
    }

    static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .strip()
                .replaceAll("\\s+", " ");
    }

    static String blockHtml(long docId, List<DocumentAsset> diagrams) {
        if (diagrams == null || diagrams.isEmpty()) {
            return "";
        }
        StringBuilder html = new StringBuilder("<div class=\"chunk-diagrams\">\n");
        for (DocumentAsset diagram : diagrams) {
            html.append(figureHtml(docId, diagram));
        }
        return html.append("</div>\n").toString();
    }

    static String figureHtml(long docId, DocumentAsset diagram) {
        int page = page(diagram.logicalPath());
        String src = "/document/" + docId + "/asset?path="
                + URLEncoder.encode(diagram.logicalPath(), StandardCharsets.UTF_8);
        return "<figure class=\"diagram-figure\"><img src=\""
                + PageChrome.escape(src)
                + "\" alt=\"" + PageChrome.escape(alt(diagram))
                + "\" loading=\"lazy\" decoding=\"async\">"
                + "<figcaption>p. " + page + "</figcaption></figure>\n";
    }

    static String alt(DocumentAsset diagram) {
        String description = diagram.description();
        if (description != null) {
            for (String line : description.split("\n")) {
                String value = line.strip();
                if (!value.isEmpty() && !"format".equalsIgnoreCase(value)) {
                    return value;
                }
            }
        }
        return "Diagram from page " + page(diagram.logicalPath());
    }

    /**
     * Places the diagram after the syntax block and hides the flattened token
     * text visually while keeping it available to screen readers.
     */
    static void insertAfterSyntaxBlock(StringBuilder body, String diagrams) {
        String marker = "<pre class=\"code-block syntax-block\">";
        int start = body.indexOf(marker);
        if (start < 0) {
            body.append(diagrams);
            return;
        }
        body.replace(start, start + marker.length(),
                "<pre class=\"code-block syntax-block visually-hidden\">");
        int end = body.indexOf("</pre>", start);
        if (end < 0) {
            body.append(diagrams);
            return;
        }
        body.insert(end + "</pre>".length(), "\n" + diagrams);
    }
}
