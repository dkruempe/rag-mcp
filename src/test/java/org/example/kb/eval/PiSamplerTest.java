package org.example.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class PiSamplerTest {

    @Test
    void csvQuotesCommasQuotesAndNewlines() {
        PiSampler.Sample sample = new PiSampler.Sample(1L, "lock, table \"x\"\nline2",
                "hybrid", "hybrid", 42L, "Db2", "Db2 > Locks", "1. Db2 || 2. Other", "db2",
                3, true, 0.5, "a, b \"c\"");
        String csv = PiSampler.renderCsv(List.of(sample));
        String[] lines = csv.split("\n");
        assertThat(lines[0]).startsWith("id,query,mode_logged");
        assertThat(lines[0]).contains("supported");
        assertThat(csv).contains("\"lock, table \"\"x\"\"");
        assertThat(csv).contains("\"a, b \"\"c\"\"\"");
    }

    @Test
    void lowerBoundIsAnswerableShare() {
        PiSampler.Report report = new PiSampler.Report(200, 190, 120, 42L,
                java.util.Map.of(), java.util.Map.of());
        assertThat(report.piLowerBound()).isEqualTo(0.6);
        assertThat(new PiSampler.Report(0, 0, 0, 42L, java.util.Map.of(), java.util.Map.of())
                .piLowerBound()).isZero();
    }
}
