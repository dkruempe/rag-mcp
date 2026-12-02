package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PiSamplerTest {

    @TempDir
    Path tempDir;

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

    @Test
    void rescoredQueryListWritesBothIdsAndLeavesSupportedEmpty() throws Exception {
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        SearchService search = mock(SearchService.class);
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return SearchService.SearchExplanation.of(result(request, List.of(hit())));
        });
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getEval().setPiOut(tempDir.resolve("out.csv").toString());
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "\uFEFFid,query,mode\r\n"
                + "7,\"How do I lock, a table?\",hybrid\r\n"
                + "8,What is locktimeout?,\r\n");
        properties.getEval().setPiQueries(queries.toString());

        PiSampler.Report report = new PiSampler(queryLog, search, properties).run(0, 42L);

        assertThat(report.sampled()).isEqualTo(2);
        verify(search, times(2)).explain(any(SearchRequest.class));
        verify(queryLog, times(0)).sample(0, 42L);
        String csv = Files.readString(tempDir.resolve("out.csv"));
        assertThat(csv).contains("7,\"How do I lock, a table?\",hybrid");
        assertThat(csv).contains("8,What is locktimeout?,");
        List<String> lines = csv.lines().toList();
        assertThat(lines).hasSize(3);
        assertThat(lines.get(1)).contains(",,lock table statement");
        assertThat(lines.get(2)).contains(",,lock table statement");
        String evidence = Files.readString(tempDir.resolve("pi-evidence.md"));
        assertThat(evidence).contains("## 7 — How do I lock, a table?");
        assertThat(evidence).contains("1. **Locking Manual** — Locking Manual > LOCK TABLE");
        assertThat(evidence).contains("> lock table statement");
    }

    @Test
    void queryListWithoutQueryColumnFails() {
        assertThatThrownBy(() -> PiSampler.parseQueries("id,mode\n1,hybrid\n", "q.csv"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing column 'query'");
    }

    @Test
    void emptyQueryListKeepsSamplingTheLog() throws Exception {
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        SearchService search = mock(SearchService.class);
        when(queryLog.sample(5, 42L)).thenReturn(List.of(
                new QueryLogRepository.QueryLogRow(11L, "sample me", "hybrid", null)));
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return SearchService.SearchExplanation.of(result(request, List.of(hit())));
        });
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getEval().setPiOut(tempDir.resolve("sampled.csv").toString());
        properties.getEval().setPiQueries("");

        new PiSampler(queryLog, search, properties).run(5, 42L);

        verify(queryLog).sample(5, 42L);
        assertThat(Files.readString(tempDir.resolve("sampled.csv"))).contains("11,sample me");
    }

    private static SearchResult result(SearchRequest request, List<SearchHit> hits) {
        return new SearchResult(request.query(), request.query(), hits, hits.size(), hits.size(),
                false, request.mode(), Instant.EPOCH);
    }

    private static SearchHit hit() {
        return new SearchHit(100L, 10L, "Locking Manual", "uri", "db2", "11.5", "GIT_REPO",
                "APACHE2", "en", "Locking Manual > LOCK TABLE", 1.0, "lock table statement",
                1, 2);
    }
}
