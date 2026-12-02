package io.github.dkruempe.kb.ingest.chunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Regroups a generated property-reference table into chunks that keep property
 * families together.
 *
 * <p>The "Common Application Properties" appendix of the Spring Boot reference
 * is one table per area (Data, Server, Web, ...) with hundreds of rows each.
 * The chunker treats tables as atomic, so such a page becomes a handful of
 * multi-thousand-token chunks and a question about a single key competes with
 * every unrelated key in the same area. This splitter is only used for tables
 * whose first column is a dotted property key.</p>
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>A row is the smallest unit: a key is never separated from its
 *       description and default value, even when the row alone exceeds the
 *       budget.</li>
 *   <li>A family is the first two dot-separated key segments
 *       ({@code spring.datasource}, {@code server.servlet}). A group starts and
 *       ends at a family boundary; a family is only split (evenly, at row
 *       boundaries) when it alone does not fit the budget.</li>
 *   <li>Families that are smaller than the budget share a group with their
 *       neighbours instead of producing fragment chunks.</li>
 *   <li>Every group repeats the header and separator row, so each chunk is a
 *       complete Markdown table and a hit names its columns.</li>
 * </ul>
 */
final class PropertyTableSplitter {

    private static final double MIN_KEY_RATIO = 0.8;
    private static final int MIN_DATA_ROWS = 3;

    /**
     * Lower-case dotted key: {@code spring.datasource.url},
     * {@code server.servlet.context-path}, {@code logging.level.root}.
     */
    private static final Pattern PROPERTY_KEY =
            Pattern.compile("^[a-z][a-z0-9-]*(?:\\.[a-z0-9*-]+)+$");

    private PropertyTableSplitter() {
    }

    /**
     * @return {@code true} when the first row names a {@code Name} column, the
     *         table has at least {@link #MIN_DATA_ROWS} data rows and at least
     *         80 % of the first-column cells look like property keys
     */
    static boolean isPropertyTable(String markdown) {
        List<String> rows = lines(markdown);
        if (rows.size() < MIN_DATA_ROWS + 2 || !hasHeader(rows.get(0))) {
            return false;
        }
        List<String> data = dataRows(rows);
        if (data.size() < MIN_DATA_ROWS) {
            return false;
        }
        int keys = 0;
        for (String row : data) {
            if (PROPERTY_KEY.matcher(firstCell(row)).matches()) {
                keys++;
            }
        }
        return keys >= Math.ceil(data.size() * MIN_KEY_RATIO);
    }

    /**
     * Splits a property table into groups of complete Markdown tables.
     *
     * @return one entry per group, in source order; a single entry equal to
     *         {@code markdown} when the text is not a property table or no
     *         split is needed
     */
    static List<String> split(String markdown, int budgetTokens) {
        if (markdown == null || markdown.isBlank() || !isPropertyTable(markdown)) {
            return List.of(markdown);
        }
        List<String> rows = lines(markdown);
        String header = rows.get(0) + "\n" + rows.get(1);
        int headerTokens = TokenCounter.count(rows.get(0)) + TokenCounter.count(rows.get(1));
        int rowBudget = Math.max(1, budgetTokens - headerTokens);

        List<List<String>> groups = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int currentTokens = 0;
        for (List<String> family : families(dataRows(rows))) {
            int familyTokens = tokens(family);
            if (familyTokens > rowBudget) {
                if (!current.isEmpty()) {
                    groups.add(current);
                    current = new ArrayList<>();
                    currentTokens = 0;
                }
                groups.addAll(splitEvenly(family, rowBudget));
                continue;
            }
            if (!current.isEmpty() && currentTokens + familyTokens > rowBudget) {
                groups.add(current);
                current = new ArrayList<>();
                currentTokens = 0;
            }
            current.addAll(family);
            currentTokens += familyTokens;
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }
        if (groups.size() <= 1) {
            return List.of(markdown);
        }

        List<String> result = new ArrayList<>(groups.size());
        for (List<String> group : groups) {
            result.add(header + "\n" + String.join("\n", group));
        }
        return List.copyOf(result);
    }

    /**
     * Property family: the first two dot-separated segments, so
     * {@code spring.datasource.url} and {@code spring.datasource.hikari.*}
     * share {@code spring.datasource}.
     */
    static String family(String row) {
        String key = firstCell(row);
        int first = key.indexOf('.');
        if (first < 0) {
            return key;
        }
        int second = key.indexOf('.', first + 1);
        return second < 0 ? key : key.substring(0, second);
    }

    /**
     * Groups consecutive rows of the same family. The appendix sorts by key, so
     * one family is always one contiguous run.
     */
    private static List<List<String>> families(List<String> rows) {
        List<List<String>> families = new ArrayList<>();
        String current = null;
        for (String row : rows) {
            String family = family(row);
            if (families.isEmpty() || !family.equals(current)) {
                families.add(new ArrayList<>());
                current = family;
            }
            families.get(families.size() - 1).add(row);
        }
        return families;
    }

    /**
     * Splits one oversized family into near-equal pieces so that no piece ends
     * as a tiny tail. Row boundaries are the only split points.
     */
    private static List<List<String>> splitEvenly(List<String> rows, int rowBudget) {
        List<List<String>> pieces = new ArrayList<>();
        int remainingTokens = tokens(rows);
        int index = 0;
        while (index < rows.size()) {
            int piecesLeft = Math.max(1, (int) Math.ceil(remainingTokens / (double) rowBudget));
            double target = remainingTokens / (double) piecesLeft;
            List<String> piece = new ArrayList<>();
            int pieceTokens = 0;
            while (index < rows.size()) {
                String row = rows.get(index);
                int rowTokens = TokenCounter.count(row);
                if (!piece.isEmpty()
                        && (pieceTokens >= target || pieceTokens + rowTokens > rowBudget)) {
                    break;
                }
                piece.add(row);
                pieceTokens += rowTokens;
                remainingTokens -= rowTokens;
                index++;
            }
            pieces.add(piece);
        }
        return pieces;
    }

    private static int tokens(List<String> rows) {
        int tokens = 0;
        for (String row : rows) {
            tokens += TokenCounter.count(row);
        }
        return tokens;
    }

    private static boolean hasHeader(String row) {
        return "name".equals(firstCell(row).strip().toLowerCase(Locale.ROOT));
    }

    private static List<String> dataRows(List<String> rows) {
        int start = rows.size() > 2 && isSeparator(rows.get(1)) ? 2 : 1;
        return rows.subList(start, rows.size());
    }

    private static boolean isSeparator(String row) {
        if (!row.contains("---")) {
            return false;
        }
        for (String cell : cells(row)) {
            if (!cell.matches(":?-{3,}:?")) {
                return false;
            }
        }
        return true;
    }

    private static List<String> lines(String markdown) {
        List<String> lines = new ArrayList<>();
        for (String line : markdown.split("\n", -1)) {
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        return lines;
    }

    /**
     * @return the first cell of a Markdown table row, unescaped; empty when the
     *         row does not start with a pipe
     */
    private static String firstCell(String row) {
        String trimmed = row.strip();
        if (!trimmed.startsWith("|")) {
            return "";
        }
        List<String> cells = cells(trimmed);
        return cells.isEmpty() ? "" : cells.get(0);
    }

    private static List<String> cells(String row) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        String trimmed = row.strip();
        for (int i = 0; i < trimmed.length(); i++) {
            char character = trimmed.charAt(i);
            if (character == '\\' && i + 1 < trimmed.length()
                    && trimmed.charAt(i + 1) == '|') {
                cell.append('|');
                i++;
                continue;
            }
            if (character == '|') {
                if (!cell.isEmpty() || !cells.isEmpty()) {
                    cells.add(cell.toString().strip());
                    cell.setLength(0);
                }
                continue;
            }
            cell.append(character);
        }
        if (!cell.isEmpty()) {
            cells.add(cell.toString().strip());
        }
        return cells;
    }
}
