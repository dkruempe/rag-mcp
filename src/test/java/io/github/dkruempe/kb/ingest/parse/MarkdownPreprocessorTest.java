package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class MarkdownPreprocessorTest {

    private static Stream<Arguments> inlineTags() {
        return Stream.of(
                Arguments.of("{% term Automation %}", "Automation"),
                Arguments.of("{% term \"Automation\" %}", "Automation"),
                Arguments.of("{% my light title=\"Bedroom Light\" %}", "Bedroom Light"),
                Arguments.of("{% my light title='Bedroom Light' %}", "Bedroom Light"),
                Arguments.of("{% icon \"mdi:lightbulb\" %}", ""),
                Arguments.of("{% include integrations/light.md %}", ""),
                Arguments.of("{% unknown_tag foo=1 %}", ""));
    }

    @ParameterizedTest(name = "{0} -> \"{1}\"")
    @MethodSource("inlineTags")
    void replacesInlineLiquidTags(String input, String expected) {
        assertThat(MarkdownPreprocessor.preprocess(input)).isEqualTo(expected);
    }

    @Test
    void keepsRawContentAndJinjaExpressions() {
        String markdown = "{% raw %}{{ states('sensor.temperature') }}{% endraw %}";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("{{ states('sensor.temperature') }}");
    }

    @Test
    void keepsRawBlockContentVerbatim() {
        String markdown = """
                {% raw %}
                {% term hidden %}
                {{ not_a_template }}
                {% endraw %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("{% term hidden %}\n{{ not_a_template }}");
    }

    @Test
    void keepsDoubleBracesOutsideFences() {
        assertThat(MarkdownPreprocessor.preprocess("Value: {{ state }}"))
                .isEqualTo("Value: {{ state }}");
    }

    @Test
    void rendersCalloutAsBlockquoteWithBoldLabel() {
        String markdown = """
                {% important %}
                Back up before you upgrade.
                {% endimportant %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("> **Important:** Back up before you upgrade.");
    }

    @Test
    void keepsMultilineCalloutContent() {
        String markdown = """
                {% note %}
                First line.
                Second line.
                {% endnote %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("> **Note:** First line.\n> Second line.");
    }

    @Test
    void rendersDetailsAsHeadingPlusContent() {
        String markdown = """
                {% details "Advanced options" %}
                Hidden **content**.
                {% enddetails %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("#### Advanced options\n\nHidden **content**.");
    }

    @Test
    void rendersConfigurationAsYamlCodeBlock() {
        String markdown = """
                {% configuration %}
                sensor:
                  name: Temperature
                {% endconfiguration %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("```yaml\nsensor:\n  name: Temperature\n```");
    }

    @Test
    void configurationFenceOutlivesEmbeddedBacktickRuns() {
        String markdown = """
                {% configuration %}
                ```bash
                echo hi
                ```
                {% endconfiguration %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("````yaml\n```bash\necho hi\n```\n````");
    }

    @Test
    void returnsInputUnchangedWithoutLiquidTag() {
        String markdown = "# Title\n\nBody with ```code``` and {{ expr }}.\n\n";

        // Identity, not just equality: no transform, no trailing-blank trim, so
        // unrelated Markdown keeps its bytes and its chunk hash.
        assertThat(MarkdownPreprocessor.preprocess(markdown)).isSameAs(markdown);
    }

    @Test
    void rendersConfigurationBasicAsYamlCodeBlock() {
        String markdown = """
                {% configuration_basic %}
                name: Temperature
                {% endconfiguration_basic %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("```yaml\nname: Temperature\n```");
    }

    @Test
    void keepsJinjaInsideConfigurationContent() {
        String markdown = """
                {% configuration %}
                template: "{{ value }}"
                {% endconfiguration %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("```yaml\ntemplate: \"{{ value }}\"\n```");
    }

    @Test
    void leavesBacktickFencesUntouched() {
        String markdown = """
                ```jinja
                # not a heading
                {% include integrations/light.md %}
                {{ state_attr('light.x', 'brightness') }}
                ```
                # Real heading""";

        String result = MarkdownPreprocessor.preprocess(markdown);

        assertThat(result)
                .contains("# not a heading")
                .contains("{% include integrations/light.md %}")
                .contains("{{ state_attr('light.x', 'brightness') }}")
                .contains("# Real heading");
    }

    @Test
    void leavesTildeFencesUntouched() {
        String markdown = """
                ~~~yaml
                # comment
                {% term ignored %}
                ~~~
                Text {% term kept %}""";

        String result = MarkdownPreprocessor.preprocess(markdown);

        assertThat(result)
                .contains("# comment")
                .contains("{% term ignored %}")
                .contains("Text kept");
    }

    @Test
    void dropsUnclosedBlockTagButKeepsContent() {
        String markdown = "{% note %}\nContent without end tag.";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("Content without end tag.");
    }

    @Test
    void rendersCalloutOnAnIndentedListContinuationAsBlockquote() {
        String markdown = """
                1. Open the panel.
                   {% tip %}
                   Keep this in mind.
                   {% endtip %}
                2. Select save.""";

        String result = MarkdownPreprocessor.preprocess(markdown);

        assertThat(result).doesNotContain("{%");
        assertThat(result)
                .contains("> **Tip:**")
                .contains("Keep this in mind.")
                .contains("1. Open the panel.")
                .contains("2. Select save.");
    }

    @Test
    void keepsFencesNestedInAListItemLiteral() {
        String markdown = """
                - Step one.
                  ```bash
                  {% term "Automation" %}
                  ```
                - Step two.""";

        assertThat(MarkdownPreprocessor.preprocess(markdown)).isEqualTo(markdown);
    }

    @Test
    void inlineCodeSpanCannotCloseAnOpenBlock() {
        String markdown = """
                {% note %}
                Use `{% endnote %}` inside a code span.
                {% endnote %}""";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("> **Note:** Use `{% endnote %}` inside a code span.");
    }

    @Test
    void keepsFourSpaceBlockAfterAListItemAndBlankLineAsCode() {
        String markdown = "- Step one.\n"
                + "\n"
                + "    {% term \"Automation\" %}";

        assertThat(MarkdownPreprocessor.preprocess(markdown)).isEqualTo(markdown);
    }

    @Test
    void treatsIndentedListContinuationWithoutBlankLineAsProse() {
        String markdown = "- Step one.\n"
                + "    {% term \"Automation\" %}";

        assertThat(MarkdownPreprocessor.preprocess(markdown))
                .isEqualTo("- Step one.\n    Automation");
    }

    @Test
    void leavesIndentedCodeLinesUntouched() {
        String markdown = "    {% note %}\n"
                + "    {% include integrations/light.md %}\n"
                + "    {% term \"Automation\" %}";

        assertThat(MarkdownPreprocessor.preprocess(markdown)).isEqualTo(markdown);
    }

    @Test
    void leavesInlineCodeSpansUntouched() {
        String single = "Use `{% term \"x\" %}` literally.";
        String doubleTick = "Use ``{% term \"x\" %}`` literally.";
        String mixed = "`{% term \"code\" %}` then {% term \"prose\" %}";

        assertThat(MarkdownPreprocessor.preprocess(single)).isEqualTo(single);
        assertThat(MarkdownPreprocessor.preprocess(doubleTick)).isEqualTo(doubleTick);
        assertThat(MarkdownPreprocessor.preprocess(mixed))
                .isEqualTo("`{% term \"code\" %}` then prose");
    }

    @Test
    void keepsContentForManyUnclosedCallouts() {
        int count = 20_000;
        StringBuilder markdown = new StringBuilder();
        for (int i = 0; i < count; i++) {
            markdown.append("{% note %}\nContent ").append(i).append(".\n");
        }

        String result = MarkdownPreprocessor.preprocess(markdown.toString());

        assertThat(result.split("\n", -1)).hasSize(count);
        assertThat(result).startsWith("Content 0.\n").endsWith("Content 19999.");
        assertThat(result).doesNotContain("{%");
    }

    @Test
    void handlesALongLineWithManyDistinctBacktickRunLengths() {
        // Distinct run lengths have no closer, so every run stays literal. The
        // old mask scan rescanned the whole line for each run (O(n^2)); the
        // single-pass index must still produce the same output.
        StringBuilder markdown = new StringBuilder();
        for (int run = 1; run <= 600; run++) {
            markdown.append("`".repeat(run)).append('x');
        }
        markdown.append(" {% term Automation %}");
        String line = markdown.toString();
        assertThat(line.length()).isGreaterThan(150_000);

        String result = MarkdownPreprocessor.preprocess(line);

        assertThat(result).endsWith(" Automation").doesNotContain("{%");
    }

    @Test
    void capsNestedDetailsDepthAndKeepsContent() {
        int depth = 50;
        StringBuilder markdown = new StringBuilder();
        for (int level = 0; level < depth; level++) {
            markdown.append("{% details \"Level ").append(level).append("\" %}\n");
        }
        markdown.append("Core content.\n");
        for (int level = 0; level < depth; level++) {
            markdown.append("{% enddetails %}\n");
        }

        String result = MarkdownPreprocessor.preprocess(markdown.toString());

        assertThat(result).contains("#### Level 0").contains("Core content.");
        assertThat(result).doesNotContain("{%");
    }
}
