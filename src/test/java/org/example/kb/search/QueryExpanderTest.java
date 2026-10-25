package org.example.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.TermAlias;
import org.example.kb.store.TermAliasRepository;
import org.junit.jupiter.api.Test;

class QueryExpanderTest {

    private final KbProperties properties = new KbProperties();

    @Test
    void appendsEnglishEquivalentsForGermanTerms() {
        QueryExpander expander = expander(List.of(
                new TermAlias("sperre", "lock", null),
                new TermAlias("tabelle", "table", null),
                new TermAlias("explizit", "explicit", null)));

        String expanded = expander.expand("Wie sperre ich eine Tabelle explizit?", null);

        assertThat(expanded).contains(" lock").contains(" table").contains(" explicit");
    }

    @Test
    void doesNotAppendTermsAlreadyPresentInEnglish() {
        QueryExpander expander = expander(List.of(new TermAlias("tabelle", "table", null)));

        assertThat(expander.expand("Tabelle table", null)).isEqualTo("Tabelle table");
    }

    @Test
    void onlyMatchesWholeWords() {
        QueryExpander expander = expander(List.of(new TermAlias("tabelle", "table", null)));

        assertThat(expander.expand("Tabellenspalte", null)).isEqualTo("Tabellenspalte");
    }

    @Test
    void honoursProductScope() {
        QueryExpander expander = expander(List.of(new TermAlias("sperre", "lock", "db2")));

        assertThat(expander.expand("Sperre", "spring-boot")).isEqualTo("Sperre");
        assertThat(expander.expand("Sperre", "db2")).contains(" lock");
    }

    @Test
    void doesNotApplyProductSpecificTermsWithoutAProduct() {
        QueryExpander expander = expander(List.of(
                new TermAlias("kopiere", "copy", "cics"),
                new TermAlias("kopiere", "move", "cobol"),
                new TermAlias("kopiere", "duplicate", null)));

        String expanded = expander.expand("Wie kopiere ich Daten?", null);

        assertThat(expanded).contains(" duplicate").doesNotContain(" copy").doesNotContain(" move");
        assertThat(expander.expand("Wie kopiere ich Daten?", " ")).contains(" duplicate");
    }

    @Test
    void expandsProductScopedAcronymAlias() {
        QueryExpander expander = expander(List.of(
                new TermAlias("concurrent tasks", "MXT", "cics")));
        String question = "How do I set the maximum number of concurrent tasks in a CICS region?";

        assertThat(expander.expand(question, "cics")).endsWith(" MXT");
        assertThat(expander.expand(question, "db2")).doesNotContain("MXT");
        assertThat(expander.expand(question, null)).doesNotContain("MXT");
    }

    @Test
    void respectsMaxTerms() {
        properties.getSearch().setGlossaryMaxTerms(1);
        QueryExpander expander = expander(List.of(
                new TermAlias("sperre", "lock", null),
                new TermAlias("tabelle", "table", null)));

        String expanded = expander.expand("Sperre Tabelle", null);

        assertThat(expanded.split(" ")).hasSize(3); // original two words + one term
    }

    @Test
    void canBeDisabled() {
        properties.getSearch().setGlossaryEnabled(false);
        QueryExpander expander = expander(List.of(new TermAlias("sperre", "lock", null)));

        assertThat(expander.expand("Sperre", null)).isEqualTo("Sperre");
    }

    private QueryExpander expander(List<TermAlias> aliases) {
        TermAliasRepository repository = new TermAliasRepository() {
            @Override
            public List<TermAlias> findAll() {
                return aliases;
            }
        };
        return new QueryExpander(repository, properties);
    }
}
