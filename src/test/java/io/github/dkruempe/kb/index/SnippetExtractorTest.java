package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.Test;

class SnippetExtractorTest {

    @Test
    void cutsAtSentenceBoundariesInsteadOfInsideAWord() {
        String body = "Alpha bravo charlie delta echo. Savepoint appears here. "
                + "Foxtrot golf hotel.";

        String passage = SnippetExtractor.selectPassage(body, Set.of("savepoint"), 40);

        assertThat(passage)
                .startsWith(" ... Savepoint appears here.")
                .doesNotContain("echo", "Foxtrot");
    }

    @Test
    void selectsTheBlockThatContainsTheQueryTerm() {
        String body = "Alpha bravo charlie delta echo. Savepoint appears here. "
                + "Foxtrot golf hotel.";

        String passage = SnippetExtractor.selectPassage(body, Set.of("foxtrot"), 30);

        assertThat(passage)
                .contains("Foxtrot golf hotel.")
                .doesNotContain("Savepoint");
    }

    @Test
    void emptyBodyYieldsEmptyPassage() {
        assertThat(SnippetExtractor.selectPassage("", Set.of("savepoint"), 200)).isEmpty();
        assertThat(SnippetExtractor.selectPassage(null, Set.of("savepoint"), 200)).isEmpty();
        assertThat(SnippetExtractor.selectPassage("   \n\t ", Set.of("savepoint"), 200)).isEmpty();
    }

    @Test
    void selectedPassageStaysWithinMaxCharsAndDoesNotCutWords() {
        String body = "The transaction holds a lock. ".repeat(5);

        String passage = SnippetExtractor.selectPassage(body, Set.of("lock"), 60);

        assertThat(passage.replace(" ... ", ""))
                .hasSizeLessThanOrEqualTo(60)
                .endsWith("holds a lock.");
        assertThat(passage).contains("lock");
    }

    @Test
    void selectedPassageContainsNoHtmlMarkup() {
        String body = "A savepoint is a marker inside a transaction.";

        String passage = SnippetExtractor.selectPassage(body, Set.of("savepoint"), 200);

        assertThat(passage)
                .contains("savepoint")
                .doesNotContain("<b>", "</b>", "<");
    }

    @Test
    void identifierCodeWindowStillWinsOverPassageSelection() throws Exception {
        String body = "Savepoint handling appears early. ".repeat(5)
                + "\n-803 DUPLICATE KEY.\n";

        try (Directory directory = new ByteBuffersDirectory();
                IndexWriter writer = new IndexWriter(directory,
                        new IndexWriterConfig(new StandardAnalyzer()))) {
            Document stored = new Document();
            stored.add(new TextField(LuceneFields.BODY, body, Field.Store.YES));
            writer.addDocument(stored);
            writer.commit();

            try (DirectoryReader reader = DirectoryReader.open(writer)) {
                IndexSearcher searcher = new IndexSearcher(reader);
                SnippetExtractor snippets = new SnippetExtractor(
                        searcher, new StandardAnalyzer(), 50);
                ScoreDoc scoreDoc = new ScoreDoc(0, 1.0f);

                String snippet = snippets.extract(stored, scoreDoc,
                        new TermQuery(new Term(LuceneFields.BODY, "savepoint")),
                        Set.of("sqlcode -803"));

                assertThat(snippet)
                        .contains("-803", "DUPLICATE KEY")
                        .doesNotContain("<b>")
                        .startsWith(" ...");
            }
        }
    }

    @Test
    void windowsOnALateSqlCodeWhenTheHighlighterFragmentMissesIt() throws Exception {
        String body = "-911 THE CURRENT UNIT OF WORK HAS BEEN ROLLED BACK.\n"
                + "Examine the application and the locks held by the transaction. ".repeat(20)
                + "\n-917 BIND PACKAGE FAILED BECAUSE THE PACKAGE NAME IS NOT VALID.\n";

        try (Directory directory = new ByteBuffersDirectory();
                IndexWriter writer = new IndexWriter(directory,
                        new IndexWriterConfig(new StandardAnalyzer()))) {
            Document stored = new Document();
            stored.add(new TextField(LuceneFields.BODY, body, Field.Store.YES));
            writer.addDocument(stored);
            writer.commit();

            try (DirectoryReader reader = DirectoryReader.open(writer)) {
                IndexSearcher searcher = new IndexSearcher(reader);
                SnippetExtractor snippets = new SnippetExtractor(
                        searcher, new StandardAnalyzer(), 200);
                ScoreDoc scoreDoc = new ScoreDoc(0, 1.0f);

                // The query term is deliberately absent from the body: the plain
                // fallback would show only the start of the chunk.
                String plain = snippets.extract(stored, scoreDoc,
                        new TermQuery(new org.apache.lucene.index.Term(
                                LuceneFields.BODY, "absent")));
                assertThat(plain).doesNotContain("-917");

                String snippet = snippets.extract(stored, scoreDoc,
                        new TermQuery(new org.apache.lucene.index.Term(
                                LuceneFields.BODY, "absent")),
                        Set.of("sqlcode -917", "sqlcode 917"));

                assertThat(snippet)
                        .contains("-917", "BIND PACKAGE FAILED")
                        .doesNotContain("-911")
                        .startsWith(" ...");
            }
        }
    }
}
