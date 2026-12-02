package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PiSampleReportTest {

    private static final String HEADER =
            "id,query,mode_logged,mode_now,top_doc,top_title,top_heading,top5,top_product,"
                    + "hits,answerable_mixed,confidence,supported,snippet";

    @Test
    void parsesQuotedCommasNewlinesCrlfAndBom() {
        String csv = "\uFEFF" + HEADER + "\r\n"
                + "1,\"lock, table \"\"x\"\"\",hybrid,hybrid,,Db2,Db2 > Locks,"
                + "\"1. Db2 || 2. Other\",db2,3,true,0.500,1,\"a, b \"\"c\"\"\"\r\n"
                + "2,\"line1\nline2\",hybrid,hybrid,,CICS,CICS > X,\"1. CICS\","
                + "cics,1,false,0.400,,\"no comma\"\r\n";

        List<PiSampleReport.Row> rows = PiSampleReport.parse(csv, "pi-sample.csv");

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).id()).isEqualTo("1");
        assertThat(rows.get(0).product()).isEqualTo("db2");
        assertThat(rows.get(0).supported()).isTrue();
        assertThat(rows.get(1).product()).isEqualTo("cics");
        assertThat(rows.get(1).supported()).isNull();
    }

    @Test
    void mapsColumnsByHeaderName() {
        String csv = "supported,top_product,answerable_mixed,id\n"
                + "TRUE,db2,true,7\n"
                + " No ,cics,false,8\n";

        List<PiSampleReport.Row> rows = PiSampleReport.parse(csv, "labels.csv");

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).id()).isEqualTo("7");
        assertThat(rows.get(0).product()).isEqualTo("db2");
        assertThat(rows.get(0).supported()).isTrue();
        assertThat(rows.get(1).id()).isEqualTo("8");
        assertThat(rows.get(1).supported()).isFalse();
    }

    @Test
    void emptyLabelIsUnlabeledAndExcludedFromEveryDenominator() {
        List<PiSampleReport.Row> rows = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            rows.add(new PiSampleReport.Row("d" + index, "db2", "true", true));
        }
        for (int index = 0; index < 2; index++) {
            rows.add(new PiSampleReport.Row("d" + index, "db2", "true", false));
        }
        for (int index = 0; index < 2; index++) {
            rows.add(new PiSampleReport.Row("c" + index, "cics", "false", true));
        }
        for (int index = 0; index < 2; index++) {
            rows.add(new PiSampleReport.Row("c" + index, "cics", "false", false));
        }
        for (int index = 0; index < 2; index++) {
            rows.add(new PiSampleReport.Row("u" + index, "db2", "true", null));
        }

        PiSampleReport.Report report = PiSampleReport.analyze(rows);

        assertThat(report.rows()).isEqualTo(12);
        assertThat(report.labeled()).isEqualTo(10);
        assertThat(report.unlabeled()).isEqualTo(2);
        assertThat(report.supported()).isEqualTo(6);
        assertThat(report.supportedRate()).isEqualTo(0.6);

        assertThat(report.byTopProduct()).containsOnlyKeys("db2", "cics");
        assertThat(report.byTopProduct().get("db2").labeled()).isEqualTo(6);
        assertThat(report.byTopProduct().get("db2").supported()).isEqualTo(4);
        assertThat(report.byTopProduct().get("db2").supportedRate())
                .isCloseTo(4.0 / 6, within(1e-9));
        assertThat(report.byTopProduct().get("cics").labeled()).isEqualTo(4);
        assertThat(report.byTopProduct().get("cics").supportedRate()).isEqualTo(0.5);

        assertThat(report.byAnswerableMixed()).containsOnlyKeys("true", "false");
        assertThat(report.byAnswerableMixed().get("true").labeled()).isEqualTo(6);
        assertThat(report.byAnswerableMixed().get("true").supported()).isEqualTo(4);
        assertThat(report.byAnswerableMixed().get("false").labeled()).isEqualTo(4);
        assertThat(report.byAnswerableMixed().get("false").supported()).isEqualTo(2);

        assertThat(report.confusion().get("true"))
                .containsEntry("supported", 4)
                .containsEntry("unsupported", 2);
        assertThat(report.confusion().get("false"))
                .containsEntry("supported", 2)
                .containsEntry("unsupported", 2);
    }

    @Test
    void unknownLabelThrowsWithRowId() {
        String csv = "id,top_product,answerable_mixed,supported\n"
                + "42,db2,true,maybe\n";

        assertThatThrownBy(() -> PiSampleReport.parse(csv, "labels.csv"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("labels.csv")
                .hasMessageContaining("42")
                .hasMessageContaining("maybe");
    }

    @Test
    void missingColumnThrows() {
        String csv = "id,top_product,answerable_mixed\n1,db2,true\n";

        assertThatThrownBy(() -> PiSampleReport.parse(csv, "labels.csv"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing column 'supported'");
    }

    @Test
    void writesMarkdownAndJson(@TempDir Path tempDir) throws IOException {
        Path csv = tempDir.resolve("pi-sample.csv");
        Files.writeString(csv, "id,top_product,answerable_mixed,supported\n"
                + "1,db2,true,yes\n"
                + "2,cics,false,no\n");
        Path outputDir = tempDir.resolve("eval");

        PiSampleReport.Report report = PiSampleReport.write(csv, outputDir);

        assertThat(report.supportedRate()).isEqualTo(0.5);
        Path markdown = outputDir.resolve("pi-support.md");
        Path json = outputDir.resolve("pi-support.json");
        assertThat(Files.exists(markdown)).isTrue();
        assertThat(Files.exists(json)).isTrue();
        assertThat(Files.readString(markdown)).contains("supported_rate: 0.500");
        assertThat(Files.readString(json))
                .contains("\"supported_rate\"", "\"by_top_product\"", "\"confusion\"");
    }

    @Test
    void runOfflineWritesUnderHomeEvalAndPrintsTheRate(@TempDir Path tempDir) throws IOException {
        Path csv = tempDir.resolve("pi-sample.csv");
        Files.writeString(csv, "id,top_product,answerable_mixed,supported\n"
                + "1,db2,true,yes\n"
                + "2,db2,true,1\n"
                + "3,cics,false,no\n"
                + "4,cics,true,true\n");
        Path home = tempDir.resolve("home");
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        PiSampleReport.Report report = PiSampleReport.runOffline(home, csv,
                new PrintStream(buffer, true, StandardCharsets.UTF_8));

        assertThat(report.supportedRate()).isEqualTo(0.75);
        assertThat(Files.exists(home.resolve("eval/pi-support.md"))).isTrue();
        assertThat(Files.exists(home.resolve("eval/pi-support.json"))).isTrue();
        assertThat(buffer.toString(StandardCharsets.UTF_8))
                .contains("3/4 labeled rows supported (supported_rate 0.750)")
                .contains("written to " + home.toAbsolutePath().normalize().resolve("eval/pi-support.md"));
    }
}
