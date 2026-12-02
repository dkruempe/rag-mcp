package io.github.dkruempe.kb.ingest.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.util.Hashes;
import org.junit.jupiter.api.Test;

class StructureAwareChunkerTest {

    private static KbProperties properties(int chunkTokens) {
        KbProperties properties = new KbProperties();
        properties.getIngest().setChunkTokens(chunkTokens);
        return properties;
    }

    private static StructureAwareChunker chunker(int chunkTokens) {
        return new StructureAwareChunker(properties(chunkTokens));
    }

    private static NormDoc doc(String title, NormSection... sections) {
        return doc("Widget", title, sections);
    }

    private static NormDoc doc(String product, String title, NormSection... sections) {
        return new NormDoc(
                "doc-1",
                "https://example.test/doc",
                title,
                product,
                "1.0",
                "en",
                "TEST",
                "text/html",
                List.of(sections));
    }

    private static NormSection section(int level, String heading, NormBlock... blocks) {
        return new NormSection(level, heading, "anchor-" + heading, null, null, List.of(blocks));
    }

    private static NormBlock prose(String text) {
        return new NormBlock.Prose(text);
    }

    private static NormBlock code(String text, String language) {
        return new NormBlock.Code(text, language);
    }

    private static NormBlock table(String markdown) {
        return new NormBlock.Table(markdown);
    }

    private static NormBlock list(String... items) {
        return new NormBlock.ListItems(List.of(items));
    }

    private static NormBlock entry(String text) {
        return new NormBlock.CatalogEntry(text);
    }

    @Test
    void computesHeadingPathsWithLevelStack() {
        NormDoc doc = doc("Manual",
                section(1, "Setup", prose("a")),
                section(2, "Install", prose("b")),
                section(3, "", prose("c")),
                section(3, "Options", prose("d")),
                section(2, "Upgrade", prose("e")),
                section(1, "Appendix", prose("f")));

        assertThat(HeadingPaths.compute(doc)).containsExactly(
                "Manual > Setup",
                "Manual > Setup > Install",
                "Manual > Setup > Install",
                "Manual > Setup > Install > Options",
                "Manual > Setup > Upgrade",
                "Manual > Appendix");
    }

    @Test
    void capsHeadingPathsAtTwoThousandCharacters() {
        String longTitle = "T".repeat(2500);
        NormDoc doc = doc(longTitle, section(1, "Heading", prose("body")));

        assertThat(HeadingPaths.compute(doc))
                .singleElement()
                .asString()
                .hasSize(2000)
                .doesNotEndWith(" >")
                .doesNotEndWith(">");
    }

    @Test
    void chunksStayInsideTheirSectionAndSkipEmptySections() {
        NormDoc doc = doc("Manual",
                section(1, "First", prose("alpha beta gamma")),
                section(2, "Empty", prose("   ")),
                section(1, "Second", prose("delta epsilon zeta")));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks).extracting(ChunkDraft::ordinal).containsExactly(0, 1);
        assertThat(chunks).extracting(ChunkDraft::sectionOrdinal).containsExactly(0, 2);
        assertThat(chunks.get(0).text()).contains("alpha").doesNotContain("delta");
        assertThat(chunks.get(1).text()).contains("delta").doesNotContain("alpha");
        assertThat(chunks.get(0).headingPath()).isEqualTo("Manual > First");
        assertThat(chunks.get(1).headingPath()).isEqualTo("Manual > Second");
        assertThat(chunks).allMatch(chunk -> chunk.kind() == ChunkKind.PROSE);
    }

    @Test
    void skipsEmptySectionsButKeepsTheirHeadingPathForChildren() {
        NormDoc doc = doc("Manual",
                section(1, "Chapter", prose("alpha beta gamma")),
                new NormSection(2, "Empty", "anchor-empty", null, null, List.of()),
                section(3, "Leaf", prose("delta epsilon zeta")));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks).extracting(ChunkDraft::sectionOrdinal).containsExactly(0, 2);
        assertThat(chunks.get(1).headingPath()).isEqualTo("Manual > Chapter > Empty > Leaf");
    }

    @Test
    void keepsOversizedCodeInOneFencedChunk() {
        String codeText = "x".repeat(600);
        NormDoc doc = doc("Manual",
                section(1, "Code", prose("Intro."), code(codeText, "kotlin")));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.PROSE);

        ChunkDraft codeChunk = chunks.get(1);
        assertThat(codeChunk.kind()).isEqualTo(ChunkKind.CODE);
        assertThat(codeChunk.text()).isEqualTo("```kotlin\n" + codeText + "\n```");
        assertThat(codeChunk.tokenCount()).isGreaterThan(80);
        assertThat(codeChunk.sectionOrdinal()).isZero();
    }

    @Test
    void doesNotDoubleFenceOversizedCode() {
        String fenced = "```java\n" + "y".repeat(500) + "\n```";
        NormDoc doc = doc("Manual", section(1, "Code", code(fenced, "java")));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.CODE);
        assertThat(chunks.get(0).text()).isEqualTo(fenced);
    }

    @Test
    void splitsProseOnSentenceBoundaries() {
        String sentence = "Alpha beta gamma delta epsilon zeta eta theta iota kappa.";
        String proseText = (sentence + " ").repeat(12).strip();

        List<ChunkDraft> chunks = chunker(80)
                .chunk(doc("Manual", section(1, "Prose", prose(proseText))));

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allMatch(chunk -> chunk.kind() == ChunkKind.PROSE);
        assertThat(chunks).allMatch(chunk -> chunk.tokenCount() <= 80);
        assertThat(chunks).allMatch(chunk -> chunk.text().endsWith("."));
        assertThat(String.join(" ", chunks.stream().map(ChunkDraft::text).toList()))
                .isEqualTo(proseText);
        assertLineNumbersAreMonotonic(chunks);
    }

    @Test
    void splitsProseOnWordBoundariesWhenThereAreNoSentences() {
        String proseText = ("lorem ipsum dolor sit amet consectetur adipiscing elit ").repeat(12).strip();

        List<ChunkDraft> chunks = chunker(80)
                .chunk(doc("Manual", section(1, "Words", prose(proseText))));

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allMatch(chunk -> chunk.tokenCount() <= 80);
        assertThat(String.join(" ", chunks.stream().map(ChunkDraft::text).toList()))
                .isEqualTo(proseText);
    }

    @Test
    void neverBreaksAWordThatAloneExceedsTheBudget() {
        String longWord = "z".repeat(500);

        List<ChunkDraft> chunks = chunker(80)
                .chunk(doc("Manual", section(1, "Long", prose(longWord + " tail"))));

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).text()).isEqualTo(longWord);
        assertThat(chunks.get(1).text()).isEqualTo("tail");
    }

    @Test
    void assignsMonotonicNonOverlappingLineRanges() {
        NormDoc doc = doc("Manual",
                section(1, "Intro",
                        prose("First paragraph."),
                        prose("Second paragraph.")),
                section(2, "Details",
                        code("line1\nline2\nline3", null),
                        prose("Third paragraph.")));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSize(2);
        // Section 0: lines 1-1 and 3-3 merged into 1-3.
        assertThat(chunks.get(0).lineStart()).isEqualTo(1);
        assertThat(chunks.get(0).lineEnd()).isEqualTo(3);
        // Section 1 starts after the blank-line separator: 5-7 and 9-9.
        assertThat(chunks.get(1).lineStart()).isEqualTo(5);
        assertThat(chunks.get(1).lineEnd()).isEqualTo(9);
        assertLineNumbersAreMonotonic(chunks);
    }

    @Test
    void propagatesBlockSourceLinesAsMinAndMaxOntoAChunk() {
        NormSection section = new NormSection(1, "Intro", "anchor-intro", null, null,
                List.of(prose("First paragraph about locking."),
                        prose("Second paragraph about lock modes.")),
                List.of(),
                List.of(new NormSection.BlockSource(10, 10),
                        new NormSection.BlockSource(20, 20)));

        List<ChunkDraft> chunks = chunker(350).chunk(doc("Manual", section));

        assertThat(chunks).singleElement().satisfies(chunk -> {
            assertThat(chunk.sourceLineStart()).isEqualTo(10);
            assertThat(chunk.sourceLineEnd()).isEqualTo(20);
        });
    }

    @Test
    void mapsSplitProsePiecesInsideTheirBlockSourceRange() {
        String proseText = ("Alpha beta gamma delta epsilon zeta eta theta iota kappa. ")
                .repeat(12).strip();
        NormSection section = new NormSection(1, "Prose", "anchor-prose", null, null,
                List.of(prose(proseText)),
                List.of(),
                List.of(new NormSection.BlockSource(100, 140)));

        List<ChunkDraft> chunks = chunker(80).chunk(doc("Manual", section));

        assertThat(chunks).hasSizeGreaterThan(1);
        Integer previousStart = null;
        for (ChunkDraft chunk : chunks) {
            assertThat(chunk.sourceLineStart()).isNotNull();
            assertThat(chunk.sourceLineEnd()).isNotNull();
            assertThat(chunk.sourceLineStart()).isBetween(100, 140);
            assertThat(chunk.sourceLineEnd())
                    .isBetween(chunk.sourceLineStart(), 140);
            if (previousStart != null) {
                assertThat(chunk.sourceLineStart()).isGreaterThanOrEqualTo(previousStart);
            }
            previousStart = chunk.sourceLineStart();
        }
        assertThat(chunks.get(0).sourceLineStart()).isEqualTo(100);
        assertThat(chunks.get(chunks.size() - 1).sourceLineEnd()).isEqualTo(140);
    }

    @Test
    void keepsOversizedTablesInOneChunk() {
        StringBuilder markdown = new StringBuilder("| name | value |\n| --- | --- |\n");
        for (int i = 0; i < 30; i++) {
            markdown.append("| name-").append(i).append(" | value-").append(i).append(" |\n");
        }
        String tableText = markdown.toString().strip();

        List<ChunkDraft> chunks = chunker(80)
                .chunk(doc("Manual", section(1, "Table", table(tableText))));

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.TABLE);
        assertThat(chunks.get(0).text()).isEqualTo(tableText);
        assertThat(chunks.get(0).tokenCount()).isGreaterThan(80);
    }

    @Test
    void derivesChunkKindFromContainedBlocks() {
        StructureAwareChunker chunker = chunker(80);

        List<ChunkDraft> sameKind = chunker.chunk(doc("Manual",
                section(1, "Code", code("a", null), code("b", "java"))));
        assertThat(sameKind).hasSize(1);
        assertThat(sameKind.get(0).kind()).isEqualTo(ChunkKind.CODE);
        assertThat(sameKind.get(0).text()).isEqualTo("a\n\nb");

        List<ChunkDraft> mixedKinds = chunker.chunk(doc("Manual",
                section(1, "Mixed", prose("text"), code("c", null))));
        assertThat(mixedKinds).hasSize(1);
        assertThat(mixedKinds.get(0).kind()).isEqualTo(ChunkKind.PROSE);

        List<ChunkDraft> listChunks = chunker.chunk(doc("Manual",
                section(1, "List", list("one", "two"))));
        assertThat(listChunks).hasSize(1);
        assertThat(listChunks.get(0).kind()).isEqualTo(ChunkKind.LIST);
        assertThat(listChunks.get(0).text()).isEqualTo("- one\n- two");

        List<ChunkDraft> codeAndTable = chunker.chunk(doc("db2", "Manual",
                section(1, "Mix", code("code", null), table("| a |\n| - |"))));
        assertThat(codeAndTable).hasSize(2);
        assertThat(codeAndTable.get(0).kind()).isEqualTo(ChunkKind.CODE);
        assertThat(codeAndTable.get(1).kind()).isEqualTo(ChunkKind.TABLE);
    }

    @Test
    void keepsTablesStandaloneNextToProse() {
        List<ChunkDraft> chunks = chunker(80).chunk(doc("db2", "Manual",
                section(1, "Table", prose("Intro"), table("| A | B |\n| --- | --- |\n| 1 | 2 |"),
                        prose("Outro"))));

        assertThat(chunks).hasSize(3);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.PROSE);
        assertThat(chunks.get(1).kind()).isEqualTo(ChunkKind.TABLE);
        assertThat(chunks.get(2).kind()).isEqualTo(ChunkKind.PROSE);
        assertThat(chunks.get(1).text()).contains("| A | B |");
    }

    @Test
    void mergesTablesIntoProseForNonIbmDocs() {
        List<ChunkDraft> chunks = chunker(80).chunk(doc("Manual",
                section(1, "Table", prose("Intro"), table("| A | B |\n| --- | --- |\n| 1 | 2 |"),
                        prose("Outro"))));

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.PROSE);
        assertThat(chunks.get(0).text()).contains("Intro", "| A | B |", "Outro");
    }

    @Test
    void keepsTablesStandaloneForHlasmDocs() {
        List<ChunkDraft> chunks = chunker(80).chunk(doc("hlasm", "HLASM Language Reference",
                section(1, "Table", prose("Intro"), table("| A | B |\n| --- | --- |\n| 1 | 2 |"),
                        prose("Outro"))));

        assertThat(chunks).hasSize(3);
        assertThat(chunks.get(1).kind()).isEqualTo(ChunkKind.TABLE);
        assertThat(chunks.get(1).text()).contains("| A | B |");
    }

    @Test
    void dropsHlasmNavigationAndLegalSections() {
        NormDoc doc = doc("hlasm", "HLASM Language Reference",
                section(1, "Contents", prose("USING ........ 42")),
                section(1, "Notices", prose("Legal notice text that is not an answer.")),
                section(1, "USING", prose("The USING instruction establishes addressability.")));

        assertThat(chunker(350).chunk(doc))
                .extracting(ChunkDraft::headingPath)
                .noneMatch(path -> path.contains("Contents"))
                .noneMatch(path -> path.contains("Notices"))
                .anyMatch(path -> path.contains("USING"));
    }

    @Test
    void clampsConfiguredBudget() {
        assertThat(chunker(10).maxTokens()).isEqualTo(80);
        assertThat(chunker(350).maxTokens()).isEqualTo(350);
        assertThat(chunker(5000).maxTokens()).isEqualTo(2000);
    }

    @Test
    void mergesShortProseBlocksOfOneSectionIntoASingleChunk() {
        NormDoc doc = doc("Manual", section(1, "Intro",
                prose("Short lead-in."),
                prose("Follow-up sentence.")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).kind()).isEqualTo(ChunkKind.PROSE);
        assertThat(chunks.get(0).text()).contains("Short lead-in.", "Follow-up sentence.");
    }

    @Test
    void mergesTinyProseChunkIntoTheNextProseChunk() {
        StructureAwareChunker chunker = chunker(350);
        ChunkDraft tiny = draft(0, 2, ChunkKind.PROSE, "Short lead-in.", 1, 1, 10, 10);
        ChunkDraft body = draft(1, 2, ChunkKind.PROSE, "alpha ".repeat(80).strip(), 2, 5,
                11, 12);

        List<ChunkDraft> merged = chunker.mergeTinyProse(List.of(tiny, body));

        assertThat(merged).hasSize(1);
        ChunkDraft only = merged.get(0);
        assertThat(only.kind()).isEqualTo(ChunkKind.PROSE);
        assertThat(only.sectionOrdinal()).isEqualTo(2);
        assertThat(only.text()).startsWith("Short lead-in. alpha");
        assertThat(only.lineStart()).isEqualTo(1);
        assertThat(only.lineEnd()).isEqualTo(5);
        assertThat(only.pageFrom()).isEqualTo(10);
        assertThat(only.pageTo()).isEqualTo(12);
        assertThat(only.tokenCount()).isLessThanOrEqualTo(350);
    }

    @Test
    void mergesTinyProseChunkIntoThePreviousProseChunk() {
        StructureAwareChunker chunker = chunker(350);
        ChunkDraft body = draft(0, 2, ChunkKind.PROSE, "alpha ".repeat(80).strip(), 1, 3,
                10, 10);
        ChunkDraft tiny = draft(1, 2, ChunkKind.PROSE, "Trailing note.", 5, 5, 12, 12);

        List<ChunkDraft> merged = chunker.mergeTinyProse(List.of(body, tiny));

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).text()).endsWith("Trailing note.");
        assertThat(merged.get(0).lineStart()).isEqualTo(1);
        assertThat(merged.get(0).lineEnd()).isEqualTo(5);
        assertThat(merged.get(0).pageFrom()).isEqualTo(10);
        assertThat(merged.get(0).pageTo()).isEqualTo(12);
    }

    @Test
    void repeatedlyMergesConsecutiveTinyProseChunks() {
        List<ChunkDraft> merged = chunker(350).mergeTinyProse(List.of(
                draft(0, 0, ChunkKind.PROSE, "One.", 1, 1, null, null),
                draft(1, 0, ChunkKind.PROSE, "Two.", 2, 2, null, null),
                draft(2, 0, ChunkKind.PROSE, "Three.", 3, 3, null, null)));

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).text()).isEqualTo("One. Two. Three.");
    }

    @Test
    void neverMergesAtomicCodeTableOrListChunks() {
        StructureAwareChunker chunker = chunker(350);
        List<ChunkDraft> chunks = List.of(
                draft(0, 0, ChunkKind.PROSE, "Catalogue:", 1, 1, null, null),
                draft(1, 0, ChunkKind.CODE, "10708 XMLMODIFY scalar function", 2, 2, null, null),
                draft(2, 0, ChunkKind.TABLE, "| 42703 |", 3, 3, null, null),
                draft(3, 0, ChunkKind.LIST, "- 42703", 4, 4, null, null));

        List<ChunkDraft> merged = chunker.mergeTinyProse(chunks);

        assertThat(merged).hasSize(4);
        assertThat(merged).extracting(ChunkDraft::kind).containsExactly(
                ChunkKind.PROSE, ChunkKind.CODE, ChunkKind.TABLE, ChunkKind.LIST);
        assertThat(merged).extracting(ChunkDraft::text)
                .containsExactly("Catalogue:", "10708 XMLMODIFY scalar function", "| 42703 |",
                        "- 42703");
    }

    @Test
    void neverMergesProseAcrossASectionBoundary() {
        StructureAwareChunker chunker = chunker(350);
        ChunkDraft first = draft(0, 0, ChunkKind.PROSE, "End of section one.", 1, 1, 10, 10);
        ChunkDraft second = draft(1, 1, ChunkKind.PROSE, "Start of section two.", 2, 2, 11, 11);

        List<ChunkDraft> merged = chunker.mergeTinyProse(List.of(first, second));

        assertThat(merged).hasSize(2);
        assertThat(merged).extracting(ChunkDraft::sectionOrdinal).containsExactly(0, 1);
    }

    @Test
    void keepsShortProseOfDifferentSectionsInSeparateChunks() {
        NormDoc doc = doc("Manual",
                section(1, "One", prose("Short lead-in.")),
                section(1, "Two", prose("Short follow-up.")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks).extracting(ChunkDraft::sectionOrdinal).containsExactly(0, 1);
    }

    @Test
    void keepsSectionOrdinalsStableWhenProseIsMergedAndSectionsAreSkipped() {
        NormDoc doc = doc("Manual",
                section(1, "First", prose("alpha")),
                new NormSection(1, "Empty", "anchor-empty", null, null, List.of()),
                section(1, "Third", prose("gamma")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).extracting(ChunkDraft::ordinal).containsExactly(0, 1);
        assertThat(chunks).extracting(ChunkDraft::sectionOrdinal).containsExactly(0, 2);
        assertThat(chunks).extracting(ChunkDraft::text).containsExactly("alpha", "gamma");
    }

    @Test
    void doesNotMergeWhenTheCombinedProseWouldExceedTheBudget() {
        StructureAwareChunker chunker = chunker(80);
        ChunkDraft tiny = draft(0, 0, ChunkKind.PROSE,
                "a".repeat(4 * 70), 1, 1, null, null);
        ChunkDraft body = draft(1, 0, ChunkKind.PROSE,
                "b".repeat(4 * 40), 2, 2, null, null);

        assertThat(chunker.mergeTinyProse(List.of(tiny, body))).hasSize(2);
    }

    private static ChunkDraft draft(int ordinal, int sectionOrdinal, ChunkKind kind, String text,
            int lineStart, int lineEnd, Integer pageFrom, Integer pageTo) {
        return new ChunkDraft(ordinal, sectionOrdinal, text, TokenCounter.count(text), kind,
                "Manual > Section", lineStart, lineEnd, pageFrom, pageTo);
    }

    private static void assertLineNumbersAreMonotonic(List<ChunkDraft> chunks) {
        ChunkDraft previous = null;
        for (ChunkDraft chunk : chunks) {
            assertThat(chunk.lineStart()).isGreaterThanOrEqualTo(1);
            assertThat(chunk.lineEnd()).isGreaterThanOrEqualTo(chunk.lineStart());
            if (previous != null) {
                assertThat(chunk.lineStart()).isGreaterThanOrEqualTo(previous.lineStart());
                assertThat(chunk.lineStart()).isGreaterThanOrEqualTo(previous.lineEnd());
            }
            previous = chunk;
        }
    }

    @Test
    void doesNotEmitLayoutHeadingBlocksAsBodyText() {
        NormDoc doc = doc("db2", "Db2 Manual",
                section(1, "LOCK TABLE",
                        new NormBlock.Heading("LOCK TABLE"),
                        prose("LOCK TABLE table-name IN EXCLUSIVE MODE acquires a lock.")));

        assertThat(chunker(350).chunk(doc))
                .extracting(ChunkDraft::text)
                .allMatch(text -> !text.startsWith("LOCK TABLE LOCK TABLE"))
                .anyMatch(text -> text.contains("acquires a lock"));
    }

    @Test
    void keepsLayoutSubheadingsThatTheOutlineDoesNotName() {
        String headingText = "ROUNDED phrase";
        NormDoc doc = doc("cobol", "Enterprise COBOL Language Reference",
                section(1, "COMPUTE statement",
                        new NormBlock.Heading("COMPUTE statement"),
                        prose("The COMPUTE statement assigns the value of an arithmetic expression."),
                        new NormBlock.Heading(headingText,
                                List.of(new InlineSpan(headingText, true, false, false))),
                        prose("For a discussion of the ROUNDED phrase, see the ROUNDED phrase.")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).singleElement().satisfies(chunk -> {
            assertThat(chunk.text())
                    .doesNotContain("COMPUTE statement\n\nCOMPUTE statement")
                    .contains("ROUNDED phrase\n\nFor a discussion");
            assertThat(chunk.spans())
                    .anyMatch(span -> span.bold() && span.text().equals(headingText));
        });
    }

    @Test
    void keepsALayoutHeadingWithItsBodyWhenTheBudgetIsExceeded() {
        NormDoc doc = doc("cobol", "Enterprise COBOL Language Reference",
                section(1, "COMPUTE statement",
                        prose("alpha ".repeat(60)),
                        new NormBlock.Heading("END-COMPUTE phrase"),
                        prose("beta ".repeat(20))));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).noneMatch(chunk -> chunk.text().strip()
                .endsWith("END-COMPUTE phrase"));
        assertThat(chunks).anyMatch(chunk -> chunk.text()
                .startsWith("END-COMPUTE phrase\n\nbeta"));
    }

    @Test
    void startsANewChunkAtACatalogueEntryAndKeepsItsBody() {
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        prose("Some preceding prose that still has room in its chunk."),
                        entry("-917 BIND PACKAGE FAILED"),
                        prose("The bind fails and the package is not created.")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).text())
                .contains("preceding prose")
                .doesNotContain("-917");
        assertThat(chunks.get(1).text())
                .startsWith("-917 BIND PACKAGE FAILED")
                .contains("The bind fails and the package is not created.");
        assertThat(chunks.get(1).kind()).isEqualTo(ChunkKind.PROSE);
    }

    @Test
    void repeatsTheCatalogueEntryTitleInAnOverflowContinuation() {
        String body = ("alpha bravo charlie delta echo foxtrot ".repeat(12)).strip();
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        entry("-917 BIND PACKAGE FAILED"),
                        prose(body)));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.text()).startsWith("-917 BIND PACKAGE FAILED");
            assertThat(chunk.text().strip())
                    .as("title-only fragment: %s", chunk)
                    .isNotEqualTo("-917 BIND PACKAGE FAILED");
        });
        assertThat(chunks.get(0).text()).contains("alpha");
    }

    @Test
    void endsTheCatalogueEntryBreadcrumbAtANonBodyHeading() {
        String body = ("alpha bravo charlie delta echo foxtrot ".repeat(15)).strip();
        String links = ("Related material about binding packages and plan stability "
                + "alpha bravo charlie delta echo foxtrot ").repeat(4).strip();
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        entry("-917 BIND PACKAGE FAILED"),
                        prose(body),
                        new NormBlock.Heading("Related reference"),
                        prose(links)));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).text())
                .as("entry chunk must not carry the related-reference tail: %s", chunks.get(0))
                .startsWith("-917 BIND PACKAGE FAILED")
                .contains("alpha bravo charlie")
                .doesNotContain("Related material")
                .isNotEqualTo("-917 BIND PACKAGE FAILED");
        assertThat(chunks.get(1).text())
                .as("link chunk must not inherit the entry title: %s", chunks.get(1))
                .contains("Related material")
                .doesNotStartWith("-917 BIND PACKAGE FAILED");
    }

    @Test
    void keepsTheCatalogueEntryBreadcrumbAcrossBodyHeadings() {
        String body = ("alpha bravo charlie delta echo foxtrot ".repeat(12)).strip();
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        entry("-917 BIND PACKAGE FAILED"),
                        new NormBlock.Heading("Explanation"),
                        prose(body)));

        List<ChunkDraft> chunks = chunker(80).chunk(doc);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.text())
                .startsWith("-917 BIND PACKAGE FAILED"));
    }

    @Test
    void mergesACapsTitleContinuationHeadingIntoTheEntry() {
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        entry("-115 A PREDICATE IS INVALID"),
                        new NormBlock.Heading("BY ANY OR ALL WITHOUT A SUBQUERY"),
                        new NormBlock.Heading("Explanation"),
                        prose("A simple comparison must not be followed by a list of items.")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).singleElement().satisfies(chunk -> {
            assertThat(chunk.text())
                    .startsWith("-115 A PREDICATE IS INVALID BY ANY OR ALL WITHOUT A SUBQUERY")
                    .contains("A simple comparison must not be followed by a list of items.");
        });
    }

    @Test
    void keepsABodyLabelOutOfTheCatalogueTitle() {
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        entry("-917 BIND PACKAGE FAILED"),
                        prose("The bind fails and the package is not created."),
                        new NormBlock.Heading("SQLSTATE"),
                        prose("A body sentence follows the label.")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).singleElement().satisfies(chunk -> assertThat(chunk.text())
                .startsWith("-917 BIND PACKAGE FAILED")
                .doesNotStartWith("-917 BIND PACKAGE FAILED SQLSTATE")
                .contains("SQLSTATE")
                .contains("The bind fails and the package is not created."));
    }

    @Test
    void foldsAShortKeywordTableFragmentIntoTheEntryBody() {
        NormDoc doc = doc("db2-zos", "Db2 12 for z/OS: Codes",
                section(1, "Chapter 2. Error (-) SQL codes",
                        entry("-457 A USER-DEFINED FUNCTION CANNOT BE CALLED"),
                        prose("Those names are:"),
                        table("< >    ¬=    ¬>    ¬>\nALL    AND    ANY    BETWEEN"),
                        prose("DISTINCT SIMILAR UNKNOWN")));

        List<ChunkDraft> chunks = chunker(350).chunk(doc);

        assertThat(chunks).noneMatch(chunk -> chunk.kind() == ChunkKind.TABLE);
        assertThat(chunks).filteredOn(chunk -> chunk.text().contains("ALL")
                        && chunk.text().contains("BETWEEN"))
                .singleElement()
                .satisfies(chunk -> assertThat(chunk.text()).startsWith("-457")
                        .contains("DISTINCT SIMILAR UNKNOWN"));
    }

    @Test
    void neverMergesATinyCatalogueEntryIntoNeighbouringProse() {
        StructureAwareChunker chunker = chunker(350);
        ChunkDraft leadIn = draft(0, 0, ChunkKind.PROSE, "Short lead-in.", 1, 1, null, null);
        ChunkDraft entry = draft(1, 0, ChunkKind.PROSE,
                "-917 BIND PACKAGE FAILED The bind fails and the package is not created.",
                2, 2, null, null);

        List<ChunkDraft> merged = chunker.mergeTinyProse(List.of(leadIn, entry));

        assertThat(merged).hasSize(2);
        assertThat(merged.get(1).text()).startsWith("-917 BIND PACKAGE FAILED");
    }

    @Test
    void dropsIbmNavigationAndLegalSections() {
        NormDoc doc = doc("db2", "Db2 SQL Reference",
                section(1, "Contents", prose("LOCK TABLE ........ 42")),
                section(1, "Notices", prose("Legal notice text that is not an answer.")),
                section(1, "Index", prose("LOCK TABLE ........ 42")),
                section(1, "Statements", prose("LOCK TABLE table-name IN EXCLUSIVE MODE acquires a lock.")));

        assertThat(chunker(350).chunk(doc))
                .extracting(ChunkDraft::headingPath)
                .noneMatch(path -> path.contains("Contents"))
                .noneMatch(path -> path.contains("Notices"))
                .noneMatch(path -> path.contains("Index"))
                .anyMatch(path -> path.contains("Statements"));
    }

    @Test
    void keepsBoilerplateForNonIbmProducts() {
        NormDoc doc = doc("spring-boot", "Spring Reference",
                section(1, "Index", prose("An index page that may contain useful links.")));

        assertThat(chunker(350).chunk(doc)).isNotEmpty();
    }

    @Test
    void dropsTableOfContentsWithoutAHeading() {
        NormDoc doc = doc("db2", "Db2 Manual",
                section(1, "Page 2", prose("""
                        LOCK TABLE ........ 42
                        MERGE ........ 57
                        SELECT ........ 61
                        TRUNCATE ........ 70
                        INSERT ........ 88
                        """)));

        assertThat(chunker(350).chunk(doc)).isEmpty();
    }

    @Test
    void propagatesSectionPageRangesToEveryChunk() {
        NormSection withPages = new NormSection(1, "Locking", "anchor-locking", 412, 415,
                List.of(prose("First paragraph about locking tables. ".repeat(30)),
                        prose("Second paragraph about lock modes. ".repeat(30))));
        NormDoc doc = doc("db2", "Manual", withPages,
                new NormSection(2, "Detached", "anchor-detached", null, null,
                        List.of(prose("A section without page metadata."))));

        List<ChunkDraft> chunks = new StructureAwareChunker(properties(120)).chunk(doc);

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).filteredOn(chunk -> chunk.sectionOrdinal() == 0)
                .allMatch(chunk -> chunk.pageFrom() == 412 && chunk.pageTo() == 415);
        assertThat(chunks).filteredOn(chunk -> chunk.sectionOrdinal() == 1)
                .allMatch(chunk -> chunk.pageFrom() == null && chunk.pageTo() == null);
    }

    @Test
    void usesPerBlockPagesInsideAHugeSection() {
        NormSection section = new NormSection(1, "Statements", "anchor-statements", 49, 384,
                List.of(new NormBlock.Heading("Statements"),
                        prose("alpha ".repeat(60)),
                        prose("beta ".repeat(60)),
                        prose("gamma ".repeat(60))),
                List.of(new NormSection.BlockPage(49, 49),
                        new NormSection.BlockPage(49, 49),
                        new NormSection.BlockPage(120, 120),
                        new NormSection.BlockPage(384, 384)));

        List<ChunkDraft> chunks = chunker(80).chunk(doc("db2", "Db2 Codes", section));

        assertThat(chunks).hasSize(3);
        assertThat(chunks).extracting(ChunkDraft::text)
                .allMatch(text -> !text.contains("Statements"));
        assertThat(chunks.get(0).text()).contains("alpha");
        assertThat(chunks.get(0).pageFrom()).isEqualTo(49);
        assertThat(chunks.get(0).pageTo()).isEqualTo(49);
        assertThat(chunks.get(1).text()).contains("beta");
        assertThat(chunks.get(1).pageFrom()).isEqualTo(120);
        assertThat(chunks.get(1).pageTo()).isEqualTo(120);
        assertThat(chunks.get(2).text()).contains("gamma");
        assertThat(chunks.get(2).pageFrom()).isEqualTo(384);
        assertThat(chunks.get(2).pageTo()).isEqualTo(384);
    }

    @Test
    void usesMinAndMaxBlockPageForAMixedChunk() {
        NormSection section = new NormSection(1, "Statements", "anchor-statements", 49, 384,
                List.of(new NormBlock.Heading("Statements"),
                        prose("Alpha paragraph about locking."),
                        prose("Beta paragraph about lock modes.")),
                List.of(new NormSection.BlockPage(49, 49),
                        new NormSection.BlockPage(120, 120),
                        new NormSection.BlockPage(127, 128)));

        List<ChunkDraft> chunks = chunker(80).chunk(doc("Manual", section));

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).text()).contains("Alpha", "Beta");
        assertThat(chunks.get(0).pageFrom()).isEqualTo(120);
        assertThat(chunks.get(0).pageTo()).isEqualTo(128);
    }

    @Test
    void fallsBackToSectionPagesWhenBlockPagesAreEmpty() {
        NormSection section = new NormSection(1, "Locking", "anchor-locking", 412, 415,
                List.of(prose("Alpha paragraph about locking."),
                        prose("Beta paragraph about lock modes.")));

        List<ChunkDraft> chunks = chunker(80).chunk(doc("Manual", section));

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).pageFrom()).isEqualTo(412);
        assertThat(chunks.get(0).pageTo()).isEqualTo(415);
    }

    @Test
    void propagatesSpansThroughProseSplittingWithoutChangingTextOrHash() {
        String sentence =
                "This sentence explains the package bind process in detail and stays readable.";
        String text = String.join(" ", Collections.nCopies(80, sentence));
        int boldAt = text.indexOf("package");
        NormBlock styled = new NormBlock.Prose(text, List.of(
                InlineSpan.plain(text.substring(0, boldAt)),
                new InlineSpan("package", true, false, false),
                InlineSpan.plain(text.substring(boldAt + "package".length()))));

        List<ChunkDraft> styledChunks = chunker(350)
                .chunk(doc("Manual", section(1, "Setup", styled)));
        List<ChunkDraft> plainChunks = chunker(350)
                .chunk(doc("Manual", section(1, "Setup", prose(text))));

        assertThat(styledChunks).hasSizeGreaterThan(1);
        assertThat(styledChunks).extracting(ChunkDraft::text)
                .containsExactlyElementsOf(plainChunks.stream().map(ChunkDraft::text).toList());
        for (int i = 0; i < styledChunks.size(); i++) {
            ChunkDraft chunk = styledChunks.get(i);
            assertThat(InlineSpans.text(chunk.spans())).isEqualTo(chunk.text());
            assertThat(Hashes.sha256Hex(
                    chunk.text() + "\n" + chunk.headingPath() + "\nWidget"))
                    .isEqualTo(Hashes.sha256Hex(
                            plainChunks.get(i).text() + "\n"
                                    + plainChunks.get(i).headingPath() + "\nWidget"));
        }
        assertThat(styledChunks).anySatisfy(chunk ->
                assertThat(chunk.spans()).anyMatch(InlineSpan::bold));
    }

    @Test
    void keepsCodeSpansWhenAChunkAlsoContainsPlainProse() {
        String codeText = "  DATA DIVISION.\n"
                + "  PROCEDURE DIVISION.\n"
                + "      DISPLAY \"HI\".";
        NormBlock styledCode = new NormBlock.Code(codeText, "cobol",
                List.of(new InlineSpan(codeText, false, false, true)));

        List<ChunkDraft> chunks = chunker(350)
                .chunk(doc("Manual", section(1, "Example",
                        prose("See the following example:"), styledCode)));

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).anySatisfy(chunk -> {
            if (!chunk.text().contains("DATA DIVISION.")) {
                return;
            }
            assertThat(InlineSpans.text(chunk.spans())).isEqualTo(chunk.text());
            assertThat(chunk.spans()).anyMatch(InlineSpan::monospaced);
        });
    }
}
