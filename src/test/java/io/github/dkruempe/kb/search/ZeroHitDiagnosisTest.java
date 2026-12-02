package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ZeroHitDiagnosisTest {

    @Test
    void reportsEmptyIndexWhenNoDocumentsExist() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(0, request("lock table", null, "hybrid"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.EMPTY_INDEX);
        assertThat(diagnosis.suggestions()).containsExactly(
                "Ingest documents before searching (run batch mode for a source).");
    }

    @Test
    void reportsFilterMismatchWhenAFilterIsSet() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(
                10, request("lock table", "ibm_internal", "keyword"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.FILTER_MISMATCH);
        assertThat(diagnosis.suggestions())
                .contains("Remove the product, lang or license_tag filter and search again.")
                .doesNotContain("Retry with mode=keyword to force exact BM25 matching.");
    }

    @Test
    void suggestsTheProductTheQuestionNames() {
        assertThat(ZeroHitDiagnosis.suggestedProduct("How do I pass a COMMAREA with EXEC CICS LINK?"))
                .isEqualTo("cics");
        assertThat(ZeroHitDiagnosis.suggestedProduct("Wie funktioniert die chunk-orientierte "
                + "Verarbeitung in Spring Batch?")).isEqualTo("spring-batch");
        assertThat(ZeroHitDiagnosis.suggestedProduct("What does spring.main.lazy-initialization do?"))
                .isEqualTo("spring-boot");
        assertThat(ZeroHitDiagnosis.suggestedProduct("How do I lock a table explicitly?")).isNull();

        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(10,
                request("How do I pass a COMMAREA with EXEC CICS LINK?", null, "hybrid"));
        assertThat(diagnosis.suggestions())
                .contains("Add product=cics to scope the search to the product the question names.");
    }

    @Test
    void hintsAtTheEnglishCorpusForGermanQuestions() {
        assertThat(ZeroHitDiagnosis.looksGerman("Wie konfiguriere ich die Rotation von Logdateien?"))
                .isTrue();
        assertThat(ZeroHitDiagnosis.looksGerman("How do I rotate log files?")).isFalse();

        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(10,
                request("Wie funktionieren Platzhalter in Konfigurationswerten?", null, "hybrid"));
        assertThat(diagnosis.suggestions())
                .contains("The indexed manuals are English; query with the English technical term "
                        + "(for example \"placeholder\" instead of \"Platzhalter\").");
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("germanDetectionCases")
    void detectsGermanFromFunctionWordsUmlautsAndNouns(String query, boolean german) {
        assertThat(ZeroHitDiagnosis.looksGerman(query)).as(query).isEqualTo(german);
    }

    static Stream<Arguments> germanDetectionCases() {
        return Stream.of(
                // Function word, the original signal.
                Arguments.of("Wie sperre ich eine Tabelle?", true),
                // Umlaut anywhere in the query, no function word needed.
                Arguments.of("Prüfsumme vergleichen", true),
                // ß is German-only, and "großspeicher" is not a listed noun
                // (the noun matcher would not match inside the compound).
                Arguments.of("Großspeicher anlegen", true),
                // Noun-only German: no article, no verb, no umlaut.
                Arguments.of("Datenbank Sperre Zeitüberschreitung", true),
                // Mixed German noun plus English loan word.
                Arguments.of("Datenbank deadlock", true),
                // The same technical topic in English stays English.
                Arguments.of("database lock timeout", false),
                Arguments.of("How do I rotate log files?", false));
    }

    @Test
    void hintAppliesToNounOnlyGermanQuestions() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(10,
                request("Datenbank Sperre Zeitüberschreitung", null, "hybrid"));

        assertThat(diagnosis.suggestions())
                .contains("The indexed manuals are English; query with the English technical term "
                        + "(for example \"placeholder\" instead of \"Platzhalter\").");
    }

    @Test
    void reportsTooSpecificQueryAndSuggestsKeywordProductAndShortening() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.diagnose(10, request("lock table", null, "hybrid"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.QUERY_TOO_SPECIFIC);
        assertThat(diagnosis.suggestions())
                .contains("Retry with mode=keyword to force exact BM25 matching.",
                        "Add a product name such as db2, cics, cobol, zos or spring-boot.",
                        "Shorten the query to the essential terms or use one exact identifier "
                                + "such as SQLCODE -803.");
    }

    @Test
    void diagnosisIsDeterministic() {
        SearchRequest request = request("very specific phrase", null, "hybrid");

        assertThat(ZeroHitDiagnosis.diagnose(10, request))
                .isEqualTo(ZeroHitDiagnosis.diagnose(10, request));
    }

    @Test
    void unknownProductListsTheKnownProducts() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.unknownProduct(
                "springboot", List.of("db2", "spring-boot"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.UNKNOWN_PRODUCT);
        assertThat(diagnosis.suggestions()).containsExactly(
                "Unknown product \"springboot\". Known products: db2, spring-boot.");
    }

    @Test
    void unknownVersionNamesTheVersionsThatExistForTheProduct() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.unknownVersion(
                "9.9", "db2", List.of("11.5", "12"));

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.UNKNOWN_VERSION);
        assertThat(diagnosis.suggestions()).containsExactly(
                "Version \"9.9\" is not indexed for db2; available versions: 11.5, 12. "
                        + "Try without version.");
    }

    @Test
    void unknownVersionWithoutIndexedVersionsStillSuggestsDroppingTheFilter() {
        ZeroHitDiagnosis diagnosis = ZeroHitDiagnosis.unknownVersion("9.9", "cics", List.of());

        assertThat(diagnosis.reason()).isEqualTo(ZeroHitDiagnosis.UNKNOWN_VERSION);
        assertThat(diagnosis.suggestions()).containsExactly(
                "Version \"9.9\" is not indexed for cics; no versions are indexed for this "
                        + "product. Try without version.");
    }

    @Test
    void offsetExhaustionHasExactlyOneActionableSuggestion() {
        assertThat(ZeroHitDiagnosis.offsetExhaustedSuggestions())
                .containsExactly("Offset is past the last hit; start at offset 0 or lower the offset.");
    }

    @Test
    void putsAUniqueCorrectionFirstInTheSuggestions() {
        SearchRequest request = request("savepiont", null, "keyword");

        assertThat(ZeroHitDiagnosis.suggestionsFor(request, "savepoint").get(0))
                .isEqualTo("Did you mean \"savepoint\"?");
        assertThat(ZeroHitDiagnosis.diagnose(10, request, "savepoint").suggestions().get(0))
                .isEqualTo("Did you mean \"savepoint\"?");
    }

    @Test
    void blankCorrectionLeavesTheSuggestionsUnchanged() {
        SearchRequest request = request("lock table", null, "keyword");

        assertThat(ZeroHitDiagnosis.suggestionsFor(request, " "))
                .isEqualTo(ZeroHitDiagnosis.suggestionsFor(request));
    }

    @Test
    void filterRemovalIsOnlySuggestedForARealZeroHitFilterMismatch() {
        SearchRequest scoped = scopedRequest("How do I lock a table?", "db2-luw", "hybrid");

        assertThat(ZeroHitDiagnosis.suggestionsFor(scoped, Answerability.REASON_LOW_COVERAGE,
                List.of(hit(1L, "db2-luw"))))
                .noneMatch(suggestion -> suggestion.toLowerCase(java.util.Locale.ROOT)
                        .contains("remove the product"))
                .contains("Retry with mode=keyword to force exact BM25 matching.",
                        "Shorten the query to the essential terms or use one exact identifier "
                                + "such as SQLCODE -803.");

        assertThat(ZeroHitDiagnosis.suggestionsFor(scoped, ZeroHitDiagnosis.FILTER_MISMATCH,
                List.of()))
                .contains("Remove the product, lang or license_tag filter and search again.");
    }

    @Test
    void productMismatchNamesTheConcreteProductDifference() {
        SearchRequest scoped = scopedRequest("How do I lock a table in Db2?", "db2-luw", "hybrid");

        List<String> suggestions = ZeroHitDiagnosis.suggestionsFor(scoped,
                Answerability.REASON_PRODUCT_MISMATCH, List.of(hit(1L, "cics")));

        assertThat(suggestions)
                .anySatisfy(suggestion -> assertThat(suggestion)
                        .contains("cics", "db2-luw"))
                .noneMatch(suggestion -> suggestion.toLowerCase(java.util.Locale.ROOT)
                        .contains("remove the product, lang or license_tag filter"));
    }

    @Test
    void productMismatchFallsBackToTheProductTheQuestionNames() {
        SearchRequest scoped = scopedRequest("How do I lock a table in Db2?", null, "hybrid");

        assertThat(ZeroHitDiagnosis.suggestionsFor(scoped,
                Answerability.REASON_PRODUCT_MISMATCH, List.of(hit(1L, "cics"))))
                .anySatisfy(suggestion -> assertThat(suggestion).contains("cics", "db2"));
    }

    @Test
    void identifierAbsentKeepsIdentifierAndModeAdviceWithoutFilterRemoval() {
        SearchRequest scoped = scopedRequest("What does SQLCODE -9999 mean?", "db2-luw",
                "hybrid");

        List<String> suggestions = ZeroHitDiagnosis.suggestionsFor(scoped,
                Answerability.REASON_IDENTIFIER_ABSENT, List.of(hit(1L, "db2-luw")));

        assertThat(suggestions)
                .contains("Retry with mode=keyword to force exact BM25 matching.",
                        "Shorten the query to the essential terms or use one exact identifier "
                                + "such as SQLCODE -803.")
                .noneMatch(suggestion -> suggestion.toLowerCase(java.util.Locale.ROOT)
                        .contains("remove the product"));
    }

    private static SearchRequest request(String query, String licenseTag, String mode) {
        return new SearchRequest(query, 5, mode, null, null, licenseTag, 200);
    }

    private static SearchRequest scopedRequest(String query, String product, String mode) {
        return new SearchRequest(query, 5, mode, product, null, null, 200);
    }

    private static SearchHit hit(long chunkId, String product) {
        return new SearchHit(chunkId, chunkId * 10, "Title", "https://example.test/" + chunkId,
                product, "12", "IBM_DOCS", "IBM_INTERNAL", "en", "Db2 > SQL", 0.5,
                "LOCK TABLE acquires a lock.", 1, 20);
    }
}
