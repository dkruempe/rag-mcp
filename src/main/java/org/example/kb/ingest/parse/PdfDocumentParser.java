package org.example.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.example.kb.domain.norm.NormBlock;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.domain.norm.NormSection;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.MalformedDocumentException;
import org.example.kb.ingest.RawDocument;
import org.example.kb.config.KbProperties;
import org.example.kb.ingest.SourceConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parser for text-based PDF documents.
 *
 * <p>If the PDF has a usable outline, its bookmarks become hierarchical
 * sections (see {@link PdfOutlineParser}); otherwise each usable page becomes
 * one level-1 section named {@code "Page N"}. Text is extracted with
 * {@link PDFTextStripper} in positional (top-to-bottom, left-to-right) order.
 * Repeated running headers and footers are removed before the page is split
 * into paragraphs on blank lines.</p>
 *
 * <p>Pages with fewer than {@value #MIN_PAGE_CHARACTERS} non-whitespace
 * characters are treated as scanned/image-only and skipped, but the original
 * page numbers are kept. A PDF with no usable page at all is rejected.</p>
 *
 * <p>Stateless and therefore safe to share between threads.</p>
 */
@Component
public class PdfDocumentParser implements DocumentParser {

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

    /** Share of pages on which a line must appear to count as running header/footer. */
    private static final double REPEATED_LINE_THRESHOLD = 0.6;

    /** Running headers/footers are only detected in documents with at least this many pages. */
    private static final int MIN_PAGES_FOR_HEADER_DETECTION = 3;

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

            List<String> pageTexts = new ArrayList<>(pageCount);
            for (int page = 1; page <= pageCount; page++) {
                pageTexts.add(extractPage(pdf, page));
            }

            List<List<String>> pageLines = splitIntoLines(pageTexts);
            Set<String> runningLines = detectRepeatedHeaderFooterLines(pageLines);
            if (!runningLines.isEmpty()) {
                pageLines = removeRepeatedHeaderFooterLines(pageLines, runningLines);
            }

            List<List<NormBlock>> pageBlocks = pdfLayout
                    ? layoutPageBlocks(pdf)
                    : pageBlocks(pageLines);
            List<NormSection> sections = buildSections(pdf, title, pageBlocks);

            if (sections.stream().noneMatch(section -> !section.blocks().isEmpty())) {
                throw new MalformedDocumentException("PDF contains no extractable text (scanned?)");
            }

            String uri = candidate != null && candidate.uri() != null ? candidate.uri() : raw.uri();
            return new NormDoc(
                    candidate == null ? null : candidate.externalId(),
                    uri,
                    title,
                    firstNonBlank(config == null ? null : config.product(),
                            candidate == null ? null : candidate.product()),
                    firstNonBlank(config == null ? null : config.version(),
                            candidate == null ? null : candidate.productVersion()),
                    firstNonBlank(config == null ? null : config.lang(),
                            candidate == null ? null : candidate.lang()),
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
     */
    private List<List<NormBlock>> layoutPageBlocks(PDDocument pdf) throws IOException {
        PdfLayoutExtractor extractor = new PdfLayoutExtractor();
        List<PdfBlock> blocks = extractor.extractBlocks(pdf);
        List<List<NormBlock>> pages = new ArrayList<>(pdf.getNumberOfPages());
        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
            pages.add(List.of());
        }
        for (PdfBlock block : blocks) {
            int page = Math.max(1, Math.min(pages.size(), block.pageFrom()));
            List<NormBlock> pageBlocks = new ArrayList<>(pages.get(page - 1));
            NormBlock norm = toNormBlock(block);
            if (norm != null) {
                pageBlocks.add(norm);
            }
            pages.set(page - 1, List.copyOf(pageBlocks));
        }
        return pages;
    }

    private static NormBlock toNormBlock(PdfBlock block) {
        String text = block.text() == null ? "" : block.text();
        if (text.isBlank()) {
            return null;
        }
        return switch (block.kind()) {
            case CODE -> new NormBlock.Code(text, "text");
            case TABLE -> new NormBlock.Table(text);
            case LIST -> new NormBlock.ListItems(text.lines()
                    .map(line -> line.replaceFirst("^\\s*-\\s*", ""))
                    .filter(line -> !line.isBlank())
                    .toList());
            case HEADING -> new NormBlock.Heading(TextNormalizer.normalizeProse(text));
            case CAPTION, PROSE -> new NormBlock.Prose(TextNormalizer.normalizeProse(text));
        };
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
            PDDocument pdf, String title, List<List<NormBlock>> pageBlocks) {

        List<PdfOutlineParser.OutlineEntry> entries = PdfOutlineParser.readEntries(pdf);
        if (!entries.isEmpty()) {
            List<NormSection> outlineSections =
                    PdfOutlineParser.toSections(entries, title, pageBlocks.size(), pageBlocks);
            if (!outlineSections.isEmpty()) {
                return outlineSections;
            }
        }
        return pageSections(pageBlocks);
    }

    /** Fallback: one level-1 section per usable page. */
    private List<NormSection> pageSections(List<List<NormBlock>> pageBlocks) {
        List<NormSection> sections = new ArrayList<>();
        for (int page = 1; page <= pageBlocks.size(); page++) {
            List<NormBlock> blocks = pageBlocks.get(page - 1);
            if (blocks.isEmpty()) {
                continue;
            }
            sections.add(new NormSection(1, "Page " + page, "page-" + page, page, page, blocks));
        }
        return sections;
    }

    private String resolveTitle(PDDocument pdf, IngestCandidate candidate) {
        String infoTitle = pdf.getDocumentInformation() == null
                ? null
                : pdf.getDocumentInformation().getTitle();
        String normalized = TextNormalizer.normalizeProse(infoTitle);
        if (!normalized.isEmpty()) {
            return normalized;
        }
        return candidate == null ? null : candidate.title();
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
     * occur. Lines present on more than 60% of the pages are considered
     * running headers/footers.
     */
    private Set<String> detectRepeatedHeaderFooterLines(List<List<String>> pageLines) {
        if (pageLines.size() < MIN_PAGES_FOR_HEADER_DETECTION) {
            return Set.of();
        }

        Map<String, Integer> frequencies = new HashMap<>();
        for (List<String> lines : pageLines) {
            String first = firstNonBlankLine(lines);
            String last = lastNonBlankLine(lines);
            if (first != null) {
                frequencies.merge(first, 1, Integer::sum);
            }
            if (last != null && !last.equals(first)) {
                frequencies.merge(last, 1, Integer::sum);
            }
        }

        Set<String> repeated = new HashSet<>();
        for (Map.Entry<String, Integer> entry : frequencies.entrySet()) {
            if (entry.getValue() > pageLines.size() * REPEATED_LINE_THRESHOLD) {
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
                String normalized = TextNormalizer.normalizeProse(lines.get(i));
                boolean candidate = i == firstIndex || i == lastIndex;
                if (candidate && repeated.contains(normalized)) {
                    continue;
                }
                kept.add(lines.get(i));
            }
            cleaned.add(kept);
        }
        return cleaned;
    }

    private String firstNonBlankLine(List<String> lines) {
        int index = firstNonBlankIndex(lines);
        return index < 0 ? null : TextNormalizer.normalizeProse(lines.get(index));
    }

    private String lastNonBlankLine(List<String> lines) {
        int index = lastNonBlankIndex(lines);
        return index < 0 ? null : TextNormalizer.normalizeProse(lines.get(index));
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
