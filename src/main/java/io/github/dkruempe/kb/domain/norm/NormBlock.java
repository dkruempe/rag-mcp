package io.github.dkruempe.kb.domain.norm;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Common intermediate representation for every parser. The chunker only sees
 * this format, so parsers (HTML, PDF, Confluence, ...) stay independent.
 *
 * <p>{@link #text()} is the authoritative payload for chunking and retrieval.
 * Some blocks additionally expose presentation-only {@link InlineSpan}s; the
 * concatenation of their texts equals {@link #text()} and nothing in the
 * retrieval path reads them.</p>
 */
public sealed interface NormBlock {

    String text();

    /** Optional styled runs; empty when the parser has no inline information. */
    default List<InlineSpan> spans() {
        return List.of();
    }

    record Prose(String text, List<InlineSpan> spans) implements NormBlock {
        public Prose {
            text = text == null ? "" : text;
            spans = spans == null ? List.of() : List.copyOf(spans);
        }

        public Prose(String text) {
            this(text, List.of());
        }
    }

    /**
     * Title of one catalogue entry, for example {@code -917 BIND PACKAGE
     * FAILED}. The chunker starts a new chunk at every entry so the title and
     * the text that answers it stay retrievable together.
     */
    record CatalogEntry(String text, List<InlineSpan> spans) implements NormBlock {
        public CatalogEntry {
            text = text == null ? "" : text;
            spans = spans == null ? List.of() : List.copyOf(spans);
        }

        public CatalogEntry(String text) {
            this(text, List.of());
        }
    }

    /**
     * A heading line recognised by the layout parser. It is kept in the block
     * stream so section assignment can split a page at the heading; the chunker
     * does not emit it as body text because the section already carries it in
     * {@code heading_path}.
     */
    record Heading(String text, List<InlineSpan> spans) implements NormBlock {
        public Heading {
            text = text == null ? "" : text;
            spans = spans == null ? List.of() : List.copyOf(spans);
        }

        public Heading(String text) {
            this(text, List.of());
        }
    }

    record Code(String text, String language, List<InlineSpan> spans) implements NormBlock {
        public Code {
            text = text == null ? "" : text;
            spans = spans == null ? List.of() : List.copyOf(spans);
        }

        public Code(String text, String language) {
            this(text, language, List.of());
        }
    }

    record Table(String markdown) implements NormBlock {
        @Override
        public String text() {
            return markdown;
        }
    }

    record ListItems(List<String> items) implements NormBlock {
        public ListItems {
            items = List.copyOf(items);
        }

        @Override
        public String text() {
            return items.stream().map(item -> "- " + item).collect(Collectors.joining("\n"));
        }
    }
}
