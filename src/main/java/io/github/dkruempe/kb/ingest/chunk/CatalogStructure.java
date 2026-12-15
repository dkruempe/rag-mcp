package io.github.dkruempe.kb.ingest.chunk;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormSection;

/**
 * Document-structure classification shared by the chunker: which headings belong
 * to a catalogue entry, which sections are navigation boilerplate, and whether a
 * table is a fragmented keyword list. These rules are pure text/structure
 * predicates with no chunk state, which keeps {@link StructureAwareChunker}
 * focused on the size and overlap rules.
 */
final class CatalogStructure {

    /**
     * A chunk that starts with a catalogue entry title names the entry it belongs
     * to. Such chunks are retrieval units by themselves and are never folded into
     * a neighbouring tiny prose chunk.
     */
    static final Pattern CATALOG_ENTRY_TITLE =
            Pattern.compile("^[\\u2212-]\\d{3,5}\\s+\\S");

    private static final Set<String> IBM_PRODUCTS = Set.of(
            "db2", "db2-luw", "db2-zos", "cics", "cobol", "zos", "hlasm");

    /**
     * Headings that close a catalogue entry. Everything else inside the entry body
     * (Explanation, System action, SQLSTATE, wrapped title lines) keeps the title
     * as the breadcrumb of the following overflow chunks.
     */
    private static final Set<String> CATALOG_END_HEADINGS = Set.of(
            "related reference", "related links", "related tasks", "related information",
            "related concepts", "parent topic");

    /** Entry sub-labels that belong in the body, not in the title or heading path. */
    private static final Set<String> CATALOG_BODY_LABELS = Set.of("sqlstate", "sqlcode");

    /** A caps heading inside an entry is a wrapped title line, not a new section. */
    private static final double CATALOG_TITLE_UPPERCASE_SHARE = 0.6;

    /**
     * A very short, headerless table inside a catalogue entry is a ragged
     * keyword-list fragment, not a real IBM table. Keep it in the entry prose so
     * the list stays anchored; larger tables remain atomic.
     */
    private static final int CATALOG_TABLE_FRAGMENT_TOKENS = 12;
    private static final int CATALOG_TABLE_FRAGMENT_LINES = 3;
    private static final Set<String> BOILERPLATE_HEADINGS = Set.of(
            "contents", "notices", "legal notices", "safety notices", "trademarks", "index",
            "preface", "about this book", "about this information", "glossary", "bibliography",
            "related publications", "how to send your comments", "send us your comments");

    private CatalogStructure() {
    }

    static boolean isIbmProduct(String product) {
        return product != null && IBM_PRODUCTS.contains(normalize(product));
    }

    /**
     * IBM manuals repeat navigation and legal matter in every PDF: Contents,
     * Notices, Trademarks, Index, Preface, About this book, Bibliography. These
     * chunks match many query terms but never contain the answer; dropping them
     * improves precision without touching the remaining chunk text (and thus
     * without invalidating the embedding cache).
     */
    static boolean isBoilerplate(String product, NormSection section, String headingPath) {
        if (!isIbmProduct(product)) {
            return false;
        }
        if (section.heading() != null && BOILERPLATE_HEADINGS.contains(normalize(section.heading()))) {
            return true;
        }
        if (headingPath != null) {
            for (String segment : headingPath.split(" > ")) {
                if (BOILERPLATE_HEADINGS.contains(normalize(segment))) {
                    return true;
                }
            }
        }
        return tocLike(section);
    }

    private static boolean tocLike(NormSection section) {
        if (section.blocks() == null) {
            return false;
        }
        int lines = 0;
        int tocLines = 0;
        for (NormBlock block : section.blocks()) {
            if (block == null || block instanceof NormBlock.Heading || block.text() == null) {
                continue;
            }
            for (String line : block.text().split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                lines++;
                if (line.matches(".*\\.{5,}\\s*\\d+.*")) {
                    tocLines++;
                }
            }
        }
        return lines >= 4 && tocLines >= 3 && tocLines * 4 >= lines;
    }

    static String normalize(String text) {
        return text == null ? ""
                : text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    static boolean isCatalogTableFragment(String text, int tokens) {
        if (tokens > CATALOG_TABLE_FRAGMENT_TOKENS) {
            return false;
        }
        long lines = text == null ? 0 : text.lines().filter(line -> !line.isBlank()).count();
        return lines >= 2 && lines <= CATALOG_TABLE_FRAGMENT_LINES;
    }

    /**
     * True when a layout heading is already represented by the outline section
     * title. Only that duplicate is dropped; a subheading such as
     * {@code ROUNDED phrase} is body structure and must stay in the chunk.
     */
    static boolean isSectionHeading(NormSection section, String heading) {
        String actual = normalize(heading);
        String expected = normalize(section == null ? null : section.heading());
        if (actual.isEmpty() || expected.isEmpty()) {
            return false;
        }
        return actual.equals(expected)
                || actual.startsWith(expected + " ")
                || actual.startsWith(expected + ":")
                || expected.startsWith(actual + " ");
    }

    static boolean isCatalogBodyLabel(String text) {
        String normalized = normalize(text);
        if (normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1).strip();
        }
        return CATALOG_BODY_LABELS.contains(normalized);
    }

    static boolean isCatalogEndHeading(String text) {
        String normalized = normalize(text);
        normalized = normalized.replaceFirst("\\s+\\d{1,4}$", "").strip();
        if (normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1).strip();
        }
        return CATALOG_END_HEADINGS.contains(normalized);
    }

    static boolean isUpperCaseTitleLine(String text) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty() || value.length() > 200) {
            return false;
        }
        int letters = 0;
        int uppercase = 0;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (Character.isLetter(character)) {
                letters++;
                if (Character.isUpperCase(character)) {
                    uppercase++;
                }
            }
        }
        return letters > 0 && (double) uppercase / letters >= CATALOG_TITLE_UPPERCASE_SHARE;
    }

    static boolean startsCatalogEntry(String text) {
        return text != null && CATALOG_ENTRY_TITLE.matcher(text.stripLeading()).find();
    }
}
