package org.example.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LuceneSearchIndexTest {

    @TempDir
    Path tempDir;

    private LuceneSearchIndex index() {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene").toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setMaxChunksPerDoc(2);
        return new LuceneSearchIndex(properties);
    }

    private IndexedChunk chunk(long chunkId, long docId, String title, String heading, String body,
            String product, int lineStart, int lineEnd) {
        return new IndexedChunk(chunkId, docId, "https://example.test/" + docId, title, heading, body,
                product, "11.5", "PUBLIC_WEB", "APACHE2", "en", 0, lineStart, lineEnd);
    }

    @Test
    void searchesIdentifiersAndFiltersByProduct() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE statement", "Db2 11.5 > SQL Reference > LOCK TABLE",
                            "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive lock.", "db2", 42, 58),
                    chunk(11L, 2L, "JdbcTemplate", "Spring Boot > Data > JdbcTemplate",
                            "JdbcTemplate simplifies JDBC access and exception translation.", "spring-boot", 7, 20)));
            index.commitAndRefresh();

            var lock = index.search(new SearchRequest(
                    "explicit lock table", 5, "keyword", null, null, 200));
            assertThat(lock.hits()).isNotEmpty();
            assertThat(lock.hits().get(0).docId()).isEqualTo(1L);
            assertThat(lock.hits().get(0).citation()).isEqualTo("[1:L42-L58]");
            assertThat(lock.hits().get(0).snippet()).doesNotContain("<b>");

            var filtered = index.search(new SearchRequest(
                    "table", 5, "keyword", "spring-boot", null, 200));
            assertThat(filtered.hits()).allMatch(hit -> hit.product().equals("spring-boot"));

            var identifier = index.search(new SearchRequest(
                    "SQLCODE -803", 5, "keyword", null, null, 200));
            assertThat(identifier.hits()).isEmpty();
        }
    }

    @Test
    void deletesByDocument() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(1L, 7L, "A", "A", "alpha beta gamma", "demo", 1, 3),
                    chunk(2L, 7L, "B", "B", "delta epsilon", "demo", 4, 6),
                    chunk(3L, 8L, "C", "C", "alpha omega", "demo", 1, 2)));
            index.commitAndRefresh();
            assertThat(index.stats().chunkCount()).isEqualTo(3);

            index.deleteDocument(7L);
            index.commitAndRefresh();
            assertThat(index.stats().chunkCount()).isEqualTo(1);

            var result = index.search(new SearchRequest("alpha", 5, "keyword", null, null, 200));
            assertThat(result.hits()).extracting(hit -> hit.docId()).containsExactly(8L);
        }
    }
}
