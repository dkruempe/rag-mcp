package org.example.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.TermAlias;
import org.example.kb.store.TermAliasRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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

        String expanded = expander.expand(question, "db2");

        assertThat(expanded).contains("LISTAGG").doesNotContain("truncate");
        // English questions keep their function words (AND precision).
        assertThat(expanded).isEqualTo(question);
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

    // --- German operator questions: alias + function-word filter ---------------

    /** Alias rows from seed-term-alias.sql that the regression questions rely on. */
    private static final List<TermAlias> OPERATOR_ALIASES = List.of(
            new TermAlias("tabelle", "table", null),
            new TermAlias("gesperrt", "locked", null),
            new TermAlias("sperre", "lock", null),
            new TermAlias("sperren", "lock", null),
            new TermAlias("verriegelung", "lock", null),
            new TermAlias("speicher", "memory", null),
            new TermAlias("bufferpool", "buffer pool", null),
            new TermAlias("zeitüberschreitung", "timeout", null),
            new TermAlias("berechtigung", "authorization", null),
            new TermAlias("fehler", "error", null),
            new TermAlias("spalte", "column", null),
            new TermAlias("zeile", "row", null),
            new TermAlias("datensatz", "record", null));

    @ParameterizedTest(name = "{0}")
    @MethodSource("germanOperatorQuestions")
    void expandsGermanOperatorQuestionsAndDropsFunctionWords(String question,
            List<String> expectedTerms) {
        String expanded = expander(OPERATOR_ALIASES).expand(question, null);

        assertThat(expanded).contains(expectedTerms.toArray(String[]::new));
        assertThat(expanded).doesNotContainPattern(
                "(?iu)\\b(?:wie|was|warum|wieso|ist|sind|den|dem|der|die|das|ein|eine|einen"
                        + "|einer|mit|und|für|auf|ich|welche|welchen|bei|aus|tun)\\b");
    }

    static Stream<Arguments> germanOperatorQuestions() {
        return Stream.of(
                Arguments.of("Wie sperre ich eine Tabelle?", List.of("table", "lock")),
                Arguments.of("Warum ist die Tabelle gesperrt, was tun?",
                        List.of("table", "locked")),
                Arguments.of("Wie erhöhe ich den Speicher für den Bufferpool?",
                        List.of("memory", "buffer pool")),
                Arguments.of("Wie lese ich eine Spalte aus einer Zeile?",
                        List.of("column", "row")),
                Arguments.of("Was bedeutet SQLCODE -803 und wie behebe ich den Fehler?",
                        List.of("error", "SQLCODE -803")),
                Arguments.of("Wie funktioniert die Verriegelung bei einer Tabelle?",
                        List.of("lock", "table")),
                Arguments.of("Was passiert bei einer Zeitüberschreitung der Verbindung?",
                        List.of("timeout")),
                Arguments.of("Welche Berechtigung brauche ich für einen Datensatz?",
                        List.of("authorization", "record")),
                Arguments.of("Wie prüfe ich den Datensatz mit SQLCODE -904?",
                        List.of("record", "SQLCODE -904")),
                Arguments.of("Wie ändere ich den Index für die Tabelle?", List.of("table")));
    }

    @Test
    void filtersFunctionWordsButKeepsIdentifiersAndQuotedPhrases() {
        QueryExpander expander = expander(OPERATOR_ALIASES);

        String expanded = expander.expand(
                "Wie ist die Tabelle gesperrt und was tun mit SQLCODE -803?", null);

        assertThat(expanded).contains("Tabelle", "gesperrt", "SQLCODE -803");
        assertThat(expanded).doesNotContainPattern("(?iu)\\b(?:wie|ist|die|und|was|mit|tun)\\b");
    }

    @Test
    void preservesDoubleQuotedPhrasesVerbatim() {
        String filtered = expander(List.of()).filterFunctionWords(
                "Was bedeutet \"lock und table\" und wie geht das?");

        assertThat(filtered).contains("\"lock und table\"");
        assertThat(filtered).startsWith("bedeutet");
        assertThat(filtered).doesNotContainPattern("(?iu)\\b(?:was|wie|das)\\b");
    }

    @Test
    void keepsDottedKeysCodesAndBooleanOperators() {
        // German question, so the filter runs; protected tokens survive.
        String filtered = expander(List.of()).filterFunctionWords(
                "Wie nutze ich server.port und SQLCODE -803 mit DFHAC2206 oder [1 TO 5]?");

        assertThat(filtered).contains("server.port", "SQLCODE -803", "DFHAC2206",
                "[1 TO 5]");
        assertThat(filtered).doesNotContainPattern("\\b(?:Wie|wie|ich|und|mit|oder)\\b");
        // English questions are left untouched so AND precision is preserved.
        assertThat(expander(List.of()).filterFunctionWords("How to use server.port and SQLCODE -803"))
                .isEqualTo("How to use server.port and SQLCODE -803");
    }

    @Test
    void fallsBackToTheOriginalWhenEveryTokenIsAFunctionWord() {
        String query = "Wie ist das?";

        assertThat(expander(List.of()).filterFunctionWords(query)).isEqualTo(query);
    }

    @Test
    void leavesQueriesWithoutFunctionWordsVerbatim() {
        assertThat(expander(List.of()).filterFunctionWords("lock table")).isEqualTo("lock table");
    }

    @Test
    void leavesNounOnlyGermanQueriesIntact() {
        // German is detected from the nouns alone, but there is no function
        // word to drop: identifiers and quoted phrases stay verbatim.
        QueryExpander expander = expander(List.of());

        assertThat(expander.filterFunctionWords("Datenbank Sperre Zeitüberschreitung"))
                .isEqualTo("Datenbank Sperre Zeitüberschreitung");
        assertThat(expander.filterFunctionWords(
                "Datenbank Sperre \"lock timeout\" SQLCODE -911"))
                .isEqualTo("Datenbank Sperre \"lock timeout\" SQLCODE -911");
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
