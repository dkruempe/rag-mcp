package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.SearchHit;
import org.junit.jupiter.api.Test;

/**
 * End-to-end registration of the {@code hlasm} product: query scoping,
 * answerability, the filter dropdown and the product-scoped glossary seeds all
 * have to agree, otherwise an HLASM question is either mis-scoped or silently
 * loses its German query expansion.
 */
class HlasmProductOnboardingTest {

    private static final Pattern ALIAS_SELECT = Pattern.compile(
            "SELECT '([^']+)', '([^']+)', (?:CAST\\(NULL AS VARCHAR\\(64\\)\\)|'([^']+)')");

    @Test
    void hlasmIsAProductScopeButGenericAssemblerTalkIsNot() {
        assertThat(ProductScope.detectProducts("HLASM USING DSECT")).containsExactly("hlasm");
        assertThat(ProductScope.detectProducts("high level assembler macro"))
                .containsExactly("hlasm");
        assertThat(ProductScope.detectProducts("assembler services OPEN macro")).isEmpty();
    }

    @Test
    void hlasmGetsTheUppercaseKeywordException() {
        assertThat(Answerability.technicalTokens("HLASM USING WITH", "hlasm")).contains("WITH");
        assertThat(Answerability.technicalTokens("HLASM USING WITH", null)).isEmpty();
    }

    @Test
    void shortHlasmOpcodesAndOperandsCountAsTechnicalTokens() {
        assertThat(Answerability.technicalTokens("DC X", "hlasm"))
                .containsExactlyInAnyOrder("DC", "X");
        assertThat(Answerability.technicalTokens("L R1", "hlasm"))
                .containsExactlyInAnyOrder("L", "R1");

        // Negative control: lowercase prose tokens stay below the ordinary
        // minimum and never become technical requirements.
        assertThat(Answerability.technicalTokens("dc x", "hlasm")).isEmpty();
        assertThat(Answerability.technicalTokens("How do I do it", "hlasm")).isEmpty();
        // Short tokens remain unknown for the other IBM products.
        assertThat(Answerability.technicalTokens("DC X", "cobol")).isEmpty();
        assertThat(Answerability.technicalTokens("DC X", null)).isEmpty();
    }

    @Test
    void dcXQuestionIsAnswerableForHlasm() {
        SearchHit hit = new SearchHit(1L, 1L, "HLASM Language Reference",
                "https://example.test/dc", "hlasm", "1.6", "IBM_DOCS", "IBM_COPYRIGHT", "en",
                "DC - Define Constant", 0.9,
                "DC X defines a constant of type X; the operand X selects the hexadecimal type.",
                1, 2, null, null, 1, 1, "prose", 0, 1.0, 1.0);

        Answerability.Verdict verdict = new Answerability().evaluate(
                "DC X", List.of(hit), null, null, "hlasm");

        assertThat(verdict.answerable()).isTrue();
        assertThat(verdict.reason()).isEqualTo(Answerability.REASON_CONFIDENT);

        // Lowercase "dc x" carries no technical token, so the gate falls back
        // to ordinary coverage and refuses the same evidence.
        Answerability.Verdict prose = new Answerability().evaluate(
                "dc x", List.of(hit), null, null, "hlasm");
        assertThat(prose.answerable()).isFalse();
        assertThat(prose.reason()).isEqualTo(Answerability.REASON_LOW_COVERAGE);
    }

    @Test
    void hlasmIsOfferedInTheFilterDropdown() {
        SearchFilterOptions options = SearchFilterOptions.defaults();

        assertThat(options.products()).extracting(SearchFilterOptions.FilterOption::value)
                .contains("hlasm");
        assertThat(options.products()).contains(
                new SearchFilterOptions.FilterOption("hlasm", "HLASM"));
    }

    @Test
    void applicationYamlRegistersHlasmWeights() throws IOException {
        String yaml = readResource("application.yml");

        assertThat(yaml).contains("hlasm: 5.0");
        assertThat(yaml).contains("hlasm: 4");
    }

    @Test
    void seedAliasesAreHlasmScopedAndDoNotOverwriteUnscopedRows() throws IOException {
        List<Alias> aliases = readSeedAliases("db/seed-term-alias.sql");

        assertThat(aliases).contains(
                new Alias("assembler", "hlasm", "hlasm"),
                new Alias("makro", "macro", "hlasm"),
                new Alias("befehl", "instruction", "hlasm"),
                new Alias("register", "register", "hlasm"),
                new Alias("speicher", "storage", "hlasm"),
                new Alias("unterprogramm", "subroutine", "hlasm"));

        // The generic word "assembler" has no unscoped row, so the hlasm alias
        // is the only expansion and cannot leak into other products.
        assertThat(aliases).noneMatch(alias -> alias.termDe().equals("assembler")
                && alias.product() == null);

        // Existing unscoped/scoped rows survive untouched.
        assertThat(aliases).contains(
                new Alias("speicher", "memory", null),
                new Alias("unterprogramm", "subprogram", "cobol"));
    }

    /** Minimal row model for the {@code INSERT ... SELECT} seed statements. */
    private record Alias(String termDe, String termEn, String product) {
    }

    private static List<Alias> readSeedAliases(String resource) throws IOException {
        List<Alias> aliases = new ArrayList<>();
        for (String line : readResource(resource).split("\\R")) {
            Matcher matcher = ALIAS_SELECT.matcher(line);
            if (matcher.find()) {
                aliases.add(new Alias(matcher.group(1), matcher.group(2), matcher.group(3)));
            }
        }
        return aliases;
    }

    private static String readResource(String name) throws IOException {
        try (InputStream stream = HlasmProductOnboardingTest.class.getClassLoader()
                .getResourceAsStream(name)) {
            assertThat(stream).as("classpath resource %s", name).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
