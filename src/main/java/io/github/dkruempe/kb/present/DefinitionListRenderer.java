package io.github.dkruempe.kb.present;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the PDF definition-term pattern into a real definition list.
 *
 * <p>IBM manuals set a term such as {@code identifier-1} in bold italic on its
 * own line and indent the following explanation. The PDF renderer emits the
 * term and body as ordinary prose paragraphs, which loses the hanging indent.
 * This pass groups a short term with its following prose paragraphs. It is
 * presentation-only and leaves the stored chunk text untouched.</p>
 */
public final class DefinitionListRenderer {

    private static final Pattern TERM = Pattern.compile(
            "<p class=\"prose\"><strong><em>(.*?)</em></strong>(.*?)</p>",
            Pattern.DOTALL);
    private static final Pattern PROSE = Pattern.compile(
            "\\s*<p class=\"prose\">(.*?)</p>", Pattern.DOTALL);

    private DefinitionListRenderer() {
    }

    public static String enhance(String html) {
        if (html == null || html.isEmpty()) {
            return html;
        }
        StringBuilder result = new StringBuilder(html.length() + 128);
        int position = 0;
        while (position < html.length()) {
            Matcher term = TERM.matcher(html);
            term.region(position, html.length());
            if (!term.find()) {
                result.append(html, position, html.length());
                break;
            }
            String name = term.group(1).strip();
            if (name.isEmpty() || name.length() > 80 || name.endsWith(".")) {
                result.append(html, position, term.end());
                position = term.end();
                continue;
            }
            List<String> definitions = new ArrayList<>();
            int cursor = term.end();
            while (cursor < html.length()) {
                Matcher prose = PROSE.matcher(html);
                prose.region(cursor, html.length());
                if (!prose.lookingAt()) {
                    break;
                }
                String content = prose.group(1);
                if (content.startsWith("<strong><em>")
                        || content.startsWith("For a discussion")
                        || content.startsWith("For more information")) {
                    break;
                }
                definitions.add(content);
                cursor = prose.end();
            }
            if (definitions.isEmpty()) {
                result.append(html, position, term.end());
                position = term.end();
                continue;
            }
            result.append(html, position, term.start());
            result.append("<dl class=\"definition-list\">\n<dt>")
                    .append(term.group(1)).append("</dt>\n");
            String rest = term.group(2).strip();
            if (!rest.isEmpty()) {
                result.append("<dd>").append(rest).append("</dd>\n");
            }
            for (String definition : definitions) {
                result.append("<dd>").append(definition).append("</dd>\n");
            }
            result.append("</dl>\n");
            position = cursor;
        }
        return result.toString();
    }
}
