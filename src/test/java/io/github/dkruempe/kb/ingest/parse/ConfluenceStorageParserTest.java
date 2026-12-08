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

    @Test
    void unknownExoticMacrosAreDroppedWithoutLosingProse() {
        String storage = """
                <p>Before</p>
                <ac:structured-macro ac:name="jira">
                  <ac:parameter ac:name="key">ENG-42</ac:parameter>
                </ac:structured-macro>
                <ac:structured-macro ac:name="widget">
                  <ac:parameter ac:name="url">https://example.test/widget</ac:parameter>
                  <ac:plain-text-link-body>Widget text</ac:plain-text-link-body>
                </ac:structured-macro>
                <ac:structured-macro ac:name="expand">
                  <ac:parameter ac:name="title">More</ac:parameter>
                  <ac:rich-text-body><p>Expanded prose survives.</p></ac:rich-text-body>
                </ac:structured-macro>
                <ac:structured-macro ac:name="include">
                  <ac:parameter ac:name=""><ri:page ri:content-title="Other"/></ac:parameter>
                </ac:structured-macro>
                <p>After <ac:link><ri:user ri:username="someone"/></ac:link></p>
                """;

        String html = ConfluenceStorageParser.toHtml(storage);

        assertThat(html)
                .contains("Before")
                .contains("Expanded prose survives.")
                .contains("After")
                .doesNotContain("ac:")
                .doesNotContain("ri:")
                .doesNotContain("ENG-42");

        NormDoc doc = parser.parse(
                new RawDocument(storage.getBytes(StandardCharsets.UTF_8),
                        ConfluenceStorageParser.STORAGE_MIME,
                        "https://confluence.test/pages/102"),
                new IngestCandidate("102", "https://confluence.test/pages/102", "Exotic",
                        "internal", null, "de", ConfluenceStorageParser.STORAGE_MIME),
                SourceConfig.defaults());
        assertThat(doc.sections()).isNotEmpty();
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
