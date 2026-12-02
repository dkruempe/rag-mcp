package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;

class DocumentAuthorityTest {

    private static final String COBOL_REFERENCE =
            "Enterprise COBOL for z/OS 6.4 Language Reference";
    private static final String COBOL_GUIDE =
            "Enterprise COBOL for z/OS 6.4 Programming Guide";
    private static final String REDBOOK = "IBM z/OS Documentation Update Redbook";
    private static final String UNKNOWN = "Db2 12 for z/OS: Codes";

    @Test
    void mapsTitlesToAuthorityLevels() {
        assertThat(DocumentAuthority.level(COBOL_REFERENCE)).isEqualTo(1.0);
        assertThat(DocumentAuthority.level(COBOL_GUIDE)).isEqualTo(0.8);
        assertThat(DocumentAuthority.level(REDBOOK)).isEqualTo(0.6);
        assertThat(DocumentAuthority.level(UNKNOWN)).isEqualTo(0.7);
        assertThat(DocumentAuthority.level(null)).isEqualTo(0.7);
        assertThat(DocumentAuthority.level("  ")).isEqualTo(0.7);
    }

    @Test
    void referenceWinsOverGuideInACombinedTitle() {
        assertThat(DocumentAuthority.level("Language Reference Guide")).isEqualTo(1.0);
        assertThat(DocumentAuthority.level("PROGRAMMING GUIDE")).isEqualTo(0.8);
        assertThat(DocumentAuthority.level("REDBOOKS")).isEqualTo(0.6);
    }

    @Test
    void wordBoundariesKeepLookalikesNeutral() {
        assertThat(DocumentAuthority.level("Spring Boot Preferences")).isEqualTo(0.7);
        assertThat(DocumentAuthority.level("Guidebook")).isEqualTo(0.7);
    }

    @Test
    void boostZeroIsExactlyNeutral() {
        for (double level : new double[] {1.0, 0.8, 0.7, 0.6, -5.0, Double.NaN}) {
            assertThat(DocumentAuthority.multiplier(level, 0.0)).isEqualTo(1.0);
        }
        assertThat(new KbProperties().getSearch().getDocAuthorityBoost()).isZero();
    }

    @Test
    void positiveBoostOrdersReferenceAboveGuideAboveRedbook() {
        double boost = 1.0;
        double reference = DocumentAuthority.multiplier(
                DocumentAuthority.level(COBOL_REFERENCE), boost);
        double guide = DocumentAuthority.multiplier(
                DocumentAuthority.level(COBOL_GUIDE), boost);
        double redbook = DocumentAuthority.multiplier(
                DocumentAuthority.level(REDBOOK), boost);

        assertThat(reference).isEqualTo(1.3);
        assertThat(guide).isEqualTo(1.1);
        assertThat(redbook).isEqualTo(0.9);
        assertThat(reference).isGreaterThan(guide);
        assertThat(guide).isGreaterThan(redbook);
        assertThat(DocumentAuthority.multiplier(0.7, boost)).isEqualTo(1.0);
    }

    @Test
    void nonPositiveOrNonFiniteInputsStayNeutral() {
        assertThat(DocumentAuthority.multiplier(1.0, -1.0)).isEqualTo(1.0);
        assertThat(DocumentAuthority.multiplier(1.0, Double.NaN)).isEqualTo(1.0);
        assertThat(DocumentAuthority.multiplier(1.0, Double.POSITIVE_INFINITY)).isEqualTo(1.0);
        assertThat(DocumentAuthority.multiplier(Double.NaN, 1.0)).isEqualTo(1.0);
        // A multiplier that would turn non-positive is clamped instead of
        // flipping the score sign.
        assertThat(DocumentAuthority.multiplier(0.6, 100.0)).isEqualTo(1.0);
    }
}
