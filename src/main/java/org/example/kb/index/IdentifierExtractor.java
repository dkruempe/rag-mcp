package org.example.kb.index;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Technical identifiers are the strongest signal in IBM/Spring documentation.
 * BM25 alone often ranks prose about a statement above the exact statement, so
 * identifiers get an exact-match field and a query-time boost.
 */
public final class IdentifierExtractor {

    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("\\bSQLCODE\\s*-?\\d+\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bSQLSTATE\\s+[0-9A-Z]{5}\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bEXEC\\s+CICS\\s+[A-Z]+\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bDFH[A-Z0-9]{2,10}\\b"),
            Pattern.compile("\\b[A-Z]{2,8}[0-9]{2,5}\\b"));

    private static final Pattern SQL_CODES_CONTEXT = Pattern.compile(
            "\\bSQL\\s+CODES?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SQL_CODE_NUMBER = Pattern.compile(
            "(?<![\\w-])-(\\d{3,5})\\b");

    private IdentifierExtractor() {
    }

    public static Set<String> extract(String text) {
        Set<String> identifiers = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return identifiers;
        }
        for (Pattern pattern : PATTERNS) {
            Matcher matcher = pattern.matcher(text);
            while (matcher.find()) {
                String value = matcher.group().strip();
                if (value.length() >= 3) {
                    identifiers.add(value.toLowerCase(Locale.ROOT));
                }
            }
        }
        // The Db2 Codes catalog prints rows as "-803 AN INSERTED ..."; the word
        // SQLCODE only appears in the chapter heading. Recover the exact
        // identifier from that section so "SQLCODE -803" still has a posting.
        if (SQL_CODES_CONTEXT.matcher(text).find()) {
            Matcher codes = SQL_CODE_NUMBER.matcher(text);
            while (codes.find()) {
                identifiers.add("sqlcode -" + codes.group(1));
                identifiers.add("sqlcode " + codes.group(1));
            }
        }
        return identifiers;
    }
}
