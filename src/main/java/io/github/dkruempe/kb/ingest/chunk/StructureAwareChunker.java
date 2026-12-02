package io.github.dkruempe.kb.ingest.chunk;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.parse.TextNormalizer;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import org.springframework.stereotype.Component;

/**
 * Structure-aware chunker.
 *
 * <p>Rules that are not obvious from the code:
 * <ul>
 *   <li>Chunks never cross a section boundary. {@code sectionOrdinal} remains
 *       the index in {@link NormDoc#sections()} even when earlier sections are
 *       skipped because they contain no usable text.</li>
 *   <li>Code, table and list blocks are atomic: they are never split. An
 *       oversized atomic block becomes a single oversized chunk. Oversized code
 *       is fenced (unless already fenced) so the Markdown remains readable.
 *       The one exception is an oversized generated property table: it is
 *       regrouped into complete tables along property-family boundaries
 *       ({@link PropertyTableSplitter}), because a single appendix table holds
 *       hundreds of unrelated keys. IBM tables stay whole, so the IBM path is
 *       unaffected.</li>
 *   <li>Prose is split at sentence boundaries first and only then at word
 *       boundaries. A single word longer than the budget is still emitted whole.
 *       A catalogue-entry title that is still alone also keeps its first body
 *       piece even when the pair exceeds the budget, because a title-only chunk
 *       is worse than a small overshoot.</li>
 *   <li>A {@link NormBlock.CatalogEntry} starts a new chunk. Its body stays in
 *       the same chunk, and later overflow chunks repeat the title as a
 *       breadcrumb so every part of a long entry carries its code. The
 *       exception is a standalone table or oversized atomic block as the first
 *       body block; atomicity wins there. A non-body heading such as
 *       {@code Related reference} ends the entry: it flushes the entry chunk,
 *       so the following link text neither inherits the title nor shares its
 *       token budget. A title that never got a body block is kept rather than
 *       flushed as a title-only chunk. The breadcrumb is section-local, so
 *       without an outline (one section per page) a title at a page foot does
 *       not carry to the next page.</li>
 *   <li>A chunk normally packs consecutive blocks of the same kind. Mixing
 *       kinds is allowed; the resulting chunk then reports {@link ChunkKind#PROSE}
 *       because its structure is no longer homogeneous.</li>
 *   <li>A prose chunk shorter than {@link #MIN_CHUNK_TOKENS} is merged into a
 *       neighbouring prose chunk of the same section when the result still fits
 *       the budget. Tiny prose (a stray lead-in line, the tail of a split
 *       paragraph) is a weak retrieval unit. Atomic {@link ChunkKind#CODE},
 *       {@link ChunkKind#TABLE} and {@link ChunkKind#LIST} chunks are never
 *       merged, so identifier-only catalogue chunks stay intact.</li>
 *   <li>Line numbers are approximate. They simulate the normalized document as
 *       blocks separated by one blank line, starting at line 1. Prose pieces
 *       distribute the block's line span proportionally to their newline counts
 *       and never move backwards.</li>
 * </ul>
 */
@Component
public class StructureAwareChunker {

    static final int MIN_CHUNK_TOKENS = 80;
    static final int MAX_CHUNK_TOKENS = 2000;
    static final int DEFAULT_CHUNK_TOKENS = 350;

    /** Sentence end followed by whitespace; the whitespace is the separator. */
    private static final Pattern SENTENCE_SEPARATOR = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /**
     * A chunk that starts with a catalogue entry title names the entry it
     * belongs to. Such chunks are retrieval units by themselves and are never
     * folded into a neighbouring tiny prose chunk.
     */
    private static final Pattern CATALOG_ENTRY_TITLE =
            Pattern.compile("^[\\u2212-]\\d{3,5}\\s+\\S");

    private static final Set<String> IBM_PRODUCTS = Set.of(
            "db2", "db2-luw", "db2-zos", "cics", "cobol", "zos", "hlasm");

    /**
     * Headings that close a catalogue entry. Everything else inside the entry
     * body (Explanation, System action, SQLSTATE, wrapped title lines) keeps the
     * title as the breadcrumb of the following overflow chunks.
     */
    private static final Set<String> CATALOG_END_HEADINGS = Set.of(
            "related reference", "related links", "related tasks", "related information",
            "related concepts", "parent topic");

    /** Entry sub-labels that belong in the body, not in the title or heading path. */
    private static final Set<String> CATALOG_BODY_LABELS = Set.of("sqlstate", "sqlcode");

    /** A caps heading inside an entry is a wrapped title line, not a new section. */
    private static final double CATALOG_TITLE_UPPERCASE_SHARE = 0.6;

    /**
     * A very short, headerless table inside a catalogue entry is a ragged
     * keyword-list fragment, not a real IBM table. Keep it in the entry prose so
     * the list stays anchored; larger tables remain atomic.
     */
    private static final int CATALOG_TABLE_FRAGMENT_TOKENS = 12;
    private static final int CATALOG_TABLE_FRAGMENT_LINES = 3;
    private static final Set<String> BOILERPLATE_HEADINGS = Set.of(
            "contents", "notices", "trademarks", "index", "preface",
            "about this book", "bibliography");

    private final int maxTokens;
    private final boolean dropBoilerplate;

    public StructureAwareChunker(KbProperties properties) {
        int configured = properties == null || properties.getIngest() == null
                ? DEFAULT_CHUNK_TOKENS
                : properties.getIngest().getChunkTokens();
        this.maxTokens = clamp(configured, MIN_CHUNK_TOKENS, MAX_CHUNK_TOKENS);
        this.dropBoilerplate = properties == null || properties.getIngest() == null
                || properties.getIngest().isDropBoilerplate();
    }

    /** Visible for tests; the effective, clamped budget. */
    int maxTokens() {
        return maxTokens;
    }

    public List<ChunkDraft> chunk(NormDoc doc) {
        if (doc == null || doc.sections() == null || doc.sections().isEmpty()) {
            return List.of();
        }

        List<String> headingPaths = HeadingPaths.compute(doc);
        List<ChunkDraft> chunks = new ArrayList<>();
        int ordinal = 0;
        // Simulated line counter for the normalized document.
        int line = 1;

        for (int sectionIndex = 0; sectionIndex < doc.sections().size(); sectionIndex++) {
            NormSection section = doc.sections().get(sectionIndex);
            if (section == null || section.blocks() == null || section.blocks().isEmpty()) {
                continue;
            }

            List<Segment> segments = new ArrayList<>();
            List<NormBlock> blocks = section.blocks();
            List<NormSection.BlockPage> blockPages = section.blockPages();
            List<NormSection.BlockSource> blockSources = section.blockSources();
            int activeTitleIndex = -1;
            for (int blockIndex = 0; blockIndex < blocks.size(); blockIndex++) {
                NormBlock block = blocks.get(blockIndex);
                if (block == null) {
                    continue;
                }
                if (block instanceof NormBlock.Heading heading) {
                    if (isCatalogEndHeading(heading.text())) {
                        // Related links are not part of the entry body: close
                        // the entry chunk so the link text gets its own budget.
                        segments.add(new Segment("", ChunkKind.PROSE, line, line,
                                null, null, false, true));
                        activeTitleIndex = -1;
                        continue;
                    }
                    // Only a caps heading immediately after the title may be a
                    // wrapped title line. Once a body block has been seen, a
                    // later heading (SQLSTATE, INDEX, ...) is body structure.
                    if (activeTitleIndex >= 0 && isUpperCaseTitleLine(heading.text())
                            && !isCatalogBodyLabel(heading.text())) {
                        mergeIntoTitle(segments, activeTitleIndex, heading.text());
                        continue;
                    }
                    activeTitleIndex = -1;
                    String headingText = TextNormalizer.normalizeProse(heading.text());
                    if (isCatalogBodyLabel(headingText)) {
                        segments.add(new Segment(headingText, ChunkKind.PROSE, line, line,
                                null, null));
                        continue;
                    }
                    // The outline heading is already the section title and is
                    // rendered as the breadcrumb. A layout heading below that
                    // level is not in the outline, so dropping it would lose the
                    // structure of the page (for example "ROUNDED phrase").
                    if (!isSectionHeading(section, headingText)) {
                        NormSection.BlockPage headingPage = blockPages != null
                                && blockIndex < blockPages.size()
                                ? blockPages.get(blockIndex) : null;
                        int lineStart = line;
                        int lineEnd = lineStart + newlineCount(headingText);
                        line = lineEnd + 2;
                        segments.add(new Segment(headingText, ChunkKind.PROSE,
                                lineStart, lineEnd,
                                headingPage == null ? null : headingPage.pageFrom(),
                                headingPage == null ? null : headingPage.pageTo(),
                                null, null, false, false, true,
                                presentationSpans(heading.spans(), headingText)));
                    }
                    continue;
                }
                String raw = block.text();
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                int lineStart = line;
                int lineEnd = lineStart + newlineCount(raw);
                line = lineEnd + 2;
                NormSection.BlockPage blockPage = blockPages != null && blockIndex < blockPages.size()
                        ? blockPages.get(blockIndex)
                        : null;
                NormSection.BlockSource blockSource = blockSources != null
                        && blockIndex < blockSources.size() ? blockSources.get(blockIndex) : null;
                segments.add(toSegment(block, raw, lineStart, lineEnd, blockPage, blockSource));
                if (block instanceof NormBlock.CatalogEntry) {
                    activeTitleIndex = segments.size() - 1;
                } else {
                    activeTitleIndex = -1;
                }
            }

            if (segments.isEmpty()) {
                continue;
            }

            String headingPath = sectionIndex < headingPaths.size() ? headingPaths.get(sectionIndex) : "";
            if (dropBoilerplate && isBoilerplate(doc.product(), section, headingPath)) {
                continue;
            }
            // IBM products keep tables atomic (catalogue layout); generated
            // Spring property tables are regrouped by family instead.
            ordinal = emitSection(segments, sectionIndex, headingPath, section.pageFrom(),
                    section.pageTo(), chunks, ordinal, isIbmProduct(doc.product()));
        }

        return List.copyOf(chunks);
    }

    /**
     * IBM manuals repeat navigation and legal matter in every PDF: Contents,
     * Notices, Trademarks, Index, Preface, About this book, Bibliography. These
     * chunks match many query terms but never contain the answer; dropping them
     * improves precision without touching the remaining chunk text (and thus
     * without invalidating the embedding cache).
     */
    private boolean isBoilerplate(String product, NormSection section, String headingPath) {
        if (product == null || !IBM_PRODUCTS.contains(product.strip().toLowerCase(java.util.Locale.ROOT))) {
            return false;
        }
        if (section.heading() != null && BOILERPLATE_HEADINGS.contains(normalize(section.heading()))) {
            return true;
        }
        if (headingPath != null) {
            for (String segment : headingPath.split(" > ")) {
                if (BOILERPLATE_HEADINGS.contains(normalize(segment))) {
                    return true;
                }
            }
        }
        return tocLike(section);
    }

    private static boolean tocLike(NormSection section) {
        if (section.blocks() == null) {
            return false;
        }
        int lines = 0;
        int tocLines = 0;
        for (NormBlock block : section.blocks()) {
            if (block == null || block instanceof NormBlock.Heading || block.text() == null) {
                continue;
            }
            for (String line : block.text().split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                lines++;
                if (line.matches(".*\\.{5,}\\s*\\d+.*")) {
                    tocLines++;
                }
            }
        }
        return lines >= 4 && tocLines >= 3 && tocLines * 4 >= lines;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean isCatalogTableFragment(Segment part, int tokens) {
        if (tokens > CATALOG_TABLE_FRAGMENT_TOKENS) {
            return false;
        }
        long lines = part.text().lines().filter(line -> !line.isBlank()).count();
        return lines >= 2 && lines <= CATALOG_TABLE_FRAGMENT_LINES;
    }

    /**
     * True when a layout heading is already represented by the outline section
     * title. Only that duplicate is dropped; a subheading such as
     * {@code ROUNDED phrase} is body structure and must stay in the chunk.
     */
    private static boolean isSectionHeading(NormSection section, String heading) {
        String actual = normalize(heading);
        String expected = normalize(section == null ? null : section.heading());
        if (actual.isEmpty() || expected.isEmpty()) {
            return false;
        }
        return actual.equals(expected)
                || actual.startsWith(expected + " ")
                || actual.startsWith(expected + ":")
                || expected.startsWith(actual + " ");
    }

    private static boolean isCatalogBodyLabel(String text) {
        String normalized = normalize(text);
        if (normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1).strip();
        }
        return CATALOG_BODY_LABELS.contains(normalized);
    }

    private static boolean isCatalogEndHeading(String text) {
        String normalized = normalize(text);
        normalized = normalized.replaceFirst("\\s+\\d{1,4}$", "").strip();
        if (normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1).strip();
        }
        return CATALOG_END_HEADINGS.contains(normalized);
    }

    private static boolean isUpperCaseTitleLine(String text) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty() || value.length() > 200) {
            return false;
        }
        int letters = 0;
        int uppercase = 0;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (Character.isLetter(character)) {
                letters++;
                if (Character.isUpperCase(character)) {
                    uppercase++;
                }
            }
        }
        return letters > 0 && (double) uppercase / letters >= CATALOG_TITLE_UPPERCASE_SHARE;
    }

    private static void mergeIntoTitle(List<Segment> segments, int index, String text) {
        if (index < 0 || index >= segments.size()) {
            return;
        }
        Segment title = segments.get(index);
        if (!title.catalogEntry()) {
            return;
        }
        String merged = (title.text() + " " + text.strip()).strip();
        List<InlineSpan> spans = title.spans().isEmpty()
                ? List.of()
                : InlineSpans.verified(
                        InlineSpans.concat(title.spans(),
                                InlineSpans.concat(List.of(InlineSpan.plain(" ")),
                                        List.of(InlineSpan.plain(text.strip())))),
                        merged);
        segments.set(index, new Segment(merged, title.kind(), title.lineStart(), title.lineEnd(),
                title.pageFrom(), title.pageTo(), title.sourceLineStart(), title.sourceLineEnd(),
                true, false, false, spans));
    }

    private int emitSection(
            List<Segment> segments,
            int sectionOrdinal,
            String headingPath,
            Integer pageFrom,
            Integer pageTo,
            List<ChunkDraft> out,
            int ordinal,
            boolean standaloneTables) {

        Accumulator current = null;
        String activeCatalogTitle = null;
        List<Accumulator> sectionChunks = new ArrayList<>();

        for (Segment segment : segments) {
            List<Segment> parts = segment.kind() == ChunkKind.PROSE
                    && !segment.catalogEntry()
                    && !segment.catalogEntryEnd()
                    && !segment.heading()
                    ? splitProse(segment)
                    : List.of(segment);

            for (Segment part : parts) {
                int tokens = TokenCounter.count(part.text());

                if (part.catalogEntryEnd()) {
                    // Related links end the entry body: flush the entry so the
                    // following link prose gets its own budget instead of
                    // competing with the body. Consecutive link headings stay in
                    // one link chunk, and a title that never got a body block
                    // keeps the link text rather than becoming a title-only
                    // chunk.
                    if (activeCatalogTitle != null && current != null
                            && !current.onlyCatalogEntry()) {
                        sectionChunks.add(current);
                        current = null;
                    }
                    activeCatalogTitle = null;
                    continue;
                }

                // A catalogue entry title is the retrieval anchor of its body:
                // flush whatever precedes it and start a chunk with the title.
                // The body follows in the same chunk unless the budget is
                // exceeded; in that case the continuation repeats the title.
                if (part.catalogEntry()) {
                    if (current != null) {
                        sectionChunks.add(current);
                        current = null;
                    }
                    activeCatalogTitle = part.text();
                    current = new Accumulator();
                    current.add(part);
                    continue;
                }

                // A table is a structural unit. Merging it into surrounding
                // prose turns the chunk kind into PROSE and the reader loses
                // the table. Keep it standalone so the renderer can use a real
                // <table> (or a preformatted fallback for PDF column text).
                if (part.kind() == ChunkKind.TABLE && standaloneTables
                        && !(activeCatalogTitle != null
                                && isCatalogTableFragment(part, tokens))) {
                    if (current != null) {
                        sectionChunks.add(current);
                        current = null;
                    }
                    sectionChunks.add(new Accumulator(part));
                    continue;
                }

                // Generated property tables (Spring Boot appendix) are one table
                // per area with hundreds of keys. Regroup them by property family
                // so one chunk answers one key family. The header row is repeated
                // in every group, so each chunk stays a complete Markdown table.
                if (part.kind() == ChunkKind.TABLE && !standaloneTables && tokens > maxTokens) {
                    List<String> groups = PropertyTableSplitter.split(part.text(), maxTokens);
                    if (groups.size() > 1) {
                        if (current != null) {
                            sectionChunks.add(current);
                            current = null;
                        }
                        for (String group : groups) {
                            sectionChunks.add(new Accumulator(new Segment(group, ChunkKind.TABLE,
                                    part.lineStart(), part.lineEnd(), part.pageFrom(),
                                    part.pageTo())));
                        }
                        continue;
                    }
                }

                if (tokens > maxTokens) {
                    // Atomic block (or one long prose word): flush and emit alone.
                    if (current != null && current.endsWithHeading()) {
                        // A heading must not be separated from its body. Keep it
                        // with the oversized block even if that exceeds the budget.
                        Accumulator heading = current.splitTrailingHeadings();
                        if (!current.isEmpty()) {
                            sectionChunks.add(current);
                        }
                        heading.add(part);
                        sectionChunks.add(heading);
                        current = null;
                        continue;
                    }
                    if (current != null) {
                        sectionChunks.add(current);
                        current = null;
                    }
                    sectionChunks.add(new Accumulator(part));
                    continue;
                }

                if (current != null && current.tokens() + tokens > maxTokens) {
                    if (current.endsWithHeading()) {
                        // Move the trailing heading into the next chunk so it
                        // stays with the paragraph it introduces.
                        Accumulator heading = current.splitTrailingHeadings();
                        if (!current.isEmpty()) {
                            sectionChunks.add(current);
                        }
                        current = heading;
                    } else if (!current.onlyCatalogEntry()) {
                        sectionChunks.add(current);
                        current = null;
                        if (activeCatalogTitle != null) {
                            // Keep every part of a long entry retrievable by its
                            // code: the continuation starts with the entry title.
                            current = new Accumulator();
                            current.add(new Segment(activeCatalogTitle, ChunkKind.PROSE,
                                    part.lineStart(), part.lineStart(),
                                    part.pageFrom(), part.pageTo()));
                        }
                    }
                    // A title that is still alone keeps its first body piece
                    // even if the pair slightly exceeds the budget. Flushing
                    // here would emit a title-only chunk, which is exactly the
                    // fragment the entry rule exists to prevent.
                }
                if (current == null) {
                    current = new Accumulator();
                }
                current.add(part);
            }
        }

        if (current != null) {
            sectionChunks.add(current);
        }

        List<ChunkDraft> drafts = new ArrayList<>(sectionChunks.size());
        for (Accumulator sectionChunk : sectionChunks) {
            // Ordinals are assigned after the merge pass below, which can drop a
            // chunk; the placeholder is never persisted.
            drafts.add(toDraft(sectionChunk, 0, sectionOrdinal, headingPath, pageFrom, pageTo));
        }

        int nextOrdinal = ordinal;
        for (ChunkDraft draft : mergeTinyProse(drafts)) {
            out.add(renumber(draft, nextOrdinal++));
        }
        return nextOrdinal;
    }

    /**
     * Merges a prose chunk shorter than {@link #MIN_CHUNK_TOKENS} into a
     * neighbouring prose chunk of the same section, as long as the merged chunk
     * stays within {@link #maxTokens}.
     *
     * <p>Only prose is merged. {@link ChunkKind#CODE}, {@link ChunkKind#TABLE} and
     * {@link ChunkKind#LIST} are atomic by contract, and short identifier chunks
     * from code/table catalogues must remain standalone for exact hits. The helper
     * only ever receives the chunks of one section, and it additionally refuses to
     * merge across differing {@code sectionOrdinal} values, so a merge can never
     * cross a section boundary.
     *
     * <p>Package-private for tests; {@link #emitSection} calls it once per section.
     */
    List<ChunkDraft> mergeTinyProse(List<ChunkDraft> chunks) {
        List<ChunkDraft> merged = new ArrayList<>(chunks);
        int index = 0;
        while (index < merged.size()) {
            ChunkDraft chunk = merged.get(index);
            if (chunk.kind() != ChunkKind.PROSE || chunk.tokenCount() >= MIN_CHUNK_TOKENS) {
                index++;
                continue;
            }
            int previous = index - 1;
            if (previous >= 0 && mergeable(merged.get(previous), chunk)) {
                merged.set(previous, merge(merged.get(previous), chunk));
                merged.remove(index);
                index = previous;
                continue;
            }
            int next = index + 1;
            if (next < merged.size() && mergeable(chunk, merged.get(next))) {
                merged.set(index, merge(chunk, merged.get(next)));
                merged.remove(next);
                continue;
            }
            index++;
        }
        return merged;
    }

    private static boolean startsCatalogEntry(String text) {
        return text != null && CATALOG_ENTRY_TITLE.matcher(text.stripLeading()).find();
    }

    private boolean mergeable(ChunkDraft first, ChunkDraft second) {
        if (first.kind() != ChunkKind.PROSE || second.kind() != ChunkKind.PROSE) {
            return false;
        }
        if (first.sectionOrdinal() != second.sectionOrdinal()) {
            return false;
        }
        // A catalogue entry names its body. Merging it into a neighbouring
        // chunk would either bury the title or combine two unrelated entries.
        if (startsCatalogEntry(first.text()) || startsCatalogEntry(second.text())) {
            return false;
        }
        return TokenCounter.count(first.text() + " " + second.text()) <= maxTokens;
    }

    private static ChunkDraft merge(ChunkDraft first, ChunkDraft second) {
        String text = first.text() + " " + second.text();
        List<InlineSpan> spans = first.spans().isEmpty() && second.spans().isEmpty()
                ? List.of()
                : InlineSpans.verified(
                        InlineSpans.concat(first.spans(),
                                InlineSpans.concat(List.of(InlineSpan.plain(" ")),
                                        second.spans())),
                        text);
        return new ChunkDraft(
                first.ordinal(),
                first.sectionOrdinal(),
                text,
                TokenCounter.count(text),
                ChunkKind.PROSE,
                first.headingPath(),
                first.lineStart(),
                second.lineEnd(),
                minPage(first.pageFrom(), second.pageFrom()),
                maxPage(first.pageTo(), second.pageTo()),
                minPage(first.sourceLineStart(), second.sourceLineStart()),
                maxPage(first.sourceLineEnd(), second.sourceLineEnd()),
                first.presentation(),
                spans);
    }

    private static ChunkDraft renumber(ChunkDraft draft, int ordinal) {
        return new ChunkDraft(
                ordinal,
                draft.sectionOrdinal(),
                draft.text(),
                draft.tokenCount(),
                draft.kind(),
                draft.headingPath(),
                draft.lineStart(),
                draft.lineEnd(),
                draft.pageFrom(),
                draft.pageTo(),
                draft.sourceLineStart(),
                draft.sourceLineEnd(),
                draft.presentation(),
                draft.spans());
    }

    private static Integer minPage(Integer first, Integer second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return Math.min(first, second);
    }

    private static Integer maxPage(Integer first, Integer second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return Math.max(first, second);
    }

    private static boolean isIbmProduct(String product) {
        return product != null && IBM_PRODUCTS.contains(product.strip().toLowerCase(java.util.Locale.ROOT));
    }

    private ChunkDraft toDraft(
            Accumulator accumulator,
            int ordinal,
            int sectionOrdinal,
            String headingPath,
            Integer pageFrom,
            Integer pageTo) {
        String text = accumulator.text();
        return new ChunkDraft(
                ordinal,
                sectionOrdinal,
                text,
                TokenCounter.count(text),
                accumulator.kind(),
                headingPath,
                accumulator.lineStart(),
                accumulator.lineEnd(),
                accumulator.pageFrom() != null ? accumulator.pageFrom() : pageFrom,
                accumulator.pageTo() != null ? accumulator.pageTo() : pageTo,
                accumulator.sourceLineStart(),
                accumulator.sourceLineEnd(),
                null,
                accumulator.spans());
    }

    /**
     * Applies the oversized-code fence rule. Tables are already Markdown and
     * lists are left alone; only code is wrapped.
     */
    private Segment toSegment(NormBlock block, String raw, int lineStart, int lineEnd,
            NormSection.BlockPage blockPage, NormSection.BlockSource blockSource) {
        Integer pageFrom = blockPage == null ? null : blockPage.pageFrom();
        Integer pageTo = blockPage == null ? null : blockPage.pageTo();
        Integer sourceFrom = blockSource == null ? null : blockSource.lineFrom();
        Integer sourceTo = blockSource == null ? null : blockSource.lineTo();
        if (block instanceof NormBlock.Code code) {
            String text = raw;
            if (TokenCounter.count(text) > maxTokens && !text.stripLeading().startsWith("```")) {
                text = fence(text, code.language());
            }
            List<InlineSpan> spans = text.equals(raw)
                    ? presentationSpans(code.spans(), text)
                    : List.of();
            return new Segment(text, ChunkKind.CODE, lineStart, lineEnd, pageFrom, pageTo,
                    sourceFrom, sourceTo, false, false, false, spans);
        }
        if (block instanceof NormBlock.Table) {
            return new Segment(raw, ChunkKind.TABLE, lineStart, lineEnd, pageFrom, pageTo,
                    sourceFrom, sourceTo, false, false);
        }
        if (block instanceof NormBlock.ListItems) {
            return new Segment(raw, ChunkKind.LIST, lineStart, lineEnd, pageFrom, pageTo,
                    sourceFrom, sourceTo, false, false);
        }
        if (block instanceof NormBlock.CatalogEntry) {
            return new Segment(raw, ChunkKind.PROSE, lineStart, lineEnd, pageFrom, pageTo,
                    sourceFrom, sourceTo, true, false, false,
                    presentationSpans(block.spans(), raw));
        }
        return new Segment(raw, ChunkKind.PROSE, lineStart, lineEnd, pageFrom, pageTo,
                sourceFrom, sourceTo, false, false, false,
                presentationSpans(block.spans(), raw));
    }

    /**
     * Returns the spans only when the block actually carries style information
     * and the spans reproduce the text exactly. This keeps plain blocks free of
     * redundant single-span lists.
     */
    private static List<InlineSpan> presentationSpans(List<InlineSpan> spans, String text) {
        if (spans == null || spans.isEmpty()) {
            return List.of();
        }
        return InlineSpans.verified(spans, text);
    }

    private static String fence(String text, String language) {
        String lang = language == null ? "" : language.strip();
        int whitespace = lang.indexOf(' ');
        if (whitespace > 0) {
            lang = lang.substring(0, whitespace);
        }
        lang = lang.replace("`", "");
        return "```" + lang + "\n" + text.strip() + "\n```";
    }

    /**
     * Splits one prose block into pieces that fit the budget where possible.
     * Sentences keep their original separating whitespace, so paragraph breaks
     * survive and the concatenation of all pieces equals the original text
     * (modulo trimming at chunk edges).
     */
    private List<Segment> splitProse(Segment block) {
        if (block.catalogEntry()) {
            // The title is the entry's anchor; it must not lose its marker or
            // be split away from the chunk start.
            return List.of(block);
        }
        String text = block.text().strip();
        List<String> pieces = splitText(text);
        if (pieces.isEmpty()) {
            return List.of();
        }
        int baseOffset = Math.max(0, block.text().indexOf(text));

        if (pieces.size() == 1) {
            String piece = pieces.get(0);
            List<InlineSpan> spans = presentationSpans(
                    InlineSpans.slice(block.spans(), baseOffset,
                            baseOffset + text.length()),
                    piece);
            return List.of(new Segment(piece, ChunkKind.PROSE, block.lineStart(),
                    block.lineEnd(), block.pageFrom(), block.pageTo(), block.sourceLineStart(),
                    block.sourceLineEnd(), false, false, false, spans));
        }

        int totalNewlines = newlineCount(text);
        int[] boundaries = new int[pieces.size()];
        int cumulative = 0;
        for (int i = 0; i < pieces.size(); i++) {
            cumulative += newlineCount(pieces.get(i));
            boundaries[i] = i == pieces.size() - 1
                    ? totalNewlines
                    // At least one line per boundary, proportional to newlines.
                    : Math.min(totalNewlines, Math.max(cumulative, i + 1));
        }

        List<Segment> result = new ArrayList<>(pieces.size());
        int previousBoundary = 0;
        int cursor = 0;
        int previousSourceEnd = -1;
        for (int i = 0; i < pieces.size(); i++) {
            int start = block.lineStart() + previousBoundary;
            int end = block.lineStart() + boundaries[i];
            if (end < start) {
                end = start;
            }
            int pieceStart = text.indexOf(pieces.get(i), cursor);
            if (pieceStart < 0) {
                pieceStart = cursor;
            }
            int pieceEnd = Math.min(text.length(), pieceStart + pieces.get(i).length());
            cursor = pieceEnd;
            Integer[] source = sourceSlice(block, text.length(), pieceStart, pieceEnd);
            if (source[0] != null && source[1] != null) {
                Integer to = block.sourceLineEnd();
                int sourceStart = source[0];
                if (previousSourceEnd >= 0 && to != null) {
                    sourceStart = Math.max(sourceStart, Math.min(to, previousSourceEnd + 1));
                }
                int sourceEnd = Math.max(sourceStart, source[1]);
                source[0] = sourceStart;
                source[1] = sourceEnd;
                previousSourceEnd = sourceEnd;
            }
            List<InlineSpan> spans = presentationSpans(
                    InlineSpans.slice(block.spans(), baseOffset + pieceStart,
                            baseOffset + pieceEnd),
                    pieces.get(i));
            result.add(new Segment(pieces.get(i), ChunkKind.PROSE, start, end,
                    block.pageFrom(), block.pageTo(), source[0], source[1], false, false, false,
                    spans));
            previousBoundary = boundaries[i];
        }
        return result;
    }

    /**
     * Maps a character range inside one prose block onto the block's source
     * line range. The mapping is proportional because the parser normalizes
     * soft-wrapped prose into one line. It is only a jump target; the viewer
     * still shows the real source lines.
     */
    private static Integer[] sourceSlice(Segment block, int textLength, int charStart,
            int charEnd) {
        Integer from = block.sourceLineStart();
        Integer to = block.sourceLineEnd();
        if (from == null || to == null) {
            return new Integer[] {null, null};
        }
        if (textLength <= 0 || to <= from) {
            return new Integer[] {from, to};
        }
        int start = from + (int) Math.floor((double) (to - from) * charStart / textLength);
        int end = from + (int) Math.ceil((double) (to - from) * charEnd / textLength);
        start = Math.max(from, Math.min(to, start));
        end = Math.max(start, Math.min(to, end));
        return new Integer[] {start, end};
    }

    private List<String> splitText(String text) {
        List<String> pieces = new ArrayList<>();
        StringBuilder current = null;
        int currentTokens = 0;

        for (Sentence sentence : sentences(text)) {
            String sentenceText = sentence.text();
            int sentenceTokens = TokenCounter.count(sentenceText);
            if (sentenceTokens == 0) {
                continue;
            }

            if (currentTokens > 0 && currentTokens + sentenceTokens > maxTokens) {
                pieces.add(current.toString().strip());
                current = null;
                currentTokens = 0;
            }

            if (sentenceTokens <= maxTokens) {
                current = appendSentence(current, sentence);
                currentTokens += sentenceTokens;
                continue;
            }

            // The sentence alone is too long: fall back to word boundaries.
            for (String word : WHITESPACE.split(sentenceText)) {
                if (word.isEmpty()) {
                    continue;
                }
                int wordTokens = TokenCounter.count(word);
                if (currentTokens > 0 && currentTokens + wordTokens > maxTokens) {
                    pieces.add(current.toString().strip());
                    current = null;
                    currentTokens = 0;
                }
                if (current == null) {
                    current = new StringBuilder(word);
                } else {
                    current.append(' ').append(word);
                }
                currentTokens += wordTokens;
            }
        }

        if (current != null && !current.toString().isBlank()) {
            pieces.add(current.toString().strip());
        }
        return pieces;
    }

    private static StringBuilder appendSentence(StringBuilder current, Sentence sentence) {
        if (current == null) {
            return new StringBuilder(sentence.text());
        }
        String separator = sentence.separator();
        if (separator == null || separator.isEmpty()) {
            separator = " ";
        }
        return current.append(separator).append(sentence.text());
    }

    private static List<Sentence> sentences(String text) {
        List<Sentence> result = new ArrayList<>();
        Matcher matcher = SENTENCE_SEPARATOR.matcher(text);
        int last = 0;
        String separator = "";
        while (matcher.find()) {
            String sentence = text.substring(last, matcher.start()).strip();
            if (!sentence.isEmpty()) {
                result.add(new Sentence(separator, sentence));
            }
            separator = matcher.group();
            last = matcher.end();
        }
        String tail = text.substring(last).strip();
        if (!tail.isEmpty()) {
            result.add(new Sentence(separator, tail));
        }
        return result;
    }

    private static int newlineCount(String text) {
        if (text == null) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record Segment(String text, ChunkKind kind, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer sourceLineStart, Integer sourceLineEnd,
            boolean catalogEntry, boolean catalogEntryEnd, boolean heading,
            List<InlineSpan> spans) {

        private Segment {
            spans = spans == null ? List.of() : List.copyOf(spans);
        }

        private Segment(String text, ChunkKind kind, int lineStart, int lineEnd,
                Integer pageFrom, Integer pageTo, Integer sourceLineStart, Integer sourceLineEnd,
                boolean catalogEntry, boolean catalogEntryEnd) {
            this(text, kind, lineStart, lineEnd, pageFrom, pageTo, sourceLineStart, sourceLineEnd,
                    catalogEntry, catalogEntryEnd, false, List.of());
        }

        private Segment(String text, ChunkKind kind, int lineStart, int lineEnd,
                Integer pageFrom, Integer pageTo) {
            this(text, kind, lineStart, lineEnd, pageFrom, pageTo, null, null, false, false,
                    false, List.of());
        }

        private Segment(String text, ChunkKind kind, int lineStart, int lineEnd,
                Integer pageFrom, Integer pageTo, boolean catalogEntry) {
            this(text, kind, lineStart, lineEnd, pageFrom, pageTo, null, null, catalogEntry, false,
                    false, List.of());
        }

        private Segment(String text, ChunkKind kind, int lineStart, int lineEnd,
                Integer pageFrom, Integer pageTo, boolean catalogEntry, boolean catalogEntryEnd) {
            this(text, kind, lineStart, lineEnd, pageFrom, pageTo, null, null, catalogEntry,
                    catalogEntryEnd, false, List.of());
        }
    }

    private record Sentence(String separator, String text) {
    }

    /** Text plus line span of one block or one prose piece. */
    private static final class Accumulator {

        private final List<Segment> segments = new ArrayList<>();
        private final EnumSet<ChunkKind> kinds = EnumSet.noneOf(ChunkKind.class);
        private int tokens;
        private Integer pageFrom;
        private Integer pageTo;
        private Integer sourceLineStart;
        private Integer sourceLineEnd;

        private Accumulator() {
        }

        private Accumulator(Segment segment) {
            add(segment);
        }

        private void add(Segment segment) {
            segments.add(segment);
            accumulate(segment);
        }

        private void accumulate(Segment segment) {
            kinds.add(segment.kind());
            tokens += TokenCounter.count(segment.text());
            if (segment.pageFrom() != null) {
                pageFrom = pageFrom == null ? segment.pageFrom() : Math.min(pageFrom, segment.pageFrom());
            }
            if (segment.pageTo() != null) {
                pageTo = pageTo == null ? segment.pageTo() : Math.max(pageTo, segment.pageTo());
            }
            if (segment.sourceLineStart() != null) {
                sourceLineStart = sourceLineStart == null ? segment.sourceLineStart()
                        : Math.min(sourceLineStart, segment.sourceLineStart());
            }
            if (segment.sourceLineEnd() != null) {
                sourceLineEnd = sourceLineEnd == null ? segment.sourceLineEnd()
                        : Math.max(sourceLineEnd, segment.sourceLineEnd());
            }
        }

        private boolean isEmpty() {
            return segments.isEmpty();
        }

        private boolean endsWithHeading() {
            return !segments.isEmpty() && segments.get(segments.size() - 1).heading();
        }

        /**
         * Removes the trailing heading segments and returns them in a new
         * accumulator. The caller flushes the remaining body and continues with
         * the returned heading, so a heading never sits at the end of a chunk
         * while its body starts the next one.
         */
        private Accumulator splitTrailingHeadings() {
            List<Segment> headings = new ArrayList<>();
            while (!segments.isEmpty() && segments.get(segments.size() - 1).heading()) {
                headings.add(0, segments.remove(segments.size() - 1));
            }
            reset();
            for (Segment segment : segments) {
                accumulate(segment);
            }
            Accumulator result = new Accumulator();
            for (Segment heading : headings) {
                result.add(heading);
            }
            return result;
        }

        private void reset() {
            kinds.clear();
            tokens = 0;
            pageFrom = null;
            pageTo = null;
            sourceLineStart = null;
            sourceLineEnd = null;
        }

        private Integer sourceLineStart() {
            return sourceLineStart;
        }

        private Integer sourceLineEnd() {
            return sourceLineEnd;
        }

        private Integer pageFrom() {
            return pageFrom;
        }

        private Integer pageTo() {
            return pageTo;
        }

        private int tokens() {
            return tokens;
        }

        private boolean onlyCatalogEntry() {
            return segments.size() == 1 && segments.get(0).catalogEntry();
        }

        private int lineStart() {
            return segments.get(0).lineStart();
        }

        private int lineEnd() {
            return segments.get(segments.size() - 1).lineEnd();
        }

        private ChunkKind kind() {
            return kinds.size() == 1 ? kinds.iterator().next() : ChunkKind.PROSE;
        }

        private String text() {
            StringBuilder text = new StringBuilder();
            Segment previous = null;
            for (Segment segment : segments) {
                if (previous != null) {
                    text.append(separator(previous, segment));
                }
                text.append(segment.text());
                previous = segment;
            }
            return text.toString().strip();
        }

        /**
         * Prose pieces are continuations of the same paragraph and are joined
         * with a space. A layout heading is a separate line and gets a blank
         * line on both sides so that the renderer keeps it as its own
         * paragraph. Mixed block kinds already use "\n\n".
         */
        private String separator(Segment previous, Segment current) {
            if (previous.heading() || current.heading()) {
                return "\n\n";
            }
            return kinds.size() == 1 && kinds.contains(ChunkKind.PROSE) ? " " : "\n\n";
        }

        /**
         * Presentation-only spans for the assembled chunk text. The result is
         * verified against {@link #text()}: any drift drops the styles instead
         * of changing what the reader displays.
         */
        private List<InlineSpan> spans() {
            if (segments.stream().allMatch(segment -> segment.spans().isEmpty())) {
                return List.of();
            }
            List<InlineSpan> joined = List.of();
            Segment previous = null;
            for (Segment segment : segments) {
                if (previous != null) {
                    joined = InlineSpans.concat(joined,
                            List.of(InlineSpan.plain(separator(previous, segment))));
                }
                // Segments without styles (for example a plain prose neighbour
                // of a CODE block) still have to contribute their text; otherwise
                // the verification below fails and the whole chunk loses its
                // span information.
                joined = InlineSpans.concat(joined, segment.spans().isEmpty()
                        ? List.of(InlineSpan.plain(segment.text()))
                        : segment.spans());
                previous = segment;
            }
            return InlineSpans.verified(InlineSpans.strip(joined), text());
        }
    }
}
