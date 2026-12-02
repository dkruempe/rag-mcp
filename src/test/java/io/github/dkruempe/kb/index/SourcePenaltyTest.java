package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SourcePenaltyTest {

    @Test
    void detectsAntoraNavigationPages() {
        assertThat(SourcePenalty.isNavigation(
                "https://example.test/how-to/pages/index.adoc")).isTrue();
        assertThat(SourcePenalty.isNavigation(
                "https://example.test/reference/pages/index.html")).isTrue();
        assertThat(SourcePenalty.isNavigation(
                "https://example.test/how-to/pages/application.adoc")).isFalse();
        assertThat(SourcePenalty.isNavigation(null)).isFalse();
    }

    @Test
    void detectsTheApplicationPropertiesAppendix() {
        assertThat(SourcePenalty.isAppendix(
                "file:///data/spring-boot-appendix/application-properties.html",
                "Common Application Properties")).isTrue();
        assertThat(SourcePenalty.isAppendix("https://example.test/x.adoc",
                "Common Application Properties")).isTrue();
        assertThat(SourcePenalty.isAppendix("https://example.test/x.adoc",
                "Logging")).isFalse();
    }

    @Test
    void disabledPenaltiesAreExactlyNeutral() {
        assertThat(SourcePenalty.factor("https://example.test/index.adoc", "Index", 0.0, 0.0))
                .isEqualTo(1.0);
    }

    @Test
    void appliesTheAppendixPenalty() {
        assertThat(SourcePenalty.factor(
                "file:///data/spring-boot-appendix/application-properties.html",
                "Common Application Properties", 0.5, 0.5)).isEqualTo(0.5);
    }

    @Test
    void appliesTheNavigationPenalty() {
        assertThat(SourcePenalty.factor("https://example.test/index.adoc", "Index", 0.5, 0.5))
                .isEqualTo(0.5);
    }

    @Test
    void leavesContentPagesUntouched() {
        assertThat(SourcePenalty.factor("https://example.test/application.adoc", "App", 0.5, 0.5))
                .isEqualTo(1.0);
    }
}
