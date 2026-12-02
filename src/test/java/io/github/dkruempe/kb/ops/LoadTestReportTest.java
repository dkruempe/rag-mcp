package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class LoadTestReportTest {

    @Test
    void percentilesUseNearestRank() {
        List<Long> values = List.of(40L, 10L, 30L, 20L);

        assertThat(LoadTestReport.percentile(values, 50)).isEqualTo(20L);
        assertThat(LoadTestReport.percentile(values, 95)).isEqualTo(40L);
        assertThat(LoadTestReport.percentile(values, 100)).isEqualTo(40L);
        assertThat(LoadTestReport.percentile(List.of(), 95)).isZero();
    }

    @Test
    void throughputAndStageShareComeFromTheSamples() {
        LoadTestReport report = report(List.of(
                new LoadTestReport.Sample(200_000_000L, 60_000_000L),
                new LoadTestReport.Sample(200_000_000L, 60_000_000L)));

        assertThat(report.qps()).isEqualTo(1.0);
        assertThat(report.p50()).isEqualTo(200_000_000L);
        assertThat(report.embeddingShare()).isEqualTo(0.3);
        assertThat(report.dominantStage()).contains("index + gates");
        assertThat(report.summaryLine()).contains("2 searches", "1.00 qps");
    }

    @Test
    void dominantStageNamesTheEmbeddingWhenItOwnsMostOfTheCall() {
        LoadTestReport report = report(List.of(
                new LoadTestReport.Sample(100_000_000L, 80_000_000L)));

        assertThat(report.dominantStage()).contains("query embedding");
        assertThat(report.renderMarkdown())
                .contains("Embedding share of summed call time: 80.00 %")
                .contains("| p50 | 100 ms | 80 ms | 20 ms |");
    }

    @Test
    void missingModelReportsNoSplitInsteadOfZeroPercent() {
        LoadTestReport report = new LoadTestReport(Instant.now(), 1, 1, 1, "keyword", null, null,
                5, 10L, 1_000_000_000L, 0, List.of(), false,
                List.of(new LoadTestReport.Sample(1_000_000L, 0L)));

        assertThat(report.summaryLine()).contains("embedding n/a");
        assertThat(report.dominantStage()).contains("unavailable");
    }

    private static LoadTestReport report(List<LoadTestReport.Sample> samples) {
        return new LoadTestReport(Instant.now(), 2, samples.size(), 2, "hybrid", null, null,
                5, 100L, 2_000_000_000L, 0, List.of(), true, samples);
    }
}
