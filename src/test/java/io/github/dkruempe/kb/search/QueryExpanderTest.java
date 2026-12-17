package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.TermAlias;
import io.github.dkruempe.kb.store.TermAliasRepository;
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
    void appliesLongerPhrasesBeforeShorterOnes() {
        QueryExpander expander = expander(List.of(
                new TermAlias("pool", "single-pool-synonym", null),
                new TermAlias("buffer pool", "buffer-pool-synonym", null)));

        String expanded = expander.expand("buffer pool configuration", null);

        // Longest German term first; expansion only appends and never rewrites
        // the original phrase, so each English alias appears exactly once.
        assertThat(expanded).endsWith(" buffer-pool-synonym single-pool-synonym");
        assertThat(occurrences(expanded, "buffer-pool-synonym")).isEqualTo(1);
        assertThat(occurrences(expanded, "single-pool-synonym")).isEqualTo(1);

        // With only one slot left the longer phrase wins.
        properties.getSearch().setGlossaryMaxTerms(1);
        assertThat(expander.expand("buffer pool configuration", null))
                .endsWith(" buffer-pool-synonym")
                .doesNotContain("single-pool-synonym");

        // Without "buffer" the phrase alias must not fire as a substring match.
        assertThat(expander.expand("pool configuration", null))
                .endsWith(" single-pool-synonym")
                .doesNotContain("buffer-pool-synonym");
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
        properties.getSearch().setUnscopedCanonicalRulesEnabled(false);
        assertThat(expander.expand(question, null)).doesNotContain("truncate");
    }

    @Test
    void appliesCanonicalTermWithoutProductForUnscopedQueriesByDefault() {
        QueryExpander expander = expander(List.of());
        String question =
                "How do I delete every row from a table without dropping the table definition?";

        assertThat(expander.expand(question, null)).endsWith(" truncate table");
        assertThat(expander.expand(question, "cics")).doesNotContain("truncate");
    }

    @Test
    void mapsReferenceWordingToThePostgresqlCommand() {
        QueryExpander expander = expander(List.of());

        assertThat(expander.expand("How do I see the execution plan of a query?", "postgresql"))
                .endsWith(" EXPLAIN");
        assertThat(expander.expand("Wie sehe ich den Ausführungsplan einer Abfrage?",
                "postgresql")).endsWith(" EXPLAIN");
        assertThat(expander.expand("How can I list the queries that are currently running?",
                "postgresql")).contains("pg_stat_activity");
        assertThat(expander.expand("How do I back up a single database to a file?",
                "postgresql")).contains("pg_dump");
        // Product-scoped: other corpora keep their own vocabulary.
        assertThat(expander.expand("How do I see the execution plan of a query?", "spring-boot"))
                .doesNotContain("EXPLAIN");
    }

    @Test
    void appliesConfiguredCanonicalRulesForACustomProduct() {
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        KbProperties.ProductCanonicalRule rule = new KbProperties.ProductCanonicalRule();
        rule.setWhenAny(List.of("execution plan", "ausführungsplan"));
        rule.setAppend("EXPLAIN");
        profile.setCanonicalRules(List.of(rule));
        properties.getProducts().put("my-wiki", profile);

        QueryExpander expander = expander(List.of());

        assertThat(expander.expand("How do I see the execution plan?", "my-wiki"))
                .endsWith(" EXPLAIN");
        assertThat(expander.expand("How do I see the execution plan?", "other"))
                .doesNotContain("EXPLAIN");
        assertThat(expander.expand("EXPLAIN the execution plan", "my-wiki"))
                .doesNotContain("EXPLAIN EXPLAIN");
    }

    @Test
    void doesNotAddPostgresqlSynonymsWhenTheTermIsAlreadyNamed() {
        QueryExpander expander = expander(List.of());

        assertThat(expander.expand("How does EXPLAIN ANALYZE show the execution plan?",
                "postgresql")).doesNotContain("EXPLAIN EXPLAIN");
    }

    @Test
    void mapsPostgresqlReferenceWordingToCatalogTerms() {
        QueryExpander expander = expander(List.of());

        assertThat(expander.expand(
                "How do I change a configuration parameter for the current session only?",
                "postgresql")).contains(" SET");
        assertThat(expander.expand("How do I tune autovacuum thresholds for a busy table?",
                "postgresql")).contains("autovacuum_vacuum_threshold");
        assertThat(expander.expand(
                "How do I find the total disk size of a table including its indexes?",
                "postgresql")).contains("pg_total_relation_size");
        assertThat(expander.expand("How do I log every SQL statement the server executes?",
                "postgresql")).contains("log_statement");
        assertThat(expander.expand("Which error code reports a detected deadlock?",
                "postgresql")).contains("deadlock_detected");
    }

    @Test
    void mapsDockerWordingToPortPublishing() {
        QueryExpander expander = expander(List.of());

        assertThat(expander.expand("How do I publish a port for a container?", "docker"))
                .contains("port publishing");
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
            new TermAlias("gesperrt", "lock", null),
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
                        List.of("table", "lock")),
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

    // --- Alias-Cache: TTL, invalidate, Nebenläufigkeit -------------------------

    @Test
    void ttlZeroLoadsTheGlossaryExactlyOnce() {
        properties.getSearch().setGlossaryRefreshSeconds(0);
        CountingRepository repository = new CountingRepository(
                List.of(new TermAlias("sperre", "lock", null)));
        QueryExpander expander = new QueryExpander(repository, properties);

        expander.expand("Sperre", null);
        expander.expand("Sperre", null);

        assertThat(repository.calls()).isEqualTo(1);
    }

    @Test
    void doesNotReloadWithinTheTtl() {
        properties.getSearch().setGlossaryRefreshSeconds(60);
        CountingRepository repository = new CountingRepository(
                List.of(new TermAlias("sperre", "lock", null)));
        QueryExpander expander = new QueryExpander(repository, properties);

        assertThat(expander.expand("Sperre", null)).contains(" lock");
        assertThat(expander.expand("Sperre", null)).contains(" lock");

        assertThat(repository.calls()).isEqualTo(1);
    }

    @Test
    void reloadsAfterTheTtlExpired() throws InterruptedException {
        properties.getSearch().setGlossaryRefreshSeconds(1);
        CountingRepository repository = new CountingRepository(
                List.of(new TermAlias("sperre", "lock", null)));
        QueryExpander expander = new QueryExpander(repository, properties);

        expander.expand("Sperre", null);
        Thread.sleep(1_200L);
        expander.expand("Sperre", null);

        assertThat(repository.calls()).isEqualTo(2);
    }

    @Test
    void invalidateForcesAReload() {
        CountingRepository repository = new CountingRepository(
                List.of(new TermAlias("sperre", "lock", null)));
        QueryExpander expander = new QueryExpander(repository, properties);

        expander.expand("Sperre", null);
        expander.invalidate();
        expander.expand("Sperre", null);

        assertThat(repository.calls()).isEqualTo(2);
    }

    @Test
    void concurrentAccessLoadsOneCompleteList() throws Exception {
        CountingRepository repository = new CountingRepository(List.of(
                new TermAlias("sperre", "lock", null),
                new TermAlias("tabelle", "table", null)), 100L);
        QueryExpander expander = new QueryExpander(repository, properties);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = threads.submit(() -> {
                start.await();
                return expander.expand("Sperre Tabelle", null);
            });
            Future<String> second = threads.submit(() -> {
                start.await();
                return expander.expand("Sperre Tabelle", null);
            });
            start.countDown();

            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .allSatisfy(expanded -> assertThat(expanded).contains(" lock", " table"));
        } finally {
            threads.shutdownNow();
        }
        assertThat(repository.calls()).isEqualTo(1);
    }

    @Test
    void reloadFailureKeepsTheLastGoodGlossary() throws InterruptedException {
        properties.getSearch().setGlossaryRefreshSeconds(1);
        FailingRepository repository = new FailingRepository(
                List.of(new TermAlias("sperre", "lock", null)), 2);
        QueryExpander expander = new QueryExpander(repository, properties);

        assertThat(expander.expand("Sperre", null)).contains(" lock");
        Thread.sleep(1_200L);

        // The TTL expired and the repository now throws; the previous glossary
        // must stay usable instead of aborting the search.
        assertThat(expander.expand("Sperre", null)).contains(" lock");
        assertThat(repository.calls()).isEqualTo(2);
    }

    @Test
    void initialGlossaryLoadFailureContinuesWithoutAliases() {
        properties.getSearch().setGlossaryRefreshSeconds(0);
        FailingRepository repository = new FailingRepository(
                List.of(new TermAlias("sperre", "lock", null)), 1);
        QueryExpander expander = new QueryExpander(repository, properties);

        // Documented choice: a failed first load degrades to no aliases rather
        // than aborting searches; the repository is retried on the next query.
        assertThat(expander.expand("Sperre", null)).isEqualTo("Sperre");
        assertThat(repository.calls()).isEqualTo(1);
    }

    private static long occurrences(String text, String needle) {
        return Pattern.compile(Pattern.quote(needle)).matcher(text).results().count();
    }

    private QueryExpander expander(List<TermAlias> aliases) {
        return new QueryExpander(new CountingRepository(aliases), properties);
    }

    /** Counting, optionally slow repository: no DB, no Spring. */
    private static final class CountingRepository implements TermAliasRepository {

        private final List<TermAlias> aliases;
        private final long delayMillis;
        private final AtomicInteger calls = new AtomicInteger();

        CountingRepository(List<TermAlias> aliases) {
            this(aliases, 0L);
        }

        CountingRepository(List<TermAlias> aliases, long delayMillis) {
            this.aliases = aliases;
            this.delayMillis = delayMillis;
        }

        @Override
        public List<TermAlias> findAll() {
            calls.incrementAndGet();
            if (delayMillis > 0L) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return aliases;
        }

        int calls() {
            return calls.get();
        }
    }

    /** Repository whose {@code findAll} fails starting at {@code failFromCall}. */
    private static final class FailingRepository implements TermAliasRepository {

        private final List<TermAlias> aliases;
        private final int failFromCall;
        private final AtomicInteger calls = new AtomicInteger();

        FailingRepository(List<TermAlias> aliases, int failFromCall) {
            this.aliases = aliases;
            this.failFromCall = failFromCall;
        }

        @Override
        public List<TermAlias> findAll() {
            int call = calls.incrementAndGet();
            if (call >= failFromCall) {
                throw new IllegalStateException("database unavailable");
            }
            return aliases;
        }

        int calls() {
            return calls.get();
        }
    }

    @Test
    void evidenceExpansionIncludesProductScopedAliasesWithoutScoping() {
        QueryExpander expander = expander(List.of(
                new TermAlias("sortierbereich", "sort heap", "db2"),
                new TermAlias("integrationstest", "integration test", "spring-boot")));

        assertThat(expander.expandForEvidence("Wie erhöhe ich den Speicher für den Sortierbereich?"))
                .contains("sort heap");
        assertThat(expander.expandForEvidence("Wie schreibe ich einen Integrationstest?"))
                .contains("integration test");
        // The normal retrieval expansion still respects the product gate.
        assertThat(expander.expand("Wie erhöhe ich den Speicher für den Sortierbereich?", null))
                .doesNotContain("sort heap");
    }

    @Test
    void matchesGermanInflectionAndCompoundsFromExistingAliases() {
        QueryExpander expander = expander(List.of(
                new TermAlias("eingebetteter server", "embedded server", "spring-boot"),
                new TermAlias("kopiere", "move", "cobol"),
                new TermAlias("datenbank", "database", null),
                new TermAlias("verbindung", "connection", null),
                new TermAlias("lesen", "read", null)));

        assertThat(expander.expand(
                "Wie ändere ich den Port des eingebetteten Servers?", "spring-boot"))
                .contains("embedded server");
        assertThat(expander.expand("Wie kopierte ich das Element?", "cobol"))
                .contains(" move");
        assertThat(expander.expand("Wie lese ich die Datei?", null))
                .contains(" read");
        assertThat(expander.expand("Wie konfiguriere ich eine Datenbankverbindung?", null))
                .contains(" database", " connection");
        assertThat(expander.expandForEvidence("Wie schreibe ich einen Integrationstest?"))
                .doesNotContain("integration test");
    }

    @Test
    void morphologyDoesNotTurnEnglishQueriesIntoGermanAliasMatches() {
        QueryExpander expander = expander(List.of(
                new TermAlias("tabelle", "table", null)));

        assertThat(expander.expand("Tabellenspalte", null)).isEqualTo("Tabellenspalte");
        assertThat(expander.expand("How does a database connection work?", null))
                .isEqualTo("How does a database connection work?");
    }
}
