package io.github.dkruempe.kb.domain.norm;

import java.util.ArrayList;
import java.util.List;

/**
 * Helpers for the optional {@link InlineSpan} presentation layer.
 *
 * <p>All helpers keep the invariant that the concatenation of the span texts
 * is the block text; a caller that cannot preserve it drops the spans and
 * renders plain text instead.</p>
 */
public final class InlineSpans {

    private InlineSpans() {
    }

    public static String text(List<InlineSpan> spans) {
        if (spans == null || spans.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (InlineSpan span : spans) {
            if (span == null) {
                continue;
            }
            text.append(span.text());
        }
        return text.toString();
    }

    public static List<InlineSpan> concat(List<InlineSpan> first, List<InlineSpan> second) {
        if (first == null || first.isEmpty()) {
            return compact(second);
        }
        if (second == null || second.isEmpty()) {
            return compact(first);
        }
        List<InlineSpan> joined = new ArrayList<>(first.size() + second.size());
        joined.addAll(first);
        joined.addAll(second);
        return compact(joined);
    }

    public static List<InlineSpan> append(List<InlineSpan> spans, InlineSpan span) {
        if (span == null || span.text().isEmpty()) {
            return compact(spans);
        }
        List<InlineSpan> joined = new ArrayList<>((spans == null ? 0 : spans.size()) + 1);
        if (spans != null) {
            joined.addAll(spans);
        }
        joined.add(span);
        return compact(joined);
    }

    /**
     * Cuts {@code [from, to)} (UTF-16 offsets) out of the span list.
     * Offsets outside the text are clamped.
     */
    public static List<InlineSpan> slice(List<InlineSpan> spans, int from, int to) {
        if (spans == null || spans.isEmpty() || to <= from) {
            return List.of();
        }
        List<InlineSpan> result = new ArrayList<>();
        int offset = 0;
        for (InlineSpan span : spans) {
            if (span == null) {
                continue;
            }
            int length = span.text().length();
            int spanStart = offset;
            int spanEnd = offset + length;
            offset = spanEnd;
            if (spanEnd <= from) {
                continue;
            }
            if (spanStart >= to) {
                break;
            }
            int start = Math.max(0, from - spanStart);
            int end = Math.min(length, to - spanStart);
            if (end > start) {
                result.add(new InlineSpan(span.text().substring(start, end),
                        span.bold(), span.italic(), span.monospaced()));
            }
        }
        return compact(result);
    }

    /** Strips leading and trailing whitespace, like {@link String#strip()}. */
    public static List<InlineSpan> strip(List<InlineSpan> spans) {
        if (spans == null || spans.isEmpty()) {
            return List.of();
        }
        String text = text(spans);
        int start = 0;
        int end = text.length();
        while (start < end && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return slice(spans, start, end);
    }

    /** Strips trailing whitespace, like {@link String#stripTrailing()}. */
    public static List<InlineSpan> stripTrailing(List<InlineSpan> spans) {
        if (spans == null || spans.isEmpty()) {
            return List.of();
        }
        String text = text(spans);
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return slice(spans, 0, end);
    }

    public static List<InlineSpan> compact(List<InlineSpan> spans) {
        if (spans == null || spans.isEmpty()) {
            return List.of();
        }
        List<InlineSpan> result = new ArrayList<>(spans.size());
        for (InlineSpan span : spans) {
            if (span == null || span.text().isEmpty()) {
                continue;
            }
            int last = result.size() - 1;
            if (last >= 0) {
                InlineSpan previous = result.get(last);
                if (previous.bold() == span.bold()
                        && previous.italic() == span.italic()
                        && previous.monospaced() == span.monospaced()) {
                    result.set(last, new InlineSpan(previous.text() + span.text(),
                            previous.bold(), previous.italic(), previous.monospaced()));
                    continue;
                }
            }
            result.add(span);
        }
        return List.copyOf(result);
    }

    /**
     * Returns the spans only when they reproduce {@code expected} exactly.
     * Otherwise the result is one plain span, so a presentation fragment can
     * never show text that differs from the retrievable chunk text.
     */
    public static List<InlineSpan> verified(List<InlineSpan> spans, String expected) {
        String value = expected == null ? "" : expected;
        List<InlineSpan> compacted = compact(spans);
        if (!text(compacted).equals(value)) {
            return value.isEmpty() ? List.of() : List.of(InlineSpan.plain(value));
        }
        return compacted;
    }
}
