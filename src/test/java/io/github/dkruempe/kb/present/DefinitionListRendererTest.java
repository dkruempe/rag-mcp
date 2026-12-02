package io.github.dkruempe.kb.present;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DefinitionListRendererTest {

    @Test
    void groupsTermWithFollowingProseParagraphs() {
        String html = "<p class=\"prose\"><strong><em>identifier-1</em></strong> "
                + "Must name an elementary numeric item.</p>\n"
                + "<p class=\"prose\">Can name an elementary floating-point data item.</p>\n"
                + "<p class=\"prose\"><strong><em>arithmetic-expression</em></strong> "
                + "Can be any arithmetic expression.</p>\n"
                + "<p class=\"prose\">When the COMPUTE statement is executed, ...</p>\n"
                + "<p class=\"prose\">For a discussion, see page 296.</p>\n";

        String enhanced = DefinitionListRenderer.enhance(html);

        assertThat(enhanced).contains("<dl class=\"definition-list\">");
        assertThat(enhanced).contains("<dt>identifier-1</dt>");
        assertThat(enhanced).contains("<dt>arithmetic-expression</dt>");
        assertThat(enhanced).contains(
                "<dd>Must name an elementary numeric item.</dd>");
        assertThat(enhanced).contains(
                "<dd>Can name an elementary floating-point data item.</dd>");
        assertThat(enhanced).contains(
                "<p class=\"prose\">For a discussion, see page 296.</p>");
        assertThat(enhanced).doesNotContain("<dd>For a discussion");
        assertThat(enhanced).doesNotStartWith("<dd>");
    }

    @Test
    void leavesALoneTermParagraphAlone() {
        String html = "<p class=\"prose\"><strong><em>identifier-1</em></strong> "
                + "Must name an item.</p>\n<h2>Next</h2>\n";

        assertThat(DefinitionListRenderer.enhance(html)).isEqualTo(html);
    }
}
