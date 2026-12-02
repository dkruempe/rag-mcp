package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parser for text-based PDF documents.
 *
 * <p>If the PDF has a usable outline, its bookmarks become hierarchical
 * sections (see {@link PdfOutlineParser}); otherwise each usable page becomes
 * one level-1 section named {@code "Page N"}. Text is extracted with
 * {@link PDFTextStripper} in positional (top-to-bottom, left-to-right) order,
 * or with {@link PdfLayoutExtractor} when {@code kb.ingest.pdf-layout} is
 * enabled. Repeated running headers and footers are removed in both paths
 * before blocks are built.</p>
 *
 * <p>Pages with fewer than {@value #MIN_PAGE_CHARACTERS} non-whitespace
 * characters are treated as scanned/image-only and skipped, but the original
 * page numbers are kept. A PDF with no usable page at all is rejected.</p>
 *
 * <p>Stateless and therefore safe to share between threads.</p>
 */
@Component
public class PdfDocumentParser implements DocumentParser {

    private static final Logger log = LoggerFactory.getLogger(PdfDocumentParser.class);

    private final boolean pdfLayout;

    public PdfDocumentParser() {
        this(false);
    }

    @Autowired
    public PdfDocumentParser(KbProperties properties) {
        this(properties != null && properties.getIngest() != null
                && properties.getIngest().isPdfLayout());
    }

    PdfDocumentParser(boolean pdfLayout) {
        this.pdfLayout = pdfLayout;
    }

    /** Pages with less extractable text are considered scanned. */
    static final int MIN_PAGE_CHARACTERS = 100;

    /** A short band line without a page number must be very short to be furniture. */
    private static final int FOOTER_FURNITURE_MAX_WORDS_WITHOUT_PAGE_NUMBER = 2;

    private static final int FOOTER_FURNITURE_MAX_LENGTH_WITHOUT_PAGE_NUMBER = 24;

    /** Running headers/footers are only detected in documents with at least this many pages. */
    private static final int MIN_PAGES_FOR_HEADER_DETECTION = 3;

    /** A line must occur at least this often before it is treated as running text. */
    private static final int MIN_OCCURRENCES_FOR_HEADER_DETECTION = 3;

    /** Page numbers vary from page to page and must not defeat repetition detection. */
    private static final Pattern LEADING_PAGE_NUMBER = Pattern.compile("^\\d{1,5}\\s+");

    private static final Pattern TRAILING_PAGE_NUMBER = Pattern.compile("\\s+\\d{1,5}$");

    /** IBM running footer: page number, title, and a Last updated stamp. */
    private static final Pattern LAST_UPDATED_FOOTER = Pattern.compile(
            "(?i)^\\d{1,5}\\s+.*\\(last updated: \\d{4}-\\d{2}-\\d{2}\\)$");

    /** A leading footnote marker followed by a reference verb is content. */
    private static final Pattern LEADING_FOOTNOTE_REFERENCE = Pattern.compile(
            "(?i)^\\d{1,3}\\s+(?:see|refer(?:\\s+to)?|compare|cf\\.?)\\b.*");

    /** "1 See page 5" / "2 See note 7" / "3 See appendix 5" is content. */
    private static final Pattern REFERENCE_SUFFIX = Pattern.compile(
            "(?i)\\b(?:see|on|in|at|refer\\s+to|compare|cf\\.?)\\s+"
                    + "\\p{L}+\\s+\\d{1,5}\\s*$");

    /** A bottom-margin line is only removed when it looks like running furniture. */
    private static final int FOOTER_FURNITURE_MAX_LENGTH = 80;

    private static final int FOOTER_FURNITURE_MAX_WORDS = 8;

    @Override
    public boolean supports(String mime, String uri) {
        String normalizedMime = baseMime(mime);
        if ("application/pdf".equals(normalizedMime)) {
            return true;
        }
        return endsWithIgnoringQuery(uri, ".pdf");
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        try (PDDocument pdf = Loader.loadPDF(raw.content())) {
            String title = resolveTitle(pdf, candidate);
            int pageCount = pdf.getNumberOfPages();

            List<List<NormBlock>> pageBlocks;
            Map<Integer, Integer> pageExtents = Map.of();
            if (pdfLayout) {
                LayoutBlocks layout = layoutPageBlocks(pdf);
                pageBlocks = layout.pages();
                pageExtents = layout.pageExtents();
            } else {
                List<String> pageTexts = new ArrayList<>(pageCount);
                for (int page = 1; page <= pageCount; page++) {
                    pageTexts.add(extractPage(pdf, page));
                }

                List<List<String>> pageLines = splitIntoLines(pageTexts);
                Set<String> runningLines = detectRepeatedHeaderFooterLines(pageLines);
                if (!runningLines.isEmpty()) {
                    pageLines = removeRepeatedHeaderFooterLines(pageLines, runningLines);
                }
                pageBlocks = pageBlocks(pageLines);
            }
            List<NormSection> sections = splitCatalogEntrySections(attachBlockPages(
                    buildSections(pdf, title, pageBlocks, pageExtents), pageBlocks, pageExtents));

            if (sections.stream().noneMatch(section -> !section.blocks().isEmpty())) {
                throw new MalformedDocumentException("PDF contains no extractable text (scanned?)");
            }

            String uri = candidate != null && candidate.uri() != null ? candidate.uri() : raw.uri();
            return new NormDoc(
                    candidate == null ? null : candidate.externalId(),
                    uri,
                    title,
                    firstNonBlank(candidate == null ? null : candidate.product(),
                            config == null ? null : config.product()),
                    firstNonBlank(candidate == null ? null : candidate.productVersion(),
                            config == null ? null : config.version()),
                    firstNonBlank(candidate == null ? null : candidate.lang(),
                            config == null ? null : config.lang()),
                    null,
                    "application/pdf",
                    sections);
        } catch (MalformedDocumentException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new MalformedDocumentException("Failed to parse PDF: " + ex.getMessage(), ex);
        }
    }

    private String extractPage(PDDocument pdf, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(true);
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(pdf);
    }

    /**
     * Splits every page into paragraph blocks. Scanned pages keep an empty
     * block list so that the page numbering stays intact.
     *
     * <p>A merged table can span pages. It is stored on its first page, but
     * the returned page extents remember the last page so that a {@code
     * "Page N"} fallback section can still cite the whole table.</p>
     */
    private LayoutBlocks layoutPageBlocks(PDDocument pdf) throws IOException {
        PdfLayoutExtractor extractor = new PdfLayoutExtractor();
        List<PdfPage> extractedPages = removeRepeatedHeaderFooterLines(extractor.extract(pdf), pdf);
        List<PdfPage> usablePages = new ArrayList<>(extractedPages.size());
        for (PdfPage page : extractedPages) {
            List<String> lines = new ArrayList<>(page.lines().size());
            for (PdfLine line : page.lines()) {
                lines.add(line.text());
            }
            String pageText = String.join("\n", lines);
            if (countNonWhitespace(pageText) >= MIN_PAGE_CHARACTERS) {
                usablePages.add(page);
            }
        }
        List<PdfBlock> blocks = extractor.classify(usablePages);
        List<List<NormBlock>> pages = new ArrayList<>(pdf.getNumberOfPages());
        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
            pages.add(new ArrayList<>());
        }
        Map<Integer, Integer> pageExtents = new HashMap<>();
        for (PdfBlock block : blocks) {
            int page = block.pageFrom();
            if (page < 1 || page > pages.size()) {
                log.debug("Skipping PDF block on out-of-range page {}-{} ({})",
                        block.pageFrom(), block.pageTo(), block.kind());
                continue;
            }
            NormBlock norm = toNormBlock(block);
            if (norm != null) {
                pages.get(page - 1).add(norm);
            }
            if (block.kind() == PdfBlockKind.TABLE && block.pageTo() > page) {
                pageExtents.merge(page, block.pageTo(), Math::max);
            }
        }
        List<List<NormBlock>> immutablePages = new ArrayList<>(pages.size());
        for (List<NormBlock> pageBlocks : pages) {
            immutablePages.add(List.copyOf(pageBlocks));
        }
        return new LayoutBlocks(List.copyOf(immutablePages), Map.copyOf(pageExtents));
    }

    private record LayoutBlocks(List<List<NormBlock>> pages, Map<Integer, Integer> pageExtents) {
    }

    private static NormBlock toNormBlock(PdfBlock block) {
        String text = block.text() == null ? "" : block.text();
        if (text.isBlank()) {
            return null;
        }
        return switch (block.kind()) {
            case CODE -> new NormBlock.Code(text, "text", block.spans());
            case SYNTAX -> new NormBlock.Code(text, "cobol-syntax", block.spans());
            case TABLE -> new NormBlock.Table(text);
            case LIST -> new NormBlock.ListItems(text.lines()
                    .map(line -> line.replaceFirst("^\\s*-\\s*", ""))
                    .filter(line -> !line.isBlank())
                    .toList());
            case HEADING -> new NormBlock.Heading(TextNormalizer.normalizeProse(text),
                    presentationSpans(block.spans(), TextNormalizer.normalizeProse(text)));
            case CATALOG_ENTRY -> new NormBlock.CatalogEntry(
                    TextNormalizer.normalizeProse(text),
                    presentationSpans(block.spans(),
                            TextNormalizer.normalizeProse(text)));
            case CAPTION, PROSE -> new NormBlock.Prose(
                    TextNormalizer.normalizeProse(text),
                    presentationSpans(block.spans(),
                            TextNormalizer.normalizeProse(text)));
        };
    }

    private static List<InlineSpan> presentationSpans(List<InlineSpan> spans, String text) {
        if (spans == null || spans.isEmpty()) {
            return List.of();
        }
        return InlineSpans.verified(spans, text);
    }

    private List<List<NormBlock>> pageBlocks(List<List<String>> pageLines) {
        List<List<NormBlock>> pageBlocks = new ArrayList<>(pageLines.size());
        for (List<String> lines : pageLines) {
            String pageText = String.join("\n", lines);
            if (countNonWhitespace(pageText) < MIN_PAGE_CHARACTERS) {
                pageBlocks.add(List.of());
                continue;
            }
            pageBlocks.add(paragraphs(pageText));
        }
        return pageBlocks;
    }

    private List<NormSection> buildSections(
            PDDocument pdf, String title, List<List<NormBlock>> pageBlocks,
            Map<Integer, Integer> pageExtents) {

        List<PdfOutlineParser.OutlineEntry> entries = PdfOutlineParser.readEntries(pdf);
        if (!entries.isEmpty()) {
            List<NormSection> outlineSections =
                    PdfOutlineParser.toSections(entries, title, pageBlocks.size(), pageBlocks);
            if (!outlineSections.isEmpty()) {
                return outlineSections;
            }
        }
        return pageSections(pageBlocks, pageExtents);
    }

    /**
     * Attaches the physical page range of each block to its section.
     *
     * <p>Outline sections can span hundreds of pages, so the section page
     * range is useless for a citation link. The section assembler reuses the
     * same {@link NormBlock} instances that were placed on a page, therefore an
     * identity map resolves every block without changing the assembler. Blocks
     * without a recorded page fall back to the section range.</p>
     */
    private static List<NormSection> attachBlockPages(
            List<NormSection> sections,
            List<List<NormBlock>> pageBlocks,
            Map<Integer, Integer> pageExtents) {

        Map<NormBlock, NormSection.BlockPage> pagesByBlock = new IdentityHashMap<>();
        for (int page = 1; page <= pageBlocks.size(); page++) {
            NormSection.BlockPage blockPage = new NormSection.BlockPage(
                    page, pageExtents.getOrDefault(page, page));
            for (NormBlock block : pageBlocks.get(page - 1)) {
                pagesByBlock.put(block, blockPage);
            }
        }

        List<NormSection> sectionsWithPages = new ArrayList<>(sections.size());
        for (NormSection section : sections) {
            List<NormSection.BlockPage> blockPages = new ArrayList<>(section.blocks().size());
            for (NormBlock block : section.blocks()) {
                NormSection.BlockPage blockPage = pagesByBlock.get(block);
                blockPages.add(blockPage != null
                        ? blockPage
                        : new NormSection.BlockPage(section.pageFrom(), section.pageTo()));
            }
            sectionsWithPages.add(new NormSection(
                    section.level(),
                    section.heading(),
                    section.anchor(),
                    section.pageFrom(),
                    section.pageTo(),
                    section.blocks(),
                    blockPages));
        }
        return List.copyOf(sectionsWithPages);
    }

    /**
     * Splits every section that contains catalogue entries into one section per
     * entry.
     *
     * <p>The Db2 codes catalog prints hundreds of entries inside one chapter
     * bookmark, so the outline section is {@code "Chapter 2. ..."} for all of
     * them and {@code sectionOrdinal}/{@code headingPath} cannot tell two
     * entries apart. This pass runs on the finished sections and leaves the
     * chunker untouched: the chunker already starts a new chunk at every
     * {@link NormBlock.CatalogEntry}, and chunks never cross a section boundary,
     * so the chunk count stays the same. Only the heading level, the anchor and
     * the page range become entry-precise.
     *
     * <p>Content before the first entry stays in the original section. Every
     * entry owns a section from its title block up to the next entry (or the end
     * of the parent). If the parent starts with an entry, an empty placeholder
     * keeps it on the level stack: {@code HeadingPaths} needs the ancestor or
     * the chapter would disappear from the path. The placeholder has no blocks,
     * so it produces no chunk and no stored section.
     */
    private static List<NormSection> splitCatalogEntrySections(List<NormSection> sections) {
        List<NormSection> split = new ArrayList<>(sections.size());
        for (int index = 0; index < sections.size(); index++) {
            split.addAll(splitCatalogEntrySection(sections.get(index), index));
        }
        return List.copyOf(split);
    }

    private static List<NormSection> splitCatalogEntrySection(NormSection section, int sectionIndex) {
        List<NormBlock> blocks = section.blocks();
        List<Integer> entryStarts = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i) instanceof NormBlock.CatalogEntry) {
                entryStarts.add(i);
            }
        }
        if (entryStarts.isEmpty()) {
            return List.of(section);
        }

        List<NormSection> parts = new ArrayList<>(entryStarts.size() + 1);
        int firstEntry = entryStarts.get(0);
        if (firstEntry > 0) {
            parts.add(sliceSection(section, 0, firstEntry, section.level(),
                    section.heading(), section.anchor()));
        } else if (!section.heading().isBlank()) {
            // Empty chapter placeholder: keeps the ancestor in HeadingPaths.
            parts.add(new NormSection(section.level(), section.heading(), section.anchor(),
                    section.pageFrom(), section.pageTo(), List.of(), List.of()));
        }

        int entryLevel = Math.min(6, section.level() + 1);
        String parentAnchor = section.anchor() == null || section.anchor().isBlank()
                ? "section-" + sectionIndex
                : section.anchor();
        for (int i = 0; i < entryStarts.size(); i++) {
            int from = entryStarts.get(i);
            int to = i + 1 < entryStarts.size() ? entryStarts.get(i + 1) : blocks.size();
            parts.add(sliceSection(section, from, to, entryLevel,
                    blocks.get(from).text(), parentAnchor + "-entry-" + (i + 1)));
        }
        return parts;
    }

    /**
     * Copies a block range of a section into a new section. {@code blockPages}
     * is sliced in parallel so that every block keeps its own page range; if the
     * two lists are not aligned (defensive, sections built without pages), the
     * slice falls back to the section page range.
     */
    private static NormSection sliceSection(NormSection section, int from, int to, int level,
            String heading, String anchor) {
        List<NormBlock> blocks = section.blocks().subList(from, to);
        List<NormSection.BlockPage> blockPages = section.blockPages().size() == section.blocks().size()
                ? section.blockPages().subList(from, to)
                : List.of();

        Integer pageFrom = null;
        Integer pageTo = null;
        for (NormSection.BlockPage blockPage : blockPages) {
            if (blockPage == null) {
                continue;
            }
            if (blockPage.pageFrom() != null) {
                pageFrom = pageFrom == null
                        ? blockPage.pageFrom()
                        : Math.min(pageFrom, blockPage.pageFrom());
            }
            if (blockPage.pageTo() != null) {
                pageTo = pageTo == null
                        ? blockPage.pageTo()
                        : Math.max(pageTo, blockPage.pageTo());
            }
        }
        return new NormSection(
                level,
                heading,
                anchor,
                pageFrom != null ? pageFrom : section.pageFrom(),
                pageTo != null ? pageTo : section.pageTo(),
                blocks,
                blockPages);
    }

    /** Fallback: one level-1 section per usable page. */
    private List<NormSection> pageSections(
            List<List<NormBlock>> pageBlocks, Map<Integer, Integer> pageExtents) {
        List<NormSection> sections = new ArrayList<>();
        for (int page = 1; page <= pageBlocks.size(); page++) {
            List<NormBlock> blocks = pageBlocks.get(page - 1);
            if (blocks.isEmpty()) {
                continue;
            }
            int pageTo = Math.max(page, pageExtents.getOrDefault(page, page));
            sections.add(new NormSection(1, "Page " + page, "page-" + page, page, pageTo, blocks));
        }
        return sections;
    }

    private String resolveTitle(PDDocument pdf, IngestCandidate candidate) {
        String infoTitle = pdf.getDocumentInformation() == null
                ? null
                : pdf.getDocumentInformation().getTitle();
        String normalized = TextNormalizer.normalizeProse(capTitle(infoTitle));
        if (!normalized.isEmpty()) {
            return capTitle(normalized);
        }
        return capTitle(candidate == null ? null : candidate.title());
    }

    /** Caps foreign title text before normalization and in the index. */
    private static String capTitle(String title) {
        return PdfOutlineParser.truncateToCodePoints(title,
                PdfOutlineParser.MAX_TITLE_LENGTH);
    }

    // ------------------------------------------------------------------
    // Running header/footer removal
    // ------------------------------------------------------------------

    private List<List<String>> splitIntoLines(List<String> pageTexts) {
        List<List<String>> pages = new ArrayList<>(pageTexts.size());
        for (String text : pageTexts) {
            pages.add(new ArrayList<>(Arrays.asList(text.split("\\R", -1))));
        }
        return pages;
    }

    /**
     * Counts how often the normalized first and last non-empty line of a page
     * occur. Page numbers are ignored when comparing, because running
     * headers/footers commonly alternate between the document title and the
     * chapter title, each followed or preceded by the page number. Lines
     * present on at least half of the pages (and at least three times) are
     * considered running headers/footers.
     */
    private Set<String> detectRepeatedHeaderFooterLines(List<List<String>> pageLines) {
        if (pageLines.size() < MIN_PAGES_FOR_HEADER_DETECTION) {
            return Set.of();
        }

        Map<String, Integer> frequencies = new HashMap<>();
        int pagesWithLines = 0;
        for (List<String> lines : pageLines) {
            int firstIndex = firstNonBlankIndex(lines);
            int lastIndex = lastNonBlankIndex(lines);
            if (firstIndex >= 0) {
                pagesWithLines++;
                frequencies.merge(headerLineKey(lines.get(firstIndex)), 1, Integer::sum);
            }
            if (lastIndex >= 0 && lastIndex != firstIndex) {
                frequencies.merge(footerLineKey(lines.get(lastIndex)), 1, Integer::sum);
            }
        }
        if (pagesWithLines == 0) {
            return Set.of();
        }

        Set<String> repeated = new HashSet<>();
        for (Map.Entry<String, Integer> entry : frequencies.entrySet()) {
            if (entry.getKey().isEmpty()
                    || entry.getValue() < MIN_OCCURRENCES_FOR_HEADER_DETECTION) {
                continue;
            }
            if (entry.getValue() * 2 >= pagesWithLines) {
                repeated.add(entry.getKey());
            }
        }
        return repeated;
    }

    private List<List<String>> removeRepeatedHeaderFooterLines(List<List<String>> pageLines, Set<String> repeated) {
        List<List<String>> cleaned = new ArrayList<>(pageLines.size());
        for (List<String> lines : pageLines) {
            int firstIndex = firstNonBlankIndex(lines);
            int lastIndex = lastNonBlankIndex(lines);
            List<String> kept = new ArrayList<>(lines.size());
            for (int i = 0; i < lines.size(); i++) {
                boolean candidate = i == firstIndex || i == lastIndex;
                if (candidate) {
                    String key = i == firstIndex
                            ? headerLineKey(lines.get(i))
                            : footerLineKey(lines.get(i));
                    if (repeated.contains(key)
                            && (i != lastIndex || isFooterFurniture(lines.get(i)))) {
                        continue;
                    }
                }
                kept.add(lines.get(i));
            }
            cleaned.add(kept);
        }
        return cleaned;
    }

    /**
     * Applies the same running header/footer detection to the lines produced by
     * the layout extractor. Only the first and last non-blank line of a page
     * are candidates, so real headings and body paragraphs further down the
     * page are never removed.
     *
     * <p>Footer variants that alternate between document and chapter titles do
     * not need a common text. If a large share of pages ends on the same
     * baseline in the bottom margin, that baseline is treated as a footer band
     * and lines on it are removed when they look like running furniture. Per-page
     * footnotes share the baseline but carry a sentence and are kept.</p>
     *
     * <p>Table rows are excluded from both steps. Tables repeat row baselines
     * on every page just like a footer does, so a y-only band would otherwise
     * delete the bottom rows of every table.</p>
     */
    List<PdfPage> removeRepeatedHeaderFooterLines(List<PdfPage> pages, PDDocument pdf) {
        if (pages.isEmpty()) {
            return pages;
        }
        List<List<String>> pageLines = new ArrayList<>(pages.size());
        for (PdfPage page : pages) {
            List<String> lines = new ArrayList<>(page.lines().size());
            for (PdfLine line : page.lines()) {
                lines.add(line.text());
            }
            pageLines.add(lines);
        }

        Set<String> repeated = detectRepeatedHeaderFooterLines(pageLines);
        List<Float> footerBandYs = detectFooterBands(pages, pdf);
        boolean hasLastUpdatedFooter = pages.stream()
                .flatMap(page -> page.lines().stream())
                .anyMatch(line -> isLastUpdatedFooter(line.text()));
        if (repeated.isEmpty() && footerBandYs.isEmpty() && !hasLastUpdatedFooter) {
            return pages;
        }

        List<Float> headerBandYs = new ArrayList<>();
        for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
            List<String> lines = pageLines.get(pageIndex);
            int firstIndex = firstNonBlankIndex(lines);
            if (firstIndex >= 0
                    && repeated.contains(headerLineKey(lines.get(firstIndex)))) {
                headerBandYs.add(pages.get(pageIndex).lines().get(firstIndex).y());
            }
        }

        List<PdfPage> cleaned = new ArrayList<>(pages.size());
        for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
            List<String> lines = pageLines.get(pageIndex);
            int firstIndex = firstNonBlankIndex(lines);
            int lastIndex = lastNonBlankIndex(lines);
            List<PdfLine> kept = new ArrayList<>(pages.get(pageIndex).lines().size());
            for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
                PdfLine line = pages.get(pageIndex).lines().get(lineIndex);
                if (PdfLayoutExtractor.isTableRow(line)) {
                    kept.add(line);
                    continue;
                }
                if (isLastUpdatedFooter(line.text())) {
                    continue;
                }
                if (nearAnyBand(line.y(), footerBandYs)
                        && (repeated.contains(footerLineKey(line.text()))
                                || isFooterFurniture(line.text()))) {
                    continue;
                }
                if (lineIndex == firstIndex
                        && (repeated.contains(headerLineKey(lines.get(lineIndex)))
                                || nearAnyBand(line.y(), headerBandYs))) {
                    continue;
                }
                if (lineIndex == lastIndex
                        && repeated.contains(footerLineKey(lines.get(lineIndex)))
                        && isFooterFurniture(lines.get(lineIndex))) {
                    continue;
                }
                kept.add(line);
            }
            cleaned.add(new PdfPage(pages.get(pageIndex).page(), kept));
        }
        return cleaned;
    }

    /**
     * Finds bottom-margin baselines shared by at least half of the pages with
     * text. A single text key is not enough here: IBM manuals alternate
     * between the document title and the current chapter title in the footer.
     * All lines in the bottom zone are considered because on landscape pages
     * a footer can sit above the last line of a table. Table rows are skipped:
     * they repeat their baselines too, but they carry data rather than running
     * text.
     */
    private List<Float> detectFooterBands(List<PdfPage> pages, PDDocument pdf) {
        int pagesWithLines = 0;
        Map<Integer, List<Float>> candidates = new HashMap<>();
        for (PdfPage page : pages) {
            List<PdfLine> lines = page.lines();
            if (lines.isEmpty()) {
                continue;
            }
            pagesWithLines++;
            if (page.page() < 1 || page.page() > pdf.getNumberOfPages()) {
                continue;
            }
            PDPage pdPage = pdf.getPage(page.page() - 1);
            PDRectangle box = pdPage.getCropBox();
            if (box == null) {
                box = pdPage.getMediaBox();
            }
            if (box == null) {
                continue;
            }
            float height = box.getHeight();
            for (PdfLine line : lines) {
                if (line.y() < height * 0.85f) {
                    continue;
                }
                if (PdfLayoutExtractor.isTableRow(line)) {
                    continue;
                }
                candidates.computeIfAbsent(Math.round(line.y() / 2f), ignored -> new ArrayList<>())
                        .add(line.y());
            }
        }

        int minimum = Math.max(MIN_OCCURRENCES_FOR_HEADER_DETECTION, (pagesWithLines + 1) / 2);
        List<Float> bands = new ArrayList<>();
        for (List<Float> values : candidates.values()) {
            if (values.size() >= minimum) {
                bands.add(values.get(0));
            }
        }
        return bands;
    }

    /**
     * Running footers often alternate between the document title and the
     * chapter title, so a chapter-specific variant may never reach the global
     * repetition threshold. The band check removes such variants when they sit
     * on the same baseline as a line that was already identified as running
     * text. Body lines have different y positions and are left untouched.
     */
    private static boolean nearAnyBand(float y, List<Float> bandYs) {
        for (float bandY : bandYs) {
            if (Math.abs(y - bandY) <= PdfLayoutExtractor.LINE_Y_TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Normalizes a candidate top-of-page line and strips a leading page
     * number. A trailing number is kept because it may belong to a real
     * heading such as {@code "Section 1"}.
     */
    private static String headerLineKey(String text) {
        String key = TextNormalizer.normalizeProse(text);
        key = LEADING_PAGE_NUMBER.matcher(key).replaceFirst("");
        return key.strip();
    }

    /**
     * Normalizes a candidate bottom-of-page line and strips an optional
     * leading or trailing page number. Running footers commonly alternate
     * between the document title and the chapter title, each with a page
     * number at either end.
     */
    private static String footerLineKey(String text) {
        String key = headerLineKey(text);
        key = TRAILING_PAGE_NUMBER.matcher(key).replaceFirst("");
        return key.strip();
    }

    /**
     * Tells running page furniture from real content on a detected footer
     * baseline. Furniture is short, has no sentence ending and may carry a page
     * number at either end; a per-page footnote ends with a sentence and is
     * kept. When in doubt the content is kept, because a leftover footer is
     * cosmetic while a removed footnote is data loss.
     */
    private static boolean isLastUpdatedFooter(String text) {
        return LAST_UPDATED_FOOTER.matcher(TextNormalizer.normalizeProse(text)).matches();
    }

    private static boolean isFooterFurniture(String text) {
        String normalized = TextNormalizer.normalizeProse(text);
        if (normalized.isEmpty()) {
            return false;
        }
        if (REFERENCE_SUFFIX.matcher(normalized).find()
                || LEADING_FOOTNOTE_REFERENCE.matcher(normalized).find()) {
            return false;
        }
        String key = footerLineKey(normalized);
        if (key.isEmpty()) {
            return true;
        }
        int keyWords = key.split("\\s+").length;
        boolean trailingPageNumber = TRAILING_PAGE_NUMBER.matcher(normalized).find();
        // A leading number is a page number on title-like footer lines, but a
        // footnote marker on short lines ("1 See guide A").
        boolean leadingPageNumber = keyWords >= 4
                && LEADING_PAGE_NUMBER.matcher(normalized).find();
        boolean hasPageNumber = trailingPageNumber || leadingPageNumber;
        int maxLength = hasPageNumber
                ? FOOTER_FURNITURE_MAX_LENGTH
                : FOOTER_FURNITURE_MAX_LENGTH_WITHOUT_PAGE_NUMBER;
        int maxWords = hasPageNumber
                ? FOOTER_FURNITURE_MAX_WORDS
                : FOOTER_FURNITURE_MAX_WORDS_WITHOUT_PAGE_NUMBER;
        if (key.length() > maxLength || keyWords > maxWords) {
            return false;
        }
        char last = key.charAt(key.length() - 1);
        if (last == ')' || last == ']' || last == '}' || last == ':' || last == ';'
                || key.contains("://")) {
            return false;
        }
        return last != '.' && last != '!' && last != '?';
    }

    private int firstNonBlankIndex(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).isBlank()) {
                return i;
            }
        }
        return -1;
    }

    private int lastNonBlankIndex(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (!lines.get(i).isBlank()) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // Paragraphs
    // ------------------------------------------------------------------

    private List<NormBlock> paragraphs(String pageText) {
        List<NormBlock> blocks = new ArrayList<>();
        for (String paragraph : pageText.split("\\R\\s*\\R")) {
            String text = TextNormalizer.normalizeProse(paragraph);
            if (!text.isEmpty()) {
                blocks.add(new NormBlock.Prose(text));
            }
        }
        return blocks;
    }

    private int countNonWhitespace(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String baseMime(String mime) {
        if (mime == null) {
            return null;
        }
        String value = mime.strip().toLowerCase(Locale.ROOT);
        int parameter = value.indexOf(';');
        return parameter >= 0 ? value.substring(0, parameter).strip() : value;
    }

    private static boolean endsWithIgnoringQuery(String uri, String suffix) {
        if (uri == null) {
            return false;
        }
        String path = uri.toLowerCase(Locale.ROOT);
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        int fragment = path.indexOf('#');
        if (fragment >= 0) {
            path = path.substring(0, fragment);
        }
        return path.endsWith(suffix);
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
