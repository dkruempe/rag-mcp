package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.rerank.CrossEncoderModel;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PassageRerankEvaluatorTest {

    @TempDir
    Path tempDir;

    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final SearchService search = mock(SearchService.class);
    private final CrossEncoderModel model = mock(CrossEncoderModel.class);

    private SearchRequest lastRequest;
    private List<String> lastModelInputs = List.of();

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
        assertThat(report.candidates()).isEqualTo(5);
        assertThat(report.maxPassagesPerChunk()).isEqualTo(2);
        assertThat(report.lexicalPrefilter()).isTrue();
        assertThat(report.passagesScored()).isEqualTo(4);
        assertThat(report.top1Changed()).isEqualTo(1);
        assertThat(report.top1Comparable()).isEqualTo(2);
        assertThat(report.top1ChangeRate()).isEqualTo(0.5);
        assertThat(lastRequest.topK()).isEqualTo(5);

        String csv = Files.readString(tempDir.resolve("out/passage-rerank.csv"));
        List<String> lines = csv.lines().toList();
        assertThat(lines).hasSize(5);
        assertThat(lines.get(0)).isEqualTo("id,query,rank,doc_id,chunk_id,title,heading,passage,"
                + "char_start,char_end,passage_score,baseline_top1_title,"
                + "baseline_top1_snippet,lexical_score,triggered,top1_keyword_rank,"
                + "top1_vector_rank,rank_overlap,baseline_top1_score,"
                + "baseline_top2_score,margin");
        // Query 1: the rerank lifts chunk 10 over the retrieval top-1 (chunk 11).
        assertThat(lines.get(1)).startsWith("1,first query,1,100,10,Answer Book,");
        assertThat(lines.get(1)).contains("The answer is right here.");
        assertThat(lines.get(1)).contains(",5.0000,Baseline Book,baseline snippet,");
        // "first query" has no token in answer or heading, so the lexical score
        // stays 0; both hits score 1.0, so the trigger fires.
        assertThat(lines.get(1)).endsWith(",0.0000,true,,,0,1.0000,1.0000,0.0000");
        assertThat(lines.get(2)).startsWith("1,first query,2,100,11,Baseline Book,");
        assertThat(lines.get(2)).contains(",0.1000,");
        // Query 2 keeps its retrieval order; the empty mode falls back to hybrid.
        assertThat(lines.get(3)).startsWith("2,second query,1,200,20,Second Answer,");
        assertThat(lines.get(4)).startsWith("2,second query,2,200,21,Second Filler,");

        String md = Files.readString(tempDir.resolve("out/passage-rerank.md"));
        assertThat(md).contains("Top-1 changed vs un-reranked baseline: 1/2 (0.500)");
        assertThat(md).contains("triggered: 2 (1.000), scored: 2");
        assertThat(md).contains("| Retrieval |").contains("| Split |")
                .contains("| Prefilter |").contains("| Score |").contains("| Total |");
    }

    @Test
    void triggerMarginSkipsScoringForConfidentQueries() throws Exception {
        stubModel();
        stubChunks();
        when(chunks.findById(30L)).thenReturn(Optional.of(chunk(30L, 300L,
                "Opening paragraph. Delta answer.")));
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            List<SearchHit> hits;
            if (request.query().startsWith("confident")) {
                hits = List.of(
                        hit(11L, 100L, "Baseline Book", "Baseline > Filler",
                                "baseline snippet", 1.0),
                        hit(10L, 100L, "Answer Book", "Answer > Section",
                                "answer snippet", 0.5));
            } else {
                hits = List.of(
                        hit(30L, 300L, "Delta Book", "Delta > Section", "delta snippet", 1.0),
                        hit(31L, 300L, "Delta Filler", "Delta > Filler", "filler snippet", 0.98));
            }
            return SearchService.SearchExplanation.of(new SearchResult(
                    request.query(), request.query(), hits, hits.size(), hits.size(), false,
                    request.mode(), Instant.EPOCH));
        });
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getEval().setOutputDir(tempDir.resolve("out").toString());
        properties.getSearch().getPassageRerank().setTriggerMargin(0.05);
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query,mode\n"
                + "1,confident query,hybrid\n"
                + "2,unsure query,hybrid\n");

        PassageRerankEvaluator.Report report = new PassageRerankEvaluator(
                chunks, search, model, properties).runAndWrite(queries);

        assertThat(report.triggeredQueries()).isEqualTo(1);
        assertThat(report.scoredQueries()).isEqualTo(1);
        assertThat(report.triggerRate()).isEqualTo(0.5);
        // The confident query never reaches the model; warmup and the unsure
        // query do.
        verify(model).score(eq("unsure query"), anyList());
        verify(model, never()).score(eq("confident query"), anyList());

        String csv = Files.readString(tempDir.resolve("out/passage-rerank.csv"));
        // Confident query keeps its retrieval order and is marked not triggered.
        assertThat(csv).contains("1,confident query,1,100,11,Baseline Book,")
                .contains(",false,,,0,1.0000,0.5000,0.5000");
        // The unsure query is scored and keeps the baseline columns.
        assertThat(csv).contains("2,unsure query,1,300,30,Delta Book,")
                .contains(",true,,,0,1.0000,0.9800,0.0200");
    }

    @Test
    void disagreementTriggerUsesKeywordAndVectorRanks() throws Exception {
        stubModel();
        when(chunks.findById(40L)).thenReturn(Optional.of(chunk(40L, 400L,
                "Opening paragraph. Delta answer.")));
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            List<SearchHit> hits;
            if (request.query().startsWith("agree")) {
                hits = List.of(
                        rankedHit(50L, "agree one", 1.0, 1, 1),
                        rankedHit(51L, "agree two", 0.9, 2, 2),
                        rankedHit(52L, "agree three", 0.8, 3, 3),
                        rankedHit(53L, "agree four", 0.7, 4, 4),
                        rankedHit(54L, "agree five", 0.6, 5, 5));
            } else {
                hits = List.of(
                        rankedHit(40L, "disagree one", 1.0, 1, 9),
                        rankedHit(41L, "disagree two", 0.9, 2, 2),
                        rankedHit(42L, "disagree three", 0.8, 3, 3),
                        rankedHit(43L, "disagree four", 0.7, 4, 4),
                        rankedHit(44L, "disagree five", 0.6, 5, 5));
            }
            return SearchService.SearchExplanation.of(new SearchResult(
                    request.query(), request.query(), hits, hits.size(), hits.size(), false,
                    request.mode(), Instant.EPOCH));
        });
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getEval().setOutputDir(tempDir.resolve("out").toString());
        properties.getSearch().getPassageRerank().setTriggerMode("disagreement");
        properties.getSearch().getPassageRerank().setDisagreementRankGap(5);
        properties.getSearch().getPassageRerank().setDisagreementMinOverlap(3);
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query,mode\n"
                + "1,agree query,hybrid\n"
                + "2,disagree query,hybrid\n");

        PassageRerankEvaluator.Report report = new PassageRerankEvaluator(
                chunks, search, model, properties).runAndWrite(queries);

        assertThat(report.triggerMode()).isEqualTo("disagreement");
        assertThat(report.triggeredQueries()).isEqualTo(1);
        assertThat(report.scoredQueries()).isEqualTo(1);
        assertThat(report.triggerRows()).hasSize(2);
        assertThat(report.triggerRows().get(0).triggered()).isFalse();
        assertThat(report.triggerRows().get(0).rankOverlap()).isEqualTo(5);
        assertThat(report.triggerRows().get(1).triggered()).isTrue();
        assertThat(report.triggerRows().get(1).top1KeywordRank()).isEqualTo(1);
        assertThat(report.triggerRows().get(1).top1VectorRank()).isEqualTo(9);

        String csv = Files.readString(tempDir.resolve("out/passage-rerank.csv"));
        assertThat(csv).contains("1,agree query,1,500,50,Agree Book,")
                .contains(",false,1,1,5,1.0000,");
        assertThat(csv).contains("2,disagree query,1,400,40,Disagree Book,")
                .contains(",true,1,9,5,1.0000,");
        String md = Files.readString(tempDir.resolve("out/passage-rerank.md"));
        assertThat(md).contains("Trigger mode: disagreement")
                .contains("rank gap: 5, min overlap: 3")
                .contains("| id | triggered | kw rank | vec rank | overlap | margin |")
                .contains("| 2 | true | 1 | 9 | 5 |");
        verify(model, never()).score(eq("agree query"), anyList());
    }

    @Test
    void honoursConfiguredCandidateWindow() throws Exception {
        stubModel();
        stubChunks();
        stubSearch();
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getPassage().setCandidates(3);
        properties.getEval().setOutputDir(tempDir.resolve("out").toString());
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query,mode\n1,first query,hybrid\n");

        new PassageRerankEvaluator(chunks, search, model, properties).run(queries);

        assertThat(lastRequest.topK()).isEqualTo(3);
    }

    @Test
    void prefilterKeepsExactlyTheLexicallyBestPassages() throws Exception {
        stubModel();
        stubSearch();
        when(chunks.findById(30L)).thenReturn(Optional.of(chunk(30L, 300L,
                "Alpha filler one. Beta filler two. Gamma filler three. "
                        + "Delta answer. Epsilon answer. Zeta filler four. Eta filler five.")));
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getPassage().setCandidates(5);
        properties.getPassage().setMaxPassagesPerChunk(2);
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query,mode\n1,delta epsilon,hybrid\n");

        PassageRerankEvaluator.Report report = new PassageRerankEvaluator(
                chunks, search, model, properties).run(queries);

        // Seven sentences split into three windows; only two reach the model.
        assertThat(lastModelInputs).hasSize(2);
        assertThat(lastModelInputs.get(0)).contains("Delta answer. Epsilon answer.");
        assertThat(lastModelInputs.get(1)).contains("Alpha filler one.");
        assertThat(report.passagesScored()).isEqualTo(2);
        assertThat(report.rows()).hasSize(1);
        assertThat(report.rows().get(0).passage()).contains("Delta answer");
        assertThat(report.rows().get(0).lexicalScore()).isEqualTo(2102.0);
    }

    @Test
    void disabledPrefilterScoresEveryPassage() throws Exception {
        stubModel();
        stubSearch();
        when(chunks.findById(30L)).thenReturn(Optional.of(chunk(30L, 300L,
                "Alpha filler one. Beta filler two. Gamma filler three. "
                        + "Delta answer. Epsilon answer. Zeta filler four. Eta filler five.")));
        KbProperties properties = new KbProperties();
        properties.setHome(tempDir.toString());
        properties.getPassage().setMaxPassagesPerChunk(2);
        properties.getPassage().setLexicalPrefilter(false);
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query,mode\n1,delta epsilon,hybrid\n");

        PassageRerankEvaluator.Report report = new PassageRerankEvaluator(
                chunks, search, model, properties).run(queries);

        assertThat(lastModelInputs).hasSize(3);
        assertThat(report.passagesScored()).isEqualTo(3);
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
            lastModelInputs = new ArrayList<>(passages);
            return passages.stream()
                    .mapToDouble(passage -> passage.contains("Delta answer") ? 5.0
                            : passage.contains("The answer is") ? 5.0 : 0.1)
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
            lastRequest = request;
            List<SearchHit> hits;
            if (request.query().startsWith("first")) {
                hits = List.of(hit(11L, 100L, "Baseline Book", "Baseline > Filler",
                                "baseline snippet"),
                        hit(10L, 100L, "Answer Book", "Answer > Section", "answer snippet"));
            } else if (request.query().startsWith("delta")) {
                hits = List.of(hit(30L, 300L, "Delta Book", "Delta > Section",
                        "delta snippet"));
            } else {
                hits = List.of(hit(20L, 200L, "Second Answer", "Second > Section",
                                "second snippet"),
                        hit(21L, 200L, "Second Filler", "Second > Filler", "filler snippet"));
            }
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
        return hit(chunkId, docId, title, heading, snippet, 1.0);
    }

    private static SearchHit hit(long chunkId, long docId, String title, String heading,
            String snippet, double score) {
        return new SearchHit(chunkId, docId, title, "uri", "db2", "11.5", "GIT_REPO",
                "APACHE2", "en", heading, score, snippet, 1, 2);
    }

    private static SearchHit rankedHit(long chunkId, String snippet, double score,
            Integer keywordRank, Integer vectorRank) {
        String title = chunkId < 50 ? "Disagree Book" : "Agree Book";
        return new SearchHit(chunkId, chunkId * 10, title, "uri", "db2", "11.5", "GIT_REPO",
                "APACHE2", "en", title + " > Section", score, snippet, 1, 2,
                null, null, keywordRank, vectorRank);
    }
}
