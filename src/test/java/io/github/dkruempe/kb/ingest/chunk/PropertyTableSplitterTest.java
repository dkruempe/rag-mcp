package io.github.dkruempe.kb.ingest.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class PropertyTableSplitterTest {

    private static final String HEADER = """
            | Name | Description | Default Value |
            | --- | --- | --- |""";

    private static String row(String key, String description) {
        return "| " + key + " | " + description + " | 10 |";
    }

    private static String table(List<String> rows) {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        lines.addAll(rows);
        return String.join("\n", lines);
    }

    /** One family with eight rows of roughly 25 tokens each. */
    private static List<String> family(String prefix) {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            rows.add(row(prefix + ".option-" + i,
                    "Controls option " + i + " of the " + prefix
                            + " configuration block with the documented default value."));
        }
        return rows;
    }

    private static int tokens(String text) {
        return TokenCounter.count(text);
    }

    @Test
    void recognisesOnlyDottedKeyTables() {
        assertThat(PropertyTableSplitter.isPropertyTable(table(List.of(
                row("spring.datasource.url", "JDBC URL of the database."),
                row("spring.datasource.username", "Login user of the database."),
                row("server.port", "Server HTTP port."))))).isTrue();

        assertThat(PropertyTableSplitter.isPropertyTable(table(List.of(
                row("plain", "No dots here."),
                row("also plain", "Still no dots."),
                row("x", "y"))))).isFalse();

        assertThat(PropertyTableSplitter.isPropertyTable("| ID | Message |\n| --- | --- |\n| -904 | Lock timeout. |"))
                .isFalse();
    }

    @Test
    void keepsOneFamilyPerGroupAndRepeatsTheHeader() {
        List<String> rows = new ArrayList<>();
        rows.addAll(family("spring.datasource"));
        rows.addAll(family("server.servlet"));
        rows.addAll(family("spring.kafka"));
        String markdown = table(rows);

        List<String> groups = PropertyTableSplitter.split(markdown, 350);

        assertThat(groups).hasSize(3);
        assertThat(groups).allSatisfy(group -> {
            assertThat(group).startsWith(HEADER);
            assertThat(group.lines().toList().get(0))
                    .isEqualTo("| Name | Description | Default Value |");
        });
        List<String> families = groups.stream()
                .map(group -> PropertyTableSplitter.family(
                        group.lines().toList().get(2)))
                .toList();
        assertThat(families).containsExactly("spring.datasource", "server.servlet", "spring.kafka");
        assertThat(tokens(groups.get(0))).isBetween(150, 350);

        // No row is lost or duplicated and every row keeps its description.
        List<String> originalRows = rows;
        List<String> splitRows = groups.stream()
                .flatMap(group -> group.lines().skip(2))
                .toList();
        assertThat(splitRows).containsExactlyElementsOf(originalRows);
    }

    @Test
    void splitsAnOversizedFamilyEvenlyWithoutMixingFamilies() {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            rows.add(row("spring.kafka.consumer.option-" + i,
                    "Controls consumer option " + i + " of the Kafka listener container."));
        }
        String markdown = table(rows);

        List<String> groups = PropertyTableSplitter.split(markdown, 350);

        assertThat(groups).hasSizeGreaterThan(1);
        assertThat(groups).allSatisfy(group -> {
            assertThat(group).startsWith(HEADER);
            assertThat(tokens(group)).isLessThanOrEqualTo(350);
        });
        assertThat(groups.stream()
                .flatMap(group -> group.lines().skip(2))
                .filter(line -> line.contains("spring.kafka.consumer.option-"))
                .count()).isEqualTo(30);
    }

    @Test
    void neverSplitsAKeyFromItsDescription() {
        String longDescription = "Very long description. ".repeat(60).strip();
        List<String> rows = new ArrayList<>(family("spring.datasource"));
        rows.addAll(family("server.servlet"));
        rows.add(row("spring.web.long", longDescription));
        rows.addAll(family("spring.kafka"));
        String markdown = table(rows);

        List<String> groups = PropertyTableSplitter.split(markdown, 350);

        assertThat(groups.size()).isGreaterThan(1);
        String longRow = row("spring.web.long", longDescription);
        assertThat(groups).anySatisfy(group -> assertThat(group).contains(longRow));
    }

    @Test
    void leavesSmallTablesAndNonPropertyTablesAlone() {
        String small = table(List.of(
                row("spring.datasource.url", "JDBC URL of the database."),
                row("spring.datasource.username", "Login user of the database."),
                row("spring.datasource.password", "Login password of the database.")));
        assertThat(PropertyTableSplitter.split(small, 350)).containsExactly(small);

        String messageCatalogue = "| ID | Message |\n| --- | --- |\n| -904 | Lock timeout. |\n| -911 | Deadlock. |";
        assertThat(PropertyTableSplitter.split(messageCatalogue, 20)).containsExactly(messageCatalogue);
    }
}
