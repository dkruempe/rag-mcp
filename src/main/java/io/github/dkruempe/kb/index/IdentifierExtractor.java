package io.github.dkruempe.kb.index;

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
    /**
     * A catalog row such as {@code -917 BIND PACKAGE FAILED}. Only matches a
     * code at the start of a line followed by an upper-case/description token,
     * so prose like "-917 was returned" is not tagged as a SQL code.
     */
    private static final Pattern SQL_CODE_ROW = Pattern.compile(
            "(?m)^\\s*-(\\d{3,5})[ \\t]+[A-Z0-9(]");

    /**
     * A catalog row may start with a lower-case placeholder
     * ({@code -204 name IS AN UNDEFINED NAME}). The upper-case-only pattern
     * above misses those, so a second pass accepts any row whose text still has
     * enough upper-case mass to be a title. A prose sentence such as
     * {@code -917 was returned by Db2} stays below that bar.
     */
    private static final Pattern SQL_CODE_ROW_ANY = Pattern.compile(
            "(?m)^\\s*-(\\d{3,5})[ \\t]+(\\S.*)$");

    private static final double MIN_TITLE_UPPERCASE_SHARE = 0.30;
    /**
     * A query that is (or names) one bare code, e.g. "-917" or "  -917 ".
     * The lookarounds require the code to stand on its own, so date ranges
     * ("2020-2024") and hyphenated words do not become SQL codes.
     */
    private static final Pattern BARE_SQL_CODE_QUERY = Pattern.compile(
            "(?<!\\S)-(\\d{3,5})(?!\\S)");

    private IdentifierExtractor() {
    }

    /**
     * Identifiers for indexing a chunk. Code-catalog rows are recognized even
     * when the surrounding chunk does not repeat "SQL codes" in its heading.
     * A bare negative number in prose is still not an identifier; use
     * {@link #extractQuery(String)} for user queries.
     */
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
                addSqlCode(identifiers, codes.group(1));
            }
        }
        // Row-anchored recovery for chunks whose heading path is not part of the
        // Codes chapter (e.g. a page split that starts mid-catalog).
        Matcher rows = SQL_CODE_ROW.matcher(text);
        while (rows.find()) {
            addSqlCode(identifiers, rows.group(1));
        }
        Matcher looseRows = SQL_CODE_ROW_ANY.matcher(text);
        while (looseRows.find()) {
            if (looksLikeCatalogTitle(looseRows.group(2))) {
                addSqlCode(identifiers, looseRows.group(1));
            }
        }
        return identifiers;
    }

    /**
     * Identifiers for a user query. Behaves like {@link #extract(String)} but
     * additionally recognizes a bare SQL code ("-917"), which is how users
     * copy an error code out of a message without naming SQLCODE.
     */
    public static Set<String> extractQuery(String query) {
        Set<String> identifiers = extract(query);
        if (query == null || query.isBlank()) {
            return identifiers;
        }
        Matcher bare = BARE_SQL_CODE_QUERY.matcher(query);
        while (bare.find()) {
            String digits = bare.group(1);
            // Always add the bare code as well. A code catalog prints "-803"
            // in the table cell while "SQLCODE" only appears in the chapter
            // heading, so the exact phrase "sqlcode -803" is absent from the
            // passage even though the code itself is there.
            addSqlCode(identifiers, digits);
            identifiers.add("-" + digits);
        }
        return identifiers;
    }

    private static boolean looksLikeCatalogTitle(String text) {
        int letters = 0;
        int uppercase = 0;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (Character.isLetter(value)) {
                letters++;
                if (Character.isUpperCase(value)) {
                    uppercase++;
                }
            }
        }
        return letters > 0 && (double) uppercase / letters >= MIN_TITLE_UPPERCASE_SHARE;
    }

    private static void addSqlCode(Set<String> identifiers, String digits) {
        identifiers.add("sqlcode -" + digits);
        identifiers.add("sqlcode " + digits);
    }
}
