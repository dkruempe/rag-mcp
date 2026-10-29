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
    void db2ScopedAliasAppliesToBothSplitPlatforms() {
        QueryExpander expander = expander(List.of(new TermAlias("sperre", "lock", "db2")));

        assertThat(expander.expand("Sperre", "db2-luw")).contains(" lock");
        assertThat(expander.expand("Sperre", "db2-zos")).contains(" lock");
        assertThat(expander.expand("Sperre", "cobol")).isEqualTo("Sperre");
    }

    @Test
    void platformScopedAliasDoesNotLeakToTheOtherPlatform() {
        QueryExpander expander = expander(List.of(
                new TermAlias("sperre", "lock", "db2-luw"),
                new TermAlias("sperre", "quiesce", "db2-zos")));

        assertThat(expander.expand("Sperre", "db2-luw")).contains(" lock").doesNotContain("quiesce");
        assertThat(expander.expand("Sperre", "db2-zos")).contains("quiesce").doesNotContain(" lock");
        // The compatibility alias covers both platforms.
        assertThat(expander.expand("Sperre", "db2")).contains(" lock", "quiesce");
    }

    @Test
    void db2CanonicalRulesApplyToBothSplitPlatforms() {
        QueryExpander expander = expander(List.of());
        String question =
                "How do I delete every row from a table without dropping the table definition?";

        assertThat(expander.expand(question, "db2-luw")).endsWith(" truncate table");
        assertThat(expander.expand(question, "db2-zos")).endsWith(" truncate table");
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

    @Test
    void expandsDeleteAllRowsToTruncateForDb2() {
        QueryExpander expander = expander(List.of());
        String question =
                "How do I delete every row from a table without dropping the table definition?";

        assertThat(expander.expand(question, "db2")).endsWith(" truncate table");
        assertThat(expander.expand(question, "cics")).doesNotContain("truncate");
        assertThat(expander.expand(question, null)).doesNotContain("truncate");
    }

    @Test
    void doesNotExpandDeleteAllRowsWhenAWhereClauseIsRequested() {
        QueryExpander expander = expander(List.of());

        String expanded = expander.expand(
                "How do I delete all rows from a table where the status is old?", "db2");

        assertThat(expanded).doesNotContain("truncate");
    }

    @Test
    void expandsRollbackPointToSavepointForDb2() {
        QueryExpander expander = expander(List.of());
        String question =
                "How do I mark a point inside a transaction so that I can roll back to it later?";

        assertThat(expander.expand(question, "db2")).endsWith(" savepoint");
        assertThat(expander.expand(question, "cobol")).doesNotContain("savepoint");
        assertThat(expander.expand("How do I roll back a transaction?", "db2"))
                .doesNotContain("savepoint");
    }

    @Test
    void expandsConcatenateAcrossRowsToListagg() {
        QueryExpander expander = expander(List.of(
                new TermAlias("verkette", "concatenate", "db2"),
                new TermAlias("werte", "values", "db2"),
                new TermAlias("zeilen", "rows", "db2"),
                new TermAlias("liste", "list", "db2")));
        String question = "Wie verkette ich Werte aus mehreren Zeilen zu einer einzigen Liste?";

        assertThat(expander.expand(question, "db2")).endsWith(" listagg");
        assertThat(expander.expand(question, "zos")).doesNotContain("listagg");
        assertThat(expander.expand("Wie verkette ich zwei Spalten?", "db2"))
                .doesNotContain("listagg");
    }

    @Test
    void doesNotDuplicateAnExplicitCanonicalTerm() {
        QueryExpander expander = expander(List.of());
        String question = "How do I concatenate multiple rows with LISTAGG?";

        assertThat(expander.expand(question, "db2")).isEqualTo(question);
    }

    @Test
    void expandsSharedWorkingStorageToExternalClauseForCobol() {
        QueryExpander expander = expander(List.of());
        String question = "How can separate programs share the same working-storage data item?";

        assertThat(expander.expand(question, "cobol")).endsWith(" external clause");
        assertThat(expander.expand(question, "db2")).doesNotContain("external clause");
        assertThat(expander.expand("How do programs share data?", "cobol"))
                .doesNotContain("external clause");
    }

    @Test
    void expandsCallsInTheSameLoadModuleToNestedCobolPrograms() {
        QueryExpander expander = expander(List.of());
        String english = "How does one program call another program that is linked into the same "
                + "load module?";

        assertThat(expander.expand(english, "cobol")).endsWith(" nested cobol programs");
        assertThat(expander.expand(english, "cics")).doesNotContain("nested cobol programs");

        QueryExpander german = expander(List.of(
                new TermAlias("rufe", "calling", "cobol"),
                new TermAlias("verschachteltes", "nested", "cobol")));
        assertThat(german.expand("Wie rufe ich ein verschachteltes COBOL-Programm auf?", "cobol"))
                .endsWith(" nested cobol programs");
    }

    @Test
    void expandsGermanCommentsToCommentLines() {
        QueryExpander expander = expander(List.of(
                new TermAlias("kommentare", "comments", "cobol"),
                new TermAlias("quelltext", "source", "cobol")));

        String expanded = expander.expand(
                "Wie kennzeichne ich Kommentare im COBOL-Quelltext?", "cobol");

        assertThat(expanded).endsWith(" comment lines");
        assertThat(expander.expand("Wie kennzeichne ich Kommentare im Quelltext?", "zos"))
                .doesNotContain("comment lines");
    }

    @Test
    void expandsHardLinkQuestionsToThePluralHeading() {
        QueryExpander expander = expander(List.of());

        assertThat(expander.expand(
                "Was ist ein Hard Link im z/OS UNIX-Dateisystem?", "zos"))
                .endsWith(" hard links");
        assertThat(expander.expand("What is a hard link?", "cobol"))
                .doesNotContain("hard links");
    }

    @Test
    void expandsZfsMountQuestionsToTheManualHeading() {
        QueryExpander expander = expander(List.of(
                new TermAlias("dateisystem", "file system", "zos"),
                new TermAlias("binde", "mounting", "zos")));

        String expanded = expander.expand(
                "Wie binde ich ein zFS-Dateisystem in z/OS UNIX ein?", "zos");

        assertThat(expanded).endsWith(" mounting zfs file systems");
        assertThat(expander.expand("Wie binde ich ein Dateisystem ein?", "zos"))
                .doesNotContain("mounting zfs file systems");
    }

    @Test
    void expandsAutoConfigurationForSpringBoot() {
        QueryExpander expander = expander(List.of(
                new TermAlias("autokonfiguration", "auto-configuration", "spring-boot"),
                new TermAlias("auto-konfiguration", "auto-configuration", "spring-boot")));

        assertThat(expander.expand("Wie funktioniert die Autokonfiguration?", "spring-boot"))
                .endsWith(" auto-configuration");
        assertThat(expander.expand("Wie funktioniert die Auto-Konfiguration?", "spring-boot"))
                .endsWith(" auto-configuration");
        assertThat(expander.expand("Wie funktioniert die Autokonfiguration?", "db2"))
                .doesNotContain("auto-configuration");
    }

    @Test
    void expandsResumptionToRestartForSpringBatch() {
        QueryExpander expander = expander(List.of(
                new TermAlias("wiederaufnahme", "restart", "spring-batch")));

        assertThat(expander.expand("Wie funktioniert die Wiederaufnahme eines Jobs?", "spring-batch"))
                .endsWith(" restart");
        assertThat(expander.expand("Wie funktioniert die Wiederaufnahme eines Jobs?", "db2"))
                .doesNotContain("restart");
    }

    @Test
    void expandsOperationalTermsForEveryProduct() {
        QueryExpander expander = expander(List.of(
                new TermAlias("überwachung", "monitoring", null),
                new TermAlias("bereitstellung", "deployment", null),
                new TermAlias("richtlinie", "policy", null),
                new TermAlias("überspringen", "skip", null)));

        String expanded = expander.expand(
                "Wie funktioniert die Überwachung und Bereitstellung mit einer Richtlinie "
                        + "zum Überspringen?", null);

        assertThat(expanded).contains(" monitoring", " deployment", " policy", " skip");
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
