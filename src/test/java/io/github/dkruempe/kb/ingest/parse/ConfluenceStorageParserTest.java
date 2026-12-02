package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

class ConfluenceStorageParserTest {

    private final ConfluenceStorageParser parser =
            new ConfluenceStorageParser(new HtmlDocumentParser());

    private static final String STORAGE = """
            <h2>Locking</h2>
            <p>See <ac:link><ri:page ri:content-title="LOCK TABLE"/></ac:link>.</p>
            <ac:structured-macro ac:name="code" ac:macro-id="abc">
              <ac:parameter ac:name="language">sql</ac:parameter>
              <ac:plain-text-body><![CDATA[LOCK TABLE demo
              IN EXCLUSIVE MODE;]]></ac:plain-text-body>
            </ac:structured-macro>
            <ac:structured-macro ac:name="info">
              <ac:rich-text-body><p>Use this carefully.</p></ac:rich-text-body>
            </ac:structured-macro>
            <ac:structured-macro ac:name="toc"/>
            """;

    @Test
    void rewritesCodeAndRichTextMacros() {
        String html = ConfluenceStorageParser.toHtml(STORAGE);

        assertThat(html)
                .contains("<pre class=\"language-sql\">LOCK TABLE demo")
                .contains("LOCK TABLE.")
                .contains("Use this carefully.")
                .doesNotContain("ac:")
                .doesNotContain("ri:page")
                .doesNotContain("CDATA");
    }

    @Test
    void parsesStorageIntoNormalizedSections() {
        NormDoc doc = parser.parse(raw(), candidate(), SourceConfig.defaults());

        assertThat(doc.title()).isEqualTo("Lock Table");
        assertThat(doc.sections()).extracting(section -> section.heading())
                .contains("Locking");

        List<NormBlock> blocks = doc.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .toList();
        assertThat(blocks).filteredOn(block -> block instanceof NormBlock.Code)
                .singleElement()
                .satisfies(block -> {
                    NormBlock.Code code = (NormBlock.Code) block;
                    assertThat(code.text()).contains("LOCK TABLE demo");
                    assertThat(code.language()).isEqualTo("sql");
                });
        assertThat(blocks).extracting(NormBlock::text)
                .anySatisfy(text -> assertThat(text).contains("Use this carefully."));
    }

    @Test
    void supportsOnlyStorageMime() {
        assertThat(parser.supports(ConfluenceStorageParser.STORAGE_MIME, null)).isTrue();
        assertThat(parser.supports("text/html", null)).isFalse();
    }

    private static RawDocument raw() {
        return new RawDocument(STORAGE.getBytes(StandardCharsets.UTF_8),
                ConfluenceStorageParser.STORAGE_MIME, "https://confluence.test/pages/101");
    }

    private static IngestCandidate candidate() {
        return new IngestCandidate("101", "https://confluence.test/pages/101", "Lock Table",
                "internal", null, "de", ConfluenceStorageParser.STORAGE_MIME);
    }
}
