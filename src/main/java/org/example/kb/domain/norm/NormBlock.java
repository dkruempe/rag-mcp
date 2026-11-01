package org.example.kb.domain.norm;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Common intermediate representation for every parser. The chunker only sees
 * this format, so parsers (HTML, PDF, Confluence, ...) stay independent.
 */
public sealed interface NormBlock {

    String text();

    record Prose(String text) implements NormBlock {
    }

    /**
     * Title of one catalogue entry, for example {@code -917 BIND PACKAGE
     * FAILED}. The chunker starts a new chunk at every entry so the title and
     * the text that answers it stay retrievable together.
     */
    record CatalogEntry(String text) implements NormBlock {
    }

    /**
     * A heading line recognised by the layout parser. It is kept in the block
     * stream so section assignment can split a page at the heading; the chunker
     * does not emit it as body text because the section already carries it in
     * {@code heading_path}.
     */
    record Heading(String text) implements NormBlock {
    }

    record Code(String text, String language) implements NormBlock {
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
