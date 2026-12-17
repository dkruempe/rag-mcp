package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.index.IdentifierExtractor;
import io.github.dkruempe.kb.index.SearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The gate must be explainable from the query and the returned passages alone:
 * no index, no scores, no per-query special cases.
 */
class AnswerabilityTest {

    private static final Answerability GATE = new Answerability();

    /** A Db2-style passage: on-topic for the corpus, off-topic for all probes. */
    private static final List<SearchHit> NOISY_HITS = List.of(
            hit(1L, "Db2 for z/OS Administration Guide",
                    "Db2 > Utilities > COPY",
                    "The COPY utility copies data from a table space or index space into a "
                            + "sequential data set. COPY FULL YES makes a full image copy."),
            hit(2L, "Db2 for z/OS Administration Guide",
                    "Db2 > Utilities > REORG",
                    "REORG rebuilds the index and removes accumulated free space from the table "
                            + "space. The utility reports the number of unloaded rows."),
            hit(3L, "CICS Transaction Server Messages",
                    "CICS > Messages > DFHAC",
                    "DFHAC2206 explains that a transaction abended and was rolled back. The "
                            + "message includes the transaction identifier and the abend code."),
            hit(4L, "Spring Batch Reference",
                    "Spring Batch > Chunk-oriented Processing",
                    "A step reads items, processes them and writes them in committed chunks; a "
                            + "failing item rolls back the current chunk."),
            hit(5L, "Db2 for z/OS SQL Reference",
                    "Db2 > SQL > LOCK TABLE",
                    "The LOCK TABLE statement acquires a lock on the named table and keeps it "
                            + "until the transaction ends or the lock is released."));

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void computesTheVerdictFromCoverageAndIdentifiers(String name, String query,
            List<SearchHit> hits, boolean answerable, String reason, double minConfidence,
            double maxConfidence) {
        Answerability.Verdict verdict = GATE.evaluate(query, hits);

        assertThat(verdict.answerable()).as(name).isEqualTo(answerable);
        assertThat(verdict.reason()).as(name).isEqualTo(reason);
        assertThat(verdict.confidence()).as(name).isBetween(minConfidence, maxConfidence);
    }

    @Test
    void mixedGateReusesAnAlreadyComputedBaseVerdict() {
        String query = "How do I issue EXEC CICS COMMIT?";

        Answerability.Verdict base = GATE.evaluate(query, NOISY_HITS);

        assertThat(GATE.evaluateMixed(query, NOISY_HITS, null, null, base))
                .isEqualTo(GATE.evaluateMixed(query, NOISY_HITS, null, null));
    }

    static Stream<Arguments> cases() {
        List<SearchHit> sqlcodeHit = List.of(hit(11L, "Db2 Codes",
                "Db2 > SQL codes > -803",
                "SQLCODE -803 means that an INSERT or UPDATE tried to create a duplicate key "
                        + "value in a unique index."));
        List<SearchHit> springHit = List.of(hit(12L, "Spring Boot Reference",
                "Spring Boot > Externalized Configuration",
                "Set server.port in application.properties. Spring Boot applies the configured "
                        + "HTTP port when the embedded server starts."));

        return Stream.of(
                // Exact identifier in the top hit wins even with little prose overlap.
                Arguments.of("identifier query anchored", "SQLCODE -803", sqlcodeHit,
                        true, Answerability.REASON_IDENTIFIER_MATCH, 0.9, 1.0),
                // German question, English hit: the loan words and the dotted key carry it.
                Arguments.of("german question english hit",
                        "Wie setze ich server.port in Spring Boot?", springHit,
                        true, Answerability.REASON_CONFIDENT, 0.55, 1.0),
                // Off-corpus question against corpus passages: hits exist, none is evidence.
                Arguments.of("pure noise",
                        "How do I configure TLS termination for a Kubernetes ingress?",
                        NOISY_HITS, false, Answerability.REASON_LOW_COVERAGE, 0.0, 0.54),
                Arguments.of("empty hits", "SQLCODE -803", List.of(),
                        false, Answerability.REASON_NO_MATCH, 0.0, 0.0),
                // A dotted key is matched whole and as its parts.
                Arguments.of("dotted identifier normalized", "server.port",
                        List.of(hit(13L, "Spring Boot Reference",
                                "Spring Boot > Externalized Configuration",
                                "The port is configured with the server.port property.")),
                        true, Answerability.REASON_CONFIDENT, 0.9, 1.0));
    }


    @Test
    void sqlStatementMadeOfSyntaxWordsIsTooGeneric() {
        // The audit case: "SELECT * FROM table" appears in every SQL manual, so
        // term coverage is 1.0 even though the question names no topic. The old
        // verdict reported "no reliable answer" with "confidence 100 %".
        List<SearchHit> hits = List.of(hit(1L, "PostgreSQL 19: SELECT",
                "PostgreSQL > SQL Commands > SELECT",
                "SELECT retrieves rows from a table. The FROM clause names the table."));

        Answerability.Verdict verdict = GATE.evaluate("SELECT * FROM table", hits);

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_TOO_GENERIC);
        assertThat(verdict.confidence()).isZero();
        assertThat(Answerability.isGenericQuery("SELECT * FROM table")).isTrue();
        assertThat(Answerability.isGenericQuery("How do I select a row from a Db2 table?")).isFalse();
    }

    @Test
    void germanQuestionWithTheCorrectEnglishPassageIsAnswerable() {
        // The second audit case: the expansion used to keep the German verb
        // ("starte") next to English evidence, depressing coverage below the
        // German threshold even though the top hit is the right command.
        List<SearchHit> hits = List.of(hit(1L, "IBM Db2 V11.5: Command Reference",
                "Db2 > Chapter 7. System commands > db2start - Start Db2",
                "The db2start command launches the Db2 database product installation and "
                        + "starts the subsystem."));

        Answerability.Verdict verdict = GATE.evaluate(
                "start DB2 subsystem", hits, null, null, Answerability.DEFAULT_THRESHOLD_GERMAN);

        assertThat(verdict.answerable()).isTrue();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_CONFIDENT);
        assertThat(verdict.confidence()).isGreaterThanOrEqualTo(
                Answerability.DEFAULT_THRESHOLD_GERMAN);
    }

    @Test
    void emptyHitsYieldNoMatchWithoutTokenWork() {
        Answerability.Verdict verdict = GATE.evaluate("", List.of());

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.confidence()).isZero();
        assertThat(verdict.coverageTop1()).isZero();
        assertThat(verdict.coverageTop5()).isZero();
        assertThat(verdict.identifierAnchored()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_NO_MATCH);
    }

    @Test
    void identifierAnchoringOnlyUsesTheTopHit() {
        List<SearchHit> hits = List.of(
                hit(21L, "Release notes", "News > Releases", "A release note without the code."),
                hit(22L, "Db2 Codes", "Db2 > SQL codes > -803",
                        "SQLCODE -803 means duplicate key."));

        Answerability.Verdict verdict = GATE.evaluate("SQLCODE -803", hits);

        assertThat(verdict.identifierAnchored()).isFalse();
        assertThat(verdict.reason()).isNotEqualTo(Answerability.REASON_IDENTIFIER_MATCH);
    }

    @Test
    void germanQuestionsUseTheCrossLingualThreshold() {
        // English evidence, German question: 0.5 confidence is below the English
        // threshold but above the German one.
        List<SearchHit> hits = List.of(hit(31L, "Logging",
                "Spring Boot > Logging > Configure Logback for logging",
                "You can configure log rotation in Logback, rotation settings are applied"));

        assertThat(new Answerability().evaluate("Wie konfiguriere ich die Rotation von "
                + "Logdateien mit Logback?", hits).answerable()).isTrue();

        List<SearchHit> noise = List.of(hit(32L, "Introduction to z/OS",
                "z/OS > Jobs", "The initiator selects jobs from the input queue"));
        assertThat(new Answerability().evaluate("Wie funktioniert State-Locking in Terraform "
                + "mit S3?", noise).answerable()).isFalse();
    }

    @Test
    void nounOnlyGermanQuestionUsesTheGermanThresholdOnExpandedEvidence() {
        // The question has no function word at all ("Datenbank Sperre
        // Zeitüberschreitung"); only the noun list marks it as German.
        // SearchService scores the glossary-expanded form, so the English
        // evidence covers three of six content tokens: confidence 0.5.
        String question = "Datenbank Sperre Zeitüberschreitung";
        String expanded = question + " timeout database lock";
        List<SearchHit> hits = List.of(hit(33L, "Db2 for z/OS SQL Reference",
                "Db2 > SQL > LOCK TABLE",
                "The database manager holds a lock on the table until the lock timeout "
                        + "expires; a longer wait raises SQLCODE -911."));

        assertThat(ZeroHitDiagnosis.looksGerman(question)).isTrue();

        Answerability.Verdict german = GATE.evaluate(expanded, hits);
        Answerability.Verdict englishThreshold = GATE.evaluate(expanded, hits, null, null,
                Answerability.DEFAULT_THRESHOLD);

        assertThat(german.confidence()).isCloseTo(0.5,
                org.assertj.core.data.Offset.offset(1e-9));
        assertThat(german.confidence())
                .isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD_GERMAN)
                .isLessThan(Answerability.DEFAULT_THRESHOLD);
        assertThat(german.answerable()).isTrue();
        assertThat(german.reason()).isEqualTo(Answerability.REASON_CONFIDENT);
        // Same page, same coverage: only the cross-lingual threshold decides.
        assertThat(englishThreshold.answerable()).isFalse();
        assertThat(englishThreshold.reason()).isEqualTo(Answerability.REASON_LOW_COVERAGE);
    }

    @Test
    void fullTextEvidenceMakesTheVerdictIndependentOfSnippetBudget() {
        SearchHit shortSnippet = hit(30L, "Reactive Web Applications",
                "Spring Boot > Reactive Web Applications",
                "Common reactive web server settings can be configured by using Spring");

        // A 40-token snippet does not show the property name, so the snippet-only
        // verdict is (correctly) cautious.
        assertThat(GATE.evaluate("Spring Boot server.port property",
                List.of(shortSnippet)).answerable()).isFalse();

        String body = "Common server settings include network settings: the listen port for "
                + "incoming HTTP requests is configured with the server.port property in "
                + "application.properties. Spring Boot applies it to the embedded server.";
        Answerability.Verdict verdict = GATE.evaluate("Spring Boot server.port property",
                List.of(shortSnippet), body, body);

        assertThat(verdict.answerable()).isTrue();
        assertThat(verdict.coverageTop1()).isEqualTo(1.0);
    }

    @Test
    void titleAndHeadingEvidenceCountWhenTheBodyAloneDoesNot() {
        String query = "Db2 COPY utility";
        SearchHit hit = hit(38L, "Db2 for z/OS Administration Guide",
                "Db2 > Utilities > COPY",
                "The utility copies data into a data set.");
        String bodyOnly = "The utility copies data into a data set.";
        String withMetadata = "Db2 for z/OS Administration Guide\nDb2 > Utilities > COPY\n"
                + bodyOnly;

        Answerability.Verdict withoutMetadata = GATE.evaluate(query, List.of(hit), bodyOnly,
                bodyOnly);
        Answerability.Verdict withMetadataVerdict = GATE.evaluate(query, List.of(hit),
                withMetadata, withMetadata);

        assertThat(withoutMetadata.coverageTop1()).isLessThan(1.0);
        assertThat(withoutMetadata.answerable()).isFalse();
        assertThat(withMetadataVerdict.coverageTop1()).isEqualTo(1.0);
        assertThat(withMetadataVerdict.answerable()).isTrue();
        assertThat(withMetadataVerdict.confidence())
                .isGreaterThan(withoutMetadata.confidence());
    }

    @Test
    void identifierAnchoringAcceptsTheBareCodeFromACodeCatalogue() {
        // Db2's code catalogue prints "-803", not "SQLCODE -803".
        List<SearchHit> hits = List.of(hit(24L, "Db2 12 for z/OS: Codes",
                "Part 1. SQL codes > Chapter 2. Error (-) SQL codes",
                "-803  AN INSERTED OR UPDATED VALUE IS INVALID BECAUSE THE INDEX "
                        + "CONSTRAINS COLUMNS OF THE TABLE SO NO TWO ROWS CAN CONTAIN "
                        + "DUPLICATE VALUES."));

        Answerability.Verdict verdict = GATE.evaluate("SQLCODE -803 duplicate key", hits);

        assertThat(verdict.identifierAnchored()).isTrue();
        assertThat(verdict.answerable()).isTrue();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_IDENTIFIER_MATCH);
    }

    @Test
    void phraseIdentifiersStillNeedALiteralMatch() {
        List<SearchHit> hits = List.of(hit(25L, "CICS Guide", "CICS > LINK",
                "The LINK command transfers control to another program."));

        assertThat(GATE.evaluate("EXEC CICS XCTL COMMAREA", hits).identifierAnchored()).isFalse();
    }

    @Test
    void identifierAnchoringCollapsesWhitespaceInQueryAndHit() {
        List<SearchHit> hits = List.of(hit(23L, "Db2 Codes", "Db2 > SQL codes",
                "SQLCODE\n   -803\nmeans duplicate key."));

        assertThat(GATE.evaluate("SQLCODE    -803", hits).identifierAnchored()).isTrue();
    }

    @Test
    void contentTokensKeepCompoundIdentifiersAndAddSubTokens() {
        Set<String> tokens = Answerability.contentTokens("server.port and LOGIN#1 batch-job");

        assertThat(tokens).contains("server.port", "server", "port", "batch-job", "batch",
                "login#1", "login");
        assertThat(tokens).doesNotContain("and");
    }

    @Test
    void plainWordsMatchWholeWordsOnly() {
        List<SearchHit> hits = List.of(hit(25L, "Db2 for z/OS SQL Reference", "Db2 > SQL",
                "A statement is prepared, described and executed."));

        // "state" must not match "statement": a substring hit would inflate coverage.
        assertThat(Answerability.contentTokens("state")).containsExactly("state");
        assertThat(GATE.evaluate("state", hits).coverageTop1()).isZero();
        assertThat(GATE.evaluate("statement", hits).coverageTop1()).isEqualTo(1.0);
    }

    @Test
    void shortTokensAndFunctionWordsDoNotProduceAFalseConfidentVerdict() {
        Answerability.Verdict verdict = GATE.evaluate("How do I do that to the", NOISY_HITS);

        assertThat(Answerability.contentTokens("How do I do that to the")).isEmpty();
        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_LOW_COVERAGE);
        assertThat(verdict.confidence()).isZero();
    }

    @Test
    void lockWaitQuestionStaysAnswerableAfterQuestionWordsAreRemoved() {
        // Reported false negative: the question words in "what to do" must not
        // dilute the coverage of the technical terms.
        String query = "table locked lock timeout what to do";
        List<SearchHit> hits = List.of(
                hit(41L, "Db2 for z/OS SQL Reference", "Db2 > SQL > LOCK TABLE",
                        "A lock timeout occurs when a unit of work waits longer than the lock "
                                + "timeout interval for a lock on a table; the statement fails."),
                hit(42L, "Db2 for z/OS Administration Guide", "Db2 > Performance > Locks",
                        "Increase the lock timeout or commit more often to reduce lock waits on "
                                + "a hot table."));

        assertThat(Answerability.contentTokens(query))
                .containsExactlyInAnyOrder("table", "locked", "lock", "timeout")
                .doesNotContain("do", "what", "to");

        Answerability.Verdict verdict = GATE.evaluate(query, hits);

        // Same hits, unchanged listing; only the verdict differs.
        assertThat(hits).hasSize(2);
        assertThat(verdict.answerable()).isTrue();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_CONFIDENT);
        assertThat(verdict.confidence())
                .isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD);
    }

    @Test
    void uppercaseTechnicalKeywordCountsForCobolOnlyWhenTheEvidenceSpellsItInCode() {
        String query = "EVALUATE statement syntax and WHEN clause";
        SearchHit code = hit(51L, "Enterprise COBOL Programming Guide",
                "COBOL > EVALUATE",
                "EVALUATE statement WHEN OTHER performs the default action.");
        SearchHit prose = hit(52L, "Enterprise COBOL Programming Guide",
                "COBOL > EVALUATE",
                "EVALUATE statement when other performs the default action.");

        assertThat(Answerability.contentTokens(query)).doesNotContain("when");

        Answerability.Verdict unscoped = GATE.evaluate(query, List.of(code), null, null);
        Answerability.Verdict scoped = GATE.evaluate(query, List.of(code), null, null, "cobol");
        Answerability.Verdict proseScoped = GATE.evaluate(query, List.of(prose), null, null,
                "cobol");
        Answerability.Verdict otherProduct = GATE.evaluate(query, List.of(code), null, null,
                "spring-boot");

        // 2/4 (0.5) without the technical keyword; 3/5 (0.6) with uppercase WHEN.
        assertThat(unscoped.confidence()).isCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(unscoped.answerable()).isFalse();
        assertThat(scoped.confidence()).isCloseTo(0.6, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(scoped.answerable()).isTrue();
        // Prose "when" stays unmatched but still counts in the denominator, so
        // the scoped COBOL question falls to 2/5; a non-COBOL product ignores it.
        assertThat(proseScoped.confidence()).isCloseTo(0.4,
                org.assertj.core.data.Offset.offset(1e-9));
        assertThat(otherProduct.confidence()).isCloseTo(0.5,
                org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void thresholdIsConfigurable() {
        List<SearchHit> hits = List.of(hit(24L, "Db2 for z/OS Administration Guide",
                "Db2 > Utilities > COPY",
                "The COPY utility copies data from a table space into a data set."));

        // Three of four query terms match: confidence is 0.75, so only a strict
        // threshold rejects the page.
        Answerability.Verdict lenient = new Answerability(0.2)
                .evaluate("COPY utility data reorg", hits);
        Answerability.Verdict strict = new Answerability(1.0)
                .evaluate("COPY utility data reorg", hits);

        assertThat(lenient.confidence()).isCloseTo(0.75, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(strict.confidence()).isCloseTo(0.75, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(lenient.answerable()).isTrue();
        assertThat(strict.answerable()).isFalse();
        assertThat(strict.reason()).isEqualTo(Answerability.REASON_LOW_COVERAGE);
    }

    @Test
    void rejectsThresholdOutsideTheUnitInterval() {
        assertThatThrownBy(() -> new Answerability(-0.1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Answerability(1.1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Answerability(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void coverageUsesTheTopFiveWindowOnly() {
        String query = "COPY utility data set";
        List<SearchHit> hits = List.of(
                hit(31L, "Release notes", "News", "Nothing relevant here."),
                hit(32L, "Release notes", "News", "Nothing relevant here either."),
                hit(33L, "Release notes", "News", "Still nothing."),
                hit(34L, "Release notes", "News", "No formatting remarks."),
                hit(35L, "Release notes", "News", "No rows returned."),
                hit(36L, "Db2 for z/OS Administration Guide", "Db2 > Utilities > COPY",
                        "The COPY utility copies data into a sequential data set."));

        Answerability.Verdict verdict = GATE.evaluate(query, hits);

        assertThat(verdict.coverageTop1()).isZero();
        assertThat(verdict.coverageTop5()).isZero();
        assertThat(verdict.answerable()).isFalse();
    }

    /**
     * All ten off-domain probes from the shared probe list must fail the gate
     * against representative corpus passages. This is a pure metric test: no
     * index, no scores, no live corpus.
     */
    @Test
    void everyOffDomainProbeIsRejectedAgainstNoisyHits() throws Exception {
        List<String> probes = loadProbes();
        assertThat(probes).hasSize(10);

        for (String probe : probes) {
            Answerability.Verdict verdict = GATE.evaluate(probe, NOISY_HITS);
            assertThat(IdentifierExtractor.extractQuery(probe))
                    .as(probe)
                    .isEmpty();
            assertThat(verdict.answerable()).as(probe).isFalse();
            assertThat(verdict.reason()).as(probe).isEqualTo(Answerability.REASON_LOW_COVERAGE);
            assertThat(verdict.coverageTop1()).as(probe).isLessThan(Answerability.DEFAULT_THRESHOLD);
            assertThat(verdict.identifierAnchored()).as(probe).isFalse();
        }
    }

    private static List<String> loadProbes() throws Exception {
        try (InputStream in = AnswerabilityTest.class
                .getResourceAsStream("/eval/off-domain-probes.txt")) {
            assertThat(in).as("/eval/off-domain-probes.txt on the test classpath").isNotNull();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                List<String> probes = new ArrayList<>();
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.strip();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                        continue;
                    }
                    probes.add(trimmed);
                }
                return probes;
            }
        }
    }

    // --- strict: exact technical entities --------------------------------

    @Test
    void strictRejectsADottedKeyThePassageDoesNotSpell() {
        List<SearchHit> hits = List.of(hit(1L, "Spring Boot Reference",
                "Data > SQL Databases",
                "Set spring.jpa.hibernate.ddl-auto to update the schema. "
                        + "The spring.jpa.show-sql flag logs statements."));
        Answerability.Verdict mixed = GATE.evaluateMixed(
                "What does spring.jpa.ddl-auto do?", hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        Answerability.Verdict verdict = GATE.evaluateStrict(
                "What does spring.jpa.ddl-auto do?", hits, null, null, mixed);

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_ENTITY_ABSENT);
    }

    @Test
    void strictAcceptsTheDottedKeyWhenItIsPresent() {
        List<SearchHit> hits = List.of(hit(1L, "Spring Boot Reference",
                "Data > SQL Databases",
                "Set spring.jpa.ddl-auto to update the schema. "
                        + "The spring.jpa.show-sql flag logs statements."));
        Answerability.Verdict mixed = GATE.evaluateMixed(
                "What does spring.jpa.ddl-auto do?", hits, null, null);
        Answerability.Verdict verdict = GATE.evaluateStrict(
                "What does spring.jpa.ddl-auto do?", hits, null, null, mixed);
        assertThat(verdict.answerable()).isTrue();
    }

    @Test
    void strictRejectsADifferentAssignmentValue() {
        List<SearchHit> hits = List.of(hit(1L, "z/OS JCL Reference",
                "JCL > DD statement",
                "JCL DISP=KEEP retains the data set; DISP=PURGE deletes it."));
        Answerability.Verdict mixed = GATE.evaluateMixed(
                "What does JCL DISP=HOLD do?", hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        Answerability.Verdict verdict = GATE.evaluateStrict(
                "What does JCL DISP=HOLD do?", hits, null, null, mixed);

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_ENTITY_ABSENT);
    }

    @Test
    void strictAcceptsACommandAnsweredByItsOptionHeading() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: Developing Applications",
                "Terminal control > RETURN IMMEDIATE",
                "EXEC CICS RETURN ends the task. CICS provides the immediate option on "
                        + "the RETURN command."));
        Answerability.Verdict mixed = GATE.evaluateMixed(
                "What does EXEC CICS RETURN IMMEDIATE do?", hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        Answerability.Verdict verdict = GATE.evaluateStrict(
                "What does EXEC CICS RETURN IMMEDIATE do?", hits, null, null, mixed);
        assertThat(verdict.answerable()).isTrue();
    }

    @Test
    void strictRejectsAnInventedCommandWithARealPrefix() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: Developing Applications",
                "CICS > Commands",
                "EXEC CICS DELETEQ TS removes a queue; it does not affect a file."));
        Answerability.Verdict mixed = GATE.evaluateMixed(
                "How do I use EXEC CICS DELETE FILE?", hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        Answerability.Verdict verdict = GATE.evaluateStrict(
                "How do I use EXEC CICS DELETE FILE?", hits, null, null, mixed);
        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_ENTITY_ABSENT);
    }

    @Test
    void strictRejectsAnOutOfVocabularyTechnicalToken() {
        List<SearchHit> hits = List.of(hit(1L, "Db2 Reference",
                "Db2 > Configuration",
                "This parameter setting controls the value."));
        String query = "What does FOO parameter setting value do?";
        Answerability.Verdict mixed = GATE.evaluateMixed(query, hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        Answerability.Verdict verdict = GATE.evaluateStrict(query, hits, null, null, mixed,
                stats(1000, java.util.Map.of("parameter", 900, "setting", 800,
                        "value", 950, "foo", 0)), true, false);

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_ENTITY_ABSENT);
    }

    @Test
    void strictDoesNotTreatAPlainUnknownWordAsAnEntity() {
        // Hyphenated and plain prose is not a code identifier: the body-term
        // statistic can miss it even when the passage answers the question.
        List<SearchHit> hits = List.of(hit(1L, "Db2 Reference",
                "Db2 > Messages", "Handle errors in the application."));
        String query = "How do I handle foobarbaz errors?";
        Answerability.Verdict mixed = GATE.evaluateMixed(query, hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        Answerability.Verdict verdict = GATE.evaluateStrict(query, hits, null, null, mixed,
                stats(1000, java.util.Map.of("handle", 900, "errors", 900,
                        "foobarbaz", 0)), true, false);
        assertThat(verdict.answerable()).isTrue();
    }

    @Test
    void strictSkipsProperNounsForGermanQuestions() {
        assertThat(AnswerabilitySpecifics.extract("Wie aktiviere ich Helidon?", true))
                .noneMatch(entity -> entity.kind() == AnswerabilitySpecifics.Kind.PROPER);
        assertThat(AnswerabilitySpecifics.extract("How do I activate Helidon?", false))
                .anyMatch(entity -> entity.kind() == AnswerabilitySpecifics.Kind.PROPER
                        && entity.value().equalsIgnoreCase("Helidon"));
    }

    @Test
    void strictRequiresProperNounsInTheCoverageWindowNotOnlyTheWiderHead() {
        List<SearchHit> hits = List.of(hit(1L, "Gradle Build Cache", "Build Cache > Remote",
                "A remote cache shares action outputs between builds."));
        String query = "How does a Bazel remote cache share action outputs?";
        Answerability.Verdict mixed = GATE.evaluateMixed(query, hits, null, null);
        assertThat(mixed.answerable()).isTrue();

        String coverageWindow = "gradle build cache remote cache shares action outputs";
        String widerHead = coverageWindow + "\nbuild support bazel";
        Answerability.Verdict verdict = GATE.evaluateStrict(query, hits, coverageWindow,
                widerHead, coverageWindow, mixed, null, false, false);

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_ENTITY_ABSENT);

        Answerability.Verdict technicalKey = GATE.evaluateStrict(
                "What does spring.jpa.ddl-auto do?", hits, coverageWindow,
                widerHead + "\nset spring.jpa.ddl-auto", coverageWindow, mixed, null,
                false, false);
        assertThat(technicalKey.answerable()).isTrue();
    }

    // --- v2: corpus statistics -------------------------------------------

    private static SearchIndex.TermStats stats(int docCount, java.util.Map<String, Integer> df) {
        return new SearchIndex.TermStats(docCount, df);
    }

    @Test
    void v2RejectsAnIdentifierShapedCommandThatDoesNotExist() {
        // The passage explains SYNCPOINT; CICS has no COMMIT command. Bag of
        // words cannot tell the difference, the contiguous phrase can.
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: RACF Security Guide",
                "CICS > Security",
                "EXEC CICS SYNCPOINT commits the current unit of work."));
        Answerability.Verdict verdict = GATE.evaluateRanked(
                "How do I issue EXEC CICS COMMIT?", hits, null, null,
                stats(1000, java.util.Map.of("exec", 400, "cics", 700, "commit", 60)));
        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_IDENTIFIER_ABSENT);
    }

    @Test
    void v2AcceptsTheCommandWhenTheExactPhraseIsPresent() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: Developing CICS Applications",
                "CICS > Commands",
                "EXEC CICS LINK PROGRAM(SUBPROG) passes control to another program."));
        Answerability.Verdict verdict = GATE.evaluateRanked(
                "How do I use EXEC CICS LINK?", hits, null, null,
                stats(1000, java.util.Map.of("exec", 400, "cics", 700, "link", 300)));
        assertThat(verdict.answerable()).isTrue();
    }

    @Test
    void v2RejectsASpringPropertyThatDoesNotExist() {
        List<SearchHit> hits = List.of(hit(1L, "Spring Boot Reference",
                "Data > SQL Databases",
                "Configure the pool with spring.datasource.hikari.maximum-pool-size."));
        Answerability.Verdict verdict = GATE.evaluateRanked(
                "How do I set spring.datasource.maximumPoolSize?", hits, null, null,
                stats(1000, java.util.Map.of("spring.datasource.maximumpoolsize", 0,
                        "datasource", 300, "pool", 400, "set", 900)));
        assertThat(verdict.answerable()).isFalse();
        // The camel-case property is not extracted as a code identifier, so the
        // rare-token path rejects it rather than the phrase path.
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_LOW_COVERAGE);
    }

    @Test
    void v2WeightsRareTokensAndRejectsPassagesThatOnlyMatchFrequentWords() {
        // "connection" and "pool" occur everywhere; HikariCP does not occur at
        // all. Unweighted coverage would score 2/3 and accept.
        List<SearchHit> hits = List.of(hit(1L, "Db2 V11.5: Performance Tuning",
                "Db2 > Connections",
                "Configure the connection pool sizing for concurrent users."));
        java.util.Map<String, Integer> df = java.util.Map.of(
                "hikaricp", 4, "connection", 900, "pool", 850, "configure", 700);
        Answerability v1 = new Answerability();
        Answerability.Verdict old = v1.evaluate("How do I configure a hikaricp connection pool?",
                hits, null, null);
        Answerability.Verdict verdict = GATE.evaluateRanked(
                "How do I configure a hikaricp connection pool?", hits, null, null,
                stats(1000, df));
        assertThat(old.answerable()).isTrue();
        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.confidence()).isLessThan(old.confidence());
    }

    @Test
    void rankedGateReusesAnAlreadyComputedBaseVerdict() {
        List<SearchHit> hits = List.of(hit(1L, "Db2 V11.5: Performance Tuning",
                "Db2 > Connections",
                "Configure the connection pool sizing for concurrent users."));
        java.util.Map<String, Integer> df = java.util.Map.of(
                "hikaricp", 4, "connection", 900, "pool", 850, "configure", 700);
        String query = "How do I configure a hikaricp connection pool?";

        Answerability.Verdict base = GATE.evaluate(query, hits, null, null);

        assertThat(GATE.evaluateRanked(query, hits, null, null, stats(1000, df), base))
                .isEqualTo(GATE.evaluateRanked(query, hits, null, null, stats(1000, df)));
    }

    @Test
    void mixedRejectsAnIdentifierShapedCommandThatDoesNotExist() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: RACF Security Guide",
                "CICS > Security", "EXEC CICS SYNCPOINT commits the unit of work."));
        Answerability.Verdict verdict = GATE.evaluateMixed(
                "How do I issue EXEC CICS COMMIT?", hits, null, null);
        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_IDENTIFIER_ABSENT);
    }

    @Test
    void mixedAcceptsAnSqlCodeWhoseCatalogRowOmitsTheWordSqlcode() {
        // The code catalog prints the code in a table cell; "SQLCODE" only
        // appears in the chapter heading, which is not part of the chunk.
        List<SearchHit> hits = List.of(hit(1L, "Db2 12 for z/OS: Codes",
                "Part 1. SQL codes > Chapter 2. Error (-) SQL codes",
                "-803 AN INSERTED OR UPDATED VALUE IS INVALID BECAUSE THE INDEX "
                        + "CONSTRAINS COLUMNS OF THE TABLE SO NO TWO ROWS CAN "
                        + "CONTAIN DUPLICATE VALUES."));
        assertThat(GATE.evaluateMixed("SQLCODE -803 duplicate key on INSERT", hits, null, null)
                .answerable()).isTrue();
    }

    @Test
    void mixedAcceptsAProductNameFollowedByKeywords() {
        // "COBOL PERFORM VARYING UNTIL" is not a command phrase. The old rule
        // required it contiguously and rejected a question whose answer was the
        // top hit.
        List<SearchHit> hits = List.of(hit(1L, "Enterprise COBOL Programming Guide",
                "COBOL > Procedure division > PERFORM",
                "The PERFORM statement with VARYING and UNTIL executes a paragraph "
                        + "repeatedly. COBOL rules apply."));
        assertThat(GATE.evaluateMixed("COBOL PERFORM VARYING UNTIL example", hits, null, null)
                .answerable()).isTrue();
    }

    @Test
    void mixedStillRejectsACommandWhoseLastWordIsMissing() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: RACF Security Guide",
                "CICS > Security", "EXEC CICS SYNCPOINT commits the unit of work."));
        assertThat(GATE.evaluateMixed("How do I issue EXEC CICS COMMIT?", hits, null, null)
                .answerable()).isFalse();
    }

    @Test
    void mixedKeepsProseThatV2WouldRejectForAMissingRareToken() {
        // v2 requires a rare query token to be present; mixed falls back to v1
        // coverage for prose, which is what keeps German and COBOL questions.
        List<SearchHit> hits = List.of(hit(1L, "Db2 V11.5: Performance Tuning",
                "Db2 > Connections",
                "Configure the connection pool sizing for concurrent users."));
        java.util.Map<String, Integer> df = java.util.Map.of(
                "hikaricp", 4, "connection", 900, "pool", 850, "configure", 700);
        Answerability.Verdict v2 = GATE.evaluateRanked(
                "How do I configure a hikaricp connection pool?", hits, null, null,
                stats(1000, df));
        Answerability.Verdict mixed = GATE.evaluateMixed(
                "How do I configure a hikaricp connection pool?", hits, null, null);
        assertThat(v2.answerable()).isFalse();
        assertThat(mixed.answerable()).isTrue();
    }

    @Test
    void mixedAcceptsTheCommandWhenTheExactPhraseIsPresent() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: Developing CICS Applications",
                "CICS > Commands",
                "EXEC CICS LINK PROGRAM(SUBPROG) passes control to another program."));
        assertThat(GATE.evaluateMixed("How do I use EXEC CICS LINK?", hits, null, null)
                .answerable()).isTrue();
    }

    @Test
    void v2FallsBackToV1WithoutStatistics() {
        List<SearchHit> hits = List.of(hit(1L, "CICS TS for z/OS: RACF Security Guide",
                "CICS > Security", "EXEC CICS SYNCPOINT commits the unit of work."));
        Answerability.Verdict v1 = GATE.evaluate("How do I issue EXEC CICS COMMIT?", hits,
                null, null);
        Answerability.Verdict v2 = GATE.evaluateRanked("How do I issue EXEC CICS COMMIT?", hits,
                null, null, SearchIndex.TermStats.UNAVAILABLE);
        assertThat(v2.answerable()).isEqualTo(v1.answerable());
        assertThat(v2.confidence()).isEqualTo(v1.confidence());
        assertThat(v2.reason()).isEqualTo(v1.reason());
    }

    private static SearchHit hit(long chunkId, String title, String heading, String snippet) {
        return new SearchHit(chunkId, chunkId * 10, title, "https://example.test/" + chunkId,
                "db2", "12", "IBM_DOCS", "IBM_INTERNAL", "en", heading, 0.5, snippet, 1, 20);
    }

    @Test
    void productMismatchKeepsCoverageButIsNeverAnswerable() {
        Answerability.Verdict active = new Answerability.Verdict(true, 0.8, 0.9, 0.7, true,
                Answerability.REASON_CONFIDENT);

        Answerability.Verdict verdict = Answerability.productMismatch(active);

        assertThat(Answerability.REASON_PRODUCT_MISMATCH).isEqualTo("product_mismatch");
        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.confidence()).isZero();
        assertThat(verdict.coverageTop1()).isEqualTo(0.9);
        assertThat(verdict.coverageTop5()).isEqualTo(0.7);
        assertThat(verdict.identifierAnchored()).isTrue();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
    }

    @Test
    void offsetExhaustionIsNotARelevanceVerdict() {
        Answerability.Verdict verdict = Answerability.offsetExhausted();

        assertThat(verdict.answerable()).isFalse();
        assertThat(verdict.confidence()).isZero();
        assertThat(verdict.identifierAnchored()).isFalse();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_OFFSET_EXHAUSTED);
    }

    @Test
    void hlasmOwnsTheUppercaseKeywordException() {
        assertThat(Answerability.technicalTokens("HLASM USING WITH", "hlasm"))
                .contains("WITH");

        // The same uppercase function word is ordinary English without an
        // HLASM product scope.
        assertThat(Answerability.technicalTokens("HLASM USING WITH", null)).isEmpty();
        assertThat(Answerability.technicalTokens("HLASM USING WITH", "spring-boot")).isEmpty();
    }

    @Test
    void hlasmUsingIsNotMisclassifiedAsACommandEntity() {
        List<AnswerabilitySpecifics.Entity> entities =
                AnswerabilitySpecifics.extract("HLASM USING register base", false);

        assertThat(entities).noneMatch(entity ->
                entity.kind() == AnswerabilitySpecifics.Kind.COMMAND);
        // A real command phrase still becomes an entity: the product allowance
        // must not disable command detection wholesale.
        assertThat(AnswerabilitySpecifics.extract("EXEC CICS DELETE FILE", false))
                .anyMatch(entity -> entity.kind() == AnswerabilitySpecifics.Kind.COMMAND);
    }

    @Test
    void typicalHlasmQuestionStaysAnswerable() {
        List<SearchHit> hits = List.of(hit(41L, "HLASM Language Reference",
                "HLASM > Instruction set > USING",
                "The USING instruction establishes addressability for a base register. "
                        + "A DSECT describes a storage area that is not part of the program."));

        Answerability.Verdict verdict = GATE.evaluate(
                "How do I define a DSECT with the USING instruction?", hits,
                null, null, "hlasm");

        assertThat(verdict.answerable()).isTrue();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }
}
