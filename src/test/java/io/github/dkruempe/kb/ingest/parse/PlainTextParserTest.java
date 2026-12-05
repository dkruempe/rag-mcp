package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

class PlainTextParserTest {

    private final PlainTextParser parser = new PlainTextParser();

    @Test
    void supportsPlainTextByMimeAndExtension() {
        assertThat(parser.supports("text/plain", "notes.txt")).isTrue();
        assertThat(parser.supports("text/plain; charset=utf-8", "x")).isTrue();
        assertThat(parser.supports(null, "server.LOG")).isTrue();
        assertThat(parser.supports("text/markdown", "notes.md")).isFalse();
    }

    @Test
    void splitsParagraphsAndKeepsCommentsAsText() {
        String text = "# not a heading\nfirst paragraph\n\nsecond paragraph\nline two\n";
        NormDoc doc = parser.parse(raw(text), candidate(), config());

        assertThat(doc.title()).isEqualTo("Notes");
        assertThat(doc.mime()).isEqualTo("text/plain");
        assertThat(doc.product()).isEqualTo("my-wiki");
        assertThat(doc.sections()).hasSize(1);
        assertThat(doc.sections().get(0).blocks())
                .extracting(NormBlock::text)
                .containsExactly("# not a heading\nfirst paragraph",
                        "second paragraph\nline two");
    }

    @Test
    void rejectsADocumentWithoutContent() {
        assertThatThrownBy(() -> parser.parse(raw("  \n\n\t\n"), candidate(), config()))
                .isInstanceOf(EmptyDocumentException.class)
                .hasMessageContaining("no content");
    }

    private static RawDocument raw(String text) {
        return new RawDocument(text.getBytes(StandardCharsets.UTF_8), "text/plain",
                "file:///notes.txt");
    }

    private static IngestCandidate candidate() {
        return new IngestCandidate("notes.txt", "file:///notes.txt", "Notes",
                null, null, "en", "text/plain");
    }

    private static SourceConfig config() {
        return new SourceConfig("my-wiki", "current", "en", null, null, null, null);
    }
}
