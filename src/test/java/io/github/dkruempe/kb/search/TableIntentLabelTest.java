package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Opt-in label check for the cheap table-intent prefilter. The TSV is curated
 * from the IBM/Spring/SpringBatch sets; it is not part of the normal suite
 * because a wording change can make a label stale and should be reviewed.
 */
@EnabledIfSystemProperty(named = "kb.audit.intent", matches = "true")
class TableIntentLabelTest {

    @Test
    void labelledQuestionsKeepTheirExpectedPrefilterVerdict() throws Exception {
        Path file = Path.of("src/test/resources/table-eval/intent-labels.tsv");
        assertThat(Files.isRegularFile(file)).isTrue();
        List<String> lines = Files.readAllLines(file).stream()
                .filter(line -> !line.isBlank() && !line.startsWith("expected_lookup"))
                .toList();
        assertThat(lines).hasSizeGreaterThanOrEqualTo(30);
        for (String line : lines) {
            String[] cells = line.split("\t", -1);
            boolean expected = Boolean.parseBoolean(cells[0]);
            String question = cells[1];
            assertThat(TableIntent.prefilter(question).lookup())
                    .as(question)
                    .isEqualTo(expected);
        }
    }
}
