package org.example.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.rerank.CrossEncoderModel;
import org.example.kb.search.SearchService;
import org.example.kb.store.ChunkRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PassageRerankEvaluatorTest {

    @TempDir
    Path tempDir;

    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final SearchService search = mock(SearchService.class);
    private final CrossEncoderModel model = mock(CrossEncoderModel.class);

    @Test
    void writesRankedPassagesWithBaselineColumns() throws Exception {
        stubModel();
        stubChunks();
        stubSearch();
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getEval().setOutputDir(tempDir.resolve("out").toString());
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query,mode\n"
                + "1,first query,hybrid\n"
                + "2,second query,\n");

        PassageRerankEvaluator.Report report = new PassageRerankEvaluator(
                chunks, search, model, properties).runAndWrite(queries);

        assertThat(report.queries()).isEqualTo(2);
        assertThat(report.passagesScored()).isEqualTo(4);
        assertThat(report.top1Changed()).isEqualTo(1);
        assertThat(report.top1Comparable()).isEqualTo(2);
        assertThat(report.top1ChangeRate()).isEqualTo(0.5);

        String csv = Files.readString(tempDir.resolve("out/passage-rerank.csv"));
        List<String> lines = csv.lines().toList();
        assertThat(lines).hasSize(5);
        assertThat(lines.get(0)).isEqualTo("id,query,rank,doc_id,chunk_id,title,heading,passage,"
                + "char_start,char_end,passage_score,baseline_top1_title,"
                + "baseline_top1_snippet");
        // Query 1: the rerank lifts chunk 10 over the retrieval top-1 (chunk 11).
        assertThat(lines.get(1)).startsWith("1,first query,1,100,10,Answer Book,");
        assertThat(lines.get(1)).contains("The answer is right here.");
        assertThat(lines.get(1)).contains(",5.0000,Baseline Book,baseline snippet");
        assertThat(lines.get(2)).startsWith("1,first query,2,100,11,Baseline Book,");
        assertThat(lines.get(2)).contains(",0.1000,");
        // Query 2 keeps its retrieval order; the empty mode falls back to hybrid.
        assertThat(lines.get(3)).startsWith("2,second query,1,200,20,Second Answer,");
        assertThat(lines.get(4)).startsWith("2,second query,2,200,21,Second Filler,");

        String md = Files.readString(tempDir.resolve("out/passage-rerank.md"));
        assertThat(md).contains("Top-1 changed vs un-reranked baseline: 1/2 (0.500)");
        assertThat(md).contains("| Retrieval |").contains("| Split |")
                .contains("| Score |").contains("| Total |");
    }

    @Test
    void refusesToRunWithoutAModel() throws Exception {
        when(model.available()).thenReturn(false);
        when(model.modelId()).thenReturn("test-model");
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query\n1,first query\n");

        PassageRerankEvaluator evaluator = new PassageRerankEvaluator(
                chunks, search, model, new KbProperties());

        assertThatThrownBy(() -> evaluator.run(queries))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test-model")
                .hasMessageContaining("unavailable");
    }

    private void stubModel() {
        when(model.available()).thenReturn(true);
        when(model.modelId()).thenReturn("test-model");
        when(model.score(anyString(), anyList())).thenAnswer(invocation -> {
            List<String> passages = invocation.getArgument(1);
            return passages.stream()
                    .mapToDouble(passage -> passage.contains("The answer is") ? 5.0 : 0.1)
                    .toArray();
        });
    }

    private void stubChunks() {
        when(chunks.findById(10L)).thenReturn(Optional.of(chunk(10L, 100L,
                "Unrelated opening. The answer is right here.")));
        when(chunks.findById(11L)).thenReturn(Optional.of(chunk(11L, 100L,
                "Only filler text in this chunk.")));
        when(chunks.findById(20L)).thenReturn(Optional.of(chunk(20L, 200L,
                "Opening paragraph. The answer is here too.")));
        when(chunks.findById(21L)).thenReturn(Optional.of(chunk(21L, 200L,
                "Another filler chunk.")));
    }

    private void stubSearch() {
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            List<SearchHit> hits = request.query().startsWith("first")
                    ? List.of(hit(11L, 100L, "Baseline Book", "Baseline > Filler",
                                    "baseline snippet"),
                            hit(10L, 100L, "Answer Book", "Answer > Section", "answer snippet"))
                    : List.of(hit(20L, 200L, "Second Answer", "Second > Section", "second snippet"),
                            hit(21L, 200L, "Second Filler", "Second > Filler", "filler snippet"));
            return SearchService.SearchExplanation.of(new SearchResult(
                    request.query(), request.query(), hits, hits.size(), hits.size(), false,
                    request.mode(), Instant.EPOCH));
        });
    }

    private static ChunkRecord chunk(long id, long docId, String text) {
        return new ChunkRecord(id, docId, null, 1, text, 10, "hash-" + id, ChunkKind.PROSE,
                1, 2);
    }

    private static SearchHit hit(long chunkId, long docId, String title, String heading,
            String snippet) {
        return new SearchHit(chunkId, docId, title, "uri", "db2", "11.5", "GIT_REPO",
                "APACHE2", "en", heading, 1.0, snippet, 1, 2);
    }
}
