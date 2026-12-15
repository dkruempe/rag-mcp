package io.github.dkruempe.kb.domain;

/**
 * One persisted PDF bookmark, independent of the section/chunk hierarchy.
 *
 * @param ordinal document order of the entry as read from the PDF outline
 * @param level   1-based nesting depth
 * @param title   normalized title (already length-capped by the parser)
 * @param page    1-based target page, null when the destination did not resolve
 */
public record DocumentOutlineEntry(int ordinal, int level, String title, Integer page) {
}
