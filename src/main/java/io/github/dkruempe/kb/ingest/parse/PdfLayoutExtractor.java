package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Layout-aware block extractor for text-based PDFs.
 *
 * <p>PDF text extraction normally loses the information that distinguishes a
 * paragraph from a table cell, a heading from body text or a code sample from
 * prose. This class keeps the geometry of every glyph long enough to rebuild
 * visual lines and then groups those lines into coarse blocks. It is a
 * standalone component: it does not modify {@code NormDoc}, does not use the
 * PDF outline and has no Spring dependency.</p>
 *
 * <h2>Pipeline</h2>
 * <ol>
 *   <li>{@link #extract(byte[])} / {@link #extract(PDDocument)} collects
 *       {@link TextPosition}s per page, groups them into lines by baseline
 *       ({@value #LINE_Y_TOLERANCE} pt tolerance), sorts each line by x and
 *       rebuilds its text. Wide horizontal gaps are kept as runs of spaces,
 *       ordinary word gaps become a single space, and leading indentation is
 *       preserved. Each wide gap also records an exact {@link PdfCell} with
 *       its glyph edges.</li>
 *   <li>{@link #classify(List)} computes the weighted body font size and the
 *       median line height of the document, then walks the pages in reading
 *       order and emits {@link PdfBlock}s. Tables, headings, code and lists are
 *       detected before prose so that prose never swallows their lines.</li>
 * </ol>
 *
 * <h2>Deliberate limits</h2>
 * <ul>
 *   <li>Cross-page merging is limited to tables: {@code PdfTableMerger} joins
 *       TABLE fragments that a page break, a repeated header row or a
 *       {@code "(continued)"} caption split. Running headers/footers are not
 *       removed here: they stay in the model (usually as
 *       {@link PdfBlockKind#PROSE}) so that {@code PdfDocumentParser} can
 *       detect and remove them before classification.</li>
 *   <li>Two-column pages are detected from a repeated mid-page line start.
 *       Glyphs are then assigned to the left or right column before their text
 *       is reconstructed; a glyph crossing the gutter marks a full-width
 *       heading or table row. Pages with more than two columns are still read
 *       as one column on the right side: with three columns the middle and
 *       right columns are interleaved line by line on the right side.</li>
 *   <li>Table columns are inferred from exact {@link PdfCell} edges plus
 *       x-consistency across consecutive rows. Three-or-more-column tables use
 *       {@code tableEnd}; two-column key/value tables use a separate run
 *       detector with index/TOC, bullet-list and prose guards. TABLE blocks are
 *       serialized as canonical Markdown so empty cells and column widths
 *       survive to the renderer. Strongly ragged runs, tables hidden inside
 *       figures and single-row tables are still not recognised.</li>
 *   <li>Heading hierarchy is not produced. The existing outline parser owns
 *       levels; this class only marks a line as {@link PdfBlockKind#HEADING}.</li>
 *   <li>Scanned pages simply have no lines. Callers decide whether that is
 *       fatal.</li>
 * </ul>
 *
 * <p>Stateless and therefore safe to reuse between threads. Passwords and
 * encrypted PDFs are not handled specially; PDFBox's normal loading rules
 * apply.</p>
 */
public final class PdfLayoutExtractor {

    /** Baselines within this distance belong to the same visual line. */
    static final float LINE_Y_TOLERANCE = 2.0f;

    /** A line this much larger than the body median is a heading candidate. */
    static final float HEADING_SIZE_DELTA = 1.5f;

    /** Consecutive heading lines may differ by at most this size. */
    private static final float HEADING_SIZE_TOLERANCE = 0.75f;

    /** Wrapped headings are merged when their baseline gap stays this tight. */
    private static final float HEADING_MERGE_GAP_FACTOR = 1.6f;

    /** A wrapped heading may take at most this share of the text column. */
    private static final float HEADING_CONTINUATION_WIDTH_FRACTION = 0.45f;

    /** A following line with this many words may start a new heading. */
    private static final int NEW_HEADING_MAX_WORDS = 1;

    /** Words that signal the heading line continues on the next visual line. */
    private static final Set<String> CONTINUATION_WORDS = Set.of(
            "and", "or", "of", "to", "in", "for", "with", "the",
            "a", "an", "on", "by", "at", "from", "as");

    /** Inline footnote markers are at least this much smaller than their host. */
    private static final float INLINE_SCRIPT_SIZE_DELTA = 1.5f;

    /** Inline markers sit at most this far from the host baseline. */
    private static final float INLINE_SCRIPT_MAX_DY = 6.0f;

    private static final Pattern INLINE_MARKER = Pattern.compile("\\d{1,3}");

    /** A paragraph break occurs when the baseline gap exceeds this multiple. */
    static final double PARAGRAPH_GAP_FACTOR = 1.4;

    /** Code lines are grouped despite slightly larger gaps than prose. */
    private static final double CODE_GAP_FACTOR = 1.9;

    /** Table rows must not be further apart than this multiple. */
    private static final double TABLE_GAP_FACTOR = 2.2;

    /** Approximate cell starts this close are treated as the same column. */
    static final float TABLE_X_TOLERANCE = 3.0f;

    /** Minimum rows for a two-column key/value table. */
    private static final int MIN_TWO_COLUMN_ROWS = 4;

    /** A key column is a label, not a wrapped prose sentence. */
    private static final int MAX_TWO_COLUMN_LEFT_CHARS = 60;

    /** Minimum empty space between the two cells of a two-column table. */
    private static final float MIN_TWO_COLUMN_GUTTER = 6.0f;

    /**
     * Two-column tables often use a loose row pitch (1.5x line height and
     * more). The document-wide median is too small on manuals with many dense
     * pages, so key/value runs get their own, more generous gap factor.
     */
    private static final double TWO_COLUMN_GAP_FACTOR = 12.0;

    /**
     * A page reference at the end of an index/TOC entry. The whitespace before
     * the number is required so version strings such as "SSL 3.0" do not look
     * like page references.
     */
    private static final Pattern PAGE_REFERENCE = Pattern.compile(
            ".*\\s\\d{1,5}(?:\\s*[,;]\\s*\\d{1,5})*\\s*$");

    private static final Pattern NATURAL_WORD = Pattern.compile("[A-Za-z]{3,}");

    /** Line starts this close belong to the same column edge. */
    static final float COLUMN_X_TOLERANCE = 4.0f;

    /** Minimum repeated line starts before a page is treated as multi-column. */
    private static final int MIN_COLUMN_STARTS = 3;

    /** A column gutter must sit away from the page margins. */
    private static final float COLUMN_MARGIN_FRACTION = 0.25f;

    /** Lines must end/start this far from the gutter to count as column evidence. */
    private static final float COLUMN_GUTTER_MARGIN = 8.0f;

    /**
     * A side-column gutter sits in the left page band, closer to the margin
     * than the {@link #COLUMN_MARGIN_FRACTION} band of the primary detector.
     * On page 271 of the z/OS basics manual the sidebar labels start at
     * x = 95.76 and the main body at x = 164.16, which is 16.8 % of the
     * 428.1 pt text span.
     */
    private static final float SIDE_COLUMN_MIN_FRACTION = 0.08f;

    /** Upper bound of the side-column band; the primary detector starts here. */
    private static final float SIDE_COLUMN_MAX_FRACTION = 0.25f;

    /**
     * A side-column line must end at most this far left of the gutter.
     *
     * <p>Derived from the line-end gaps on page 271 of the z/OS basics manual:
     * the sidebar lines end 5.84, 6.68, 10.33, 10.50, 17.68 and 18.42 pt
     * before the main column, while one wrapped control line ends 38.96 pt
     * before it. 22 pt keeps every real sidebar line and rejects that control
     * line, leaving about 3.6 pt of headroom above the widest observed gap.
     * Measuring from the line end (x + width) rather than from a glyph-free
     * corridor is deliberate: the sidebar and the main column share baselines
     * on these pages, so a corridor scan would see the fused rows as ink.</p>
     */
    private static final float MAX_SIDE_GUTTER = 22.0f;

    /**
     * Minimum gap between a sidebar line end and the side gutter.
     *
     * <p>1 pt below the primary {@link #MIN_COLUMN_GUTTER_WIDTH}: page 80 of
     * the z/OS basics manual has a true 3.49 pt gap. A 4 pt gate skipped that
     * gutter and selected an indent 6 pt to its right instead, which cut the
     * first glyph off every main-column line. The extra point is the same
     * sub-point jitter {@link #COLUMN_EDGE_JITTER} already allows for.</p>
     */
    private static final float MIN_SIDE_COLUMN_GUTTER = 3.0f;

    /** Minimum full-width lines that cross the side gutter. */
    private static final int MIN_SIDE_CROSSING_LINES = 2;

    /** A main-column line needs this many words to count as running prose. */
    private static final int MIN_MAIN_COLUMN_WORDS = 8;

    /** Minimum main-column prose lines before the left band is a sidebar. */
    private static final int MIN_MAIN_COLUMN_PROSE_LINES = 3;

    /**
     * Minimum width of the sidebar itself, as a share of the text span.
     *
     * <p>A real sidebar is a few centimetres wide: on page 271 of the z/OS
     * basics manual it runs from x = 95.76 to the gutter at x = 164.16, which
     * is 16 % of the 428 pt span. Table and code pages instead indent one
     * column by only 15-17 pt (about 3-4 % of the span); without this gate the
     * value/description columns on CICS security page 273 and the bullet and
     * table layout on COBOL Language Reference page 432 were split in the
     * middle of words.</p>
     */
    private static final float SIDE_COLUMN_MIN_WIDTH_FRACTION = 0.10f;

    /**
     * A sidebar starts at the page's left text margin, not at a body or table
     * indent. Page 271 puts the labels at x = 95.76 while the leftmost text
     * (the section heading) starts at x = 92.16, a 3.6 pt offset. The wrongly
     * detected DB2 bullet page 1635 puts its "sidebar" 17 pt inside the page
     * margin. 2 % of the text span (~9 pt here) accepts the note columns and
     * rejects those body indents.
     */
    private static final float SIDE_COLUMN_MAX_START_OFFSET_FRACTION = 0.02f;

    /**
     * A column start must be preceded by at least this much glyph-free space.
     * A normal word space is smaller. Dense two-column pages justify the left
     * column to within 5 pt of the right column, so a real gutter can be that
     * narrow.
     */
    private static final float MIN_COLUMN_GUTTER_WIDTH = 4.0f;

    /**
     * Glyphs of the candidate column start at the gutter x, but PDFBox reports
     * their left edge with sub-point jitter (311.99 vs 312.0). Glyphs that start
     * within this band left of the candidate belong to the candidate column and
     * must not be mistaken for ink inside the gutter.
     */
    private static final float COLUMN_EDGE_JITTER = 1.0f;

    /** Wider runs of spaces are treated as a cell boundary. */
    private static final Pattern CELL_SEPARATOR = Pattern.compile("\\s{2,}");

    private static final int MAX_GAP_SPACES = 24;

    private static final int MAX_HEADING_LENGTH = 140;

    private static final int MAX_BOLD_HEADING_LENGTH = 90;

    private static final int MAX_BOLD_HEADING_WORDS = 10;

    private static final Pattern HAS_LETTER = Pattern.compile("\\p{L}");

    private static final Pattern HEADING_END_PUNCTUATION = Pattern.compile("[.,;:]$");

    private static final Pattern FOOTER_LIKE = Pattern.compile("^\\d{1,5}\\s+\\p{L}");

    private static final Pattern TOC_LIKE = Pattern.compile("(?:\\.{3,}|\\s{2,}\\d{1,5})$");

    private static final Pattern BULLET = Pattern.compile(
            "^(?:[\\u2022\\u25AA\\u25CF\\u2023\\u2043\\u00B7\\u2024\\u25E6]|[-*\\u2013\\u2014](?=\\s))");

    private static final Pattern NUMBERED = Pattern.compile(
            "^(?:\\(?\\d{1,3}[.)]|\\(?[a-zA-Z][.)])\\s+");

    private static final Pattern INDENTED_CODE_SIGNAL = Pattern.compile("[(){};=]");

    /** All-caps token that marks a syntax-diagram row. */
    private static final Pattern SYNTAX_TOKEN = Pattern.compile("\\b[A-Z][A-Z0-9-]{1,}\\b");

    private static final Pattern CODE_KEYWORD = Pattern.compile(
            "(?i)^(?:select|insert|update|delete|create|alter|drop|lock|grant|revoke"
                    + "|begin|end|declare|if|else|elseif|for|while|repeat|return"
                    + "|public|private|protected|class|interface|enum|record|def|function"
                    + "|import|package|var|let|const|call|exec|execute|print|echo)\\b.*");

    private static final Pattern CAPTION = Pattern.compile(
            "(?i)^(?:figure|fig\\.|table|listing)\\s+\\d+[.:]?\\s+\\S.*");

    /** A bold body run that starts with a SQL error code is a table row. */
    private static final Pattern SQL_CODE_ROW = Pattern.compile("^-\\d{3,5}\\b.*");

    /** First line of a catalogue entry: a code followed by its message. */
    private static final Pattern CATALOG_ENTRY_START =
            Pattern.compile("^[\\u2212-]\\d{3,5}\\b.*");

    /** Entry titles wrap tightly; a larger gap starts body text. */
    private static final double CATALOG_ENTRY_TITLE_GAP_FACTOR = 1.6;

    /** Title continuation lines must keep the title's font size. */
    private static final float CATALOG_ENTRY_SIZE_TOLERANCE = 0.3f;

    /**
     * Minimum share of uppercase letters in a title line. Catalogue messages
     * are set in caps but contain lower-case placeholders such as
     * {@code resource-name} and {@code record-id}, so the share is well below
     * one. Bold prose sentences sit far below this threshold.
     */
    private static final double CATALOG_ENTRY_UPPERCASE_SHARE = 0.25;

    /**
     * A title is a label, not a paragraph; these caps bound runaway runs. Real
     * Db2 codes titles are at most 340 characters, so 400 leaves headroom while
     * keeping a long title-only chunk well under the 120-token corpus-audit
     * threshold. The cap also applies to the start line.
     */
    private static final int MAX_CATALOG_TITLE_LINES = 12;
    private static final int MAX_CATALOG_TITLE_LENGTH = 400;

    public PdfLayoutExtractor() {
    }

    // ------------------------------------------------------------------
    // Extraction
    // ------------------------------------------------------------------

    /**
     * Extracts every page of a PDF held in memory.
     *
     * @param pdf raw PDF bytes
     * @return pages with 1-based page numbers in document order
     * @throws IOException if PDFBox cannot read the document
     */
    public List<PdfPage> extract(byte[] pdf) throws IOException {
        Objects.requireNonNull(pdf, "pdf");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return extract(document);
        }
    }

    /**
     * Extracts every page of an already loaded document. The document is not
     * closed by this method.
     *
     * @param document PDFBox document
     * @return pages with 1-based page numbers in document order
     * @throws IOException if PDFBox cannot read the document
     */
    public List<PdfPage> extract(PDDocument document) throws IOException {
        Objects.requireNonNull(document, "document");
        return extract(document, 1, document.getNumberOfPages());
    }

    /**
     * Extracts a page range. Page numbers in the result are the real,
     * 1-based document page numbers, not offsets into the range.
     *
     * @param pdf       raw PDF bytes
     * @param firstPage first page to extract, 1-based
     * @param lastPage  last page to extract, inclusive
     * @return pages in document order; empty if the range does not intersect
     *         the document
     * @throws IOException if PDFBox cannot read the document
     */
    public List<PdfPage> extract(byte[] pdf, int firstPage, int lastPage) throws IOException {
        Objects.requireNonNull(pdf, "pdf");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return extract(document, firstPage, lastPage);
        }
    }

    /**
     * Extracts a page range from an already loaded document. The document is
     * not closed by this method.
     *
     * @param document  PDFBox document
     * @param firstPage first page to extract, 1-based
     * @param lastPage  last page to extract, inclusive
     * @return pages in document order; empty if the range does not intersect
     *         the document
     * @throws IOException if PDFBox cannot read the document
     */
    public List<PdfPage> extract(PDDocument document, int firstPage, int lastPage)
            throws IOException {
        Objects.requireNonNull(document, "document");
        int pageCount = document.getNumberOfPages();
        int from = Math.max(1, firstPage);
        int to = Math.min(pageCount, lastPage);
        if (pageCount < 1 || from > to) {
            return List.of();
        }

        Collector collector = new Collector();
        collector.setSortByPosition(true);
        collector.setStartPage(from);
        collector.setEndPage(to);
        collector.getText(document);
        return collector.pages();
    }

    /**
     * Convenience method: extract and classify in one call.
     *
     * @param pdf raw PDF bytes
     * @return blocks in document order
     * @throws IOException if PDFBox cannot read the document
     */
    public List<PdfBlock> extractBlocks(byte[] pdf) throws IOException {
        return classify(extract(pdf));
    }

    /**
     * Convenience method: extract and classify every page of a loaded
     * document.
     *
     * @param document PDFBox document, not closed
     * @return blocks in document order
     * @throws IOException if PDFBox cannot read the document
     */
    public List<PdfBlock> extractBlocks(PDDocument document) throws IOException {
        return classify(extract(document));
    }

    /**
     * Collects glyphs per page while letting PDFBox drive page traversal.
     */
    private static final class Collector extends PDFTextStripper {

        private final List<PdfPage> pages = new ArrayList<>();
        private List<TextPosition> current;
        private int currentPage;

        private Collector() throws IOException {
        }

        @Override
        protected void startPage(PDPage page) throws IOException {
            super.startPage(page);
            // PDFBox skips pages without text, so pages.size() would shift all
            // following page numbers when the document contains blank pages.
            currentPage = getCurrentPageNo();
            current = new ArrayList<>();
        }

        @Override
        protected void endPage(PDPage page) throws IOException {
            if (current != null) {
                pages.add(new PdfPage(currentPage, toLines(current, currentPage)));
            }
            current = null;
            super.endPage(page);
        }

        @Override
        protected void processTextPosition(TextPosition text) {
            if (text != null && current != null) {
                current.add(text);
            }
            super.processTextPosition(text);
        }

        private List<PdfPage> pages() {
            return List.copyOf(pages);
        }
    }

    /**
     * Groups glyphs by baseline and reconstructs the page's lines.
     *
     * <p>Provisional single-line rows are built first. If those rows show a
     * repeated mid-page left edge, the page is a two-column layout: glyphs are
     * assigned to the left or right column before their text is reconstructed.
     * This reading order is essential for PDFs whose error-code tables use two
     * independent columns on the same baselines.</p>
     */
    private static List<PdfLine> toLines(List<TextPosition> positions, int page) {
        List<List<TextPosition>> groups = new ArrayList<>();
        for (List<TextPosition> group : groupByBaseline(positions)) {
            groups.add(new ArrayList<>(group));
        }
        mergeInlineScripts(groups);
        List<PdfLine> provisional = new ArrayList<>(groups.size());
        for (List<TextPosition> group : groups) {
            PdfLine line = toLine(group, page);
            if (line != null) {
                provisional.add(line);
            }
        }
        Float gutter = detectColumnGutter(provisional, positions);
        SideColumnGutter side = null;
        if (gutter == null) {
            // The primary detector only scans the middle half of the page. A
            // narrow sidebar sits much closer to the left margin, so try the
            // dedicated side-column detector before falling back to one column.
            side = detectSideColumnGutter(provisional, positions);
            if (side != null) {
                gutter = side.gutter();
            }
        }
        if (gutter == null) {
            return List.copyOf(provisional);
        }
        if (side == null) {
            return columnLines(groups, gutter, page);
        }
        return columnLines(groups, gutter, page, side.startX());
    }

    private static List<List<TextPosition>> groupByBaseline(List<TextPosition> positions) {
        if (positions == null || positions.isEmpty()) {
            return List.of();
        }
        List<TextPosition> sorted = new ArrayList<>(positions.size());
        for (TextPosition position : positions) {
            if (position != null && position.getUnicode() != null) {
                sorted.add(position);
            }
        }
        if (sorted.isEmpty()) {
            return List.of();
        }
        sorted.sort(Comparator
                .comparingDouble(TextPosition::getYDirAdj)
                .thenComparingDouble(TextPosition::getXDirAdj));

        List<List<TextPosition>> groups = new ArrayList<>();
        int start = 0;
        double baseline = sorted.get(0).getYDirAdj();
        for (int i = 1; i <= sorted.size(); i++) {
            boolean boundary = i == sorted.size()
                    || Math.abs(sorted.get(i).getYDirAdj() - baseline) > LINE_Y_TOLERANCE;
            if (boundary) {
                groups.add(List.copyOf(sorted.subList(start, i)));
                if (i < sorted.size()) {
                    start = i;
                    baseline = sorted.get(i).getYDirAdj();
                }
            }
        }
        return List.copyOf(groups);
    }

    /**
     * Merges numeric superscript footnote markers into the line they annotate.
     *
     * <p>The baseline tolerance is font-size independent, so a 7 pt marker
     * raised 3-4 pt above a 9-10 pt sentence becomes its own line and is then
     * ordered before the sentence. Such a marker is moved into its host glyph
     * list and re-sorted by x, so the digit stays part of the line at its
     * original position.</p>
     *
     * <p>Only clearly numeric groups that are at least
     * {@value #INLINE_SCRIPT_SIZE_DELTA} pt smaller than the host and whose
     * left edge lies inside the host's horizontal extent are merged. The global
     * {@value #LINE_Y_TOLERANCE} stays untouched: raising it would merge real
     * adjacent lines in small footnote fonts.</p>
     */
    private static void mergeInlineScripts(List<List<TextPosition>> groups) {
        if (groups.size() < 2) {
            return;
        }
        List<GlyphGroup> metrics = new ArrayList<>(groups.size());
        for (List<TextPosition> group : groups) {
            metrics.add(glyphGroup(group));
        }
        boolean[] merged = new boolean[groups.size()];
        for (int markerIndex = 0; markerIndex < groups.size(); markerIndex++) {
            GlyphGroup marker = metrics.get(markerIndex);
            if (!marker.isInlineMarker()) {
                continue;
            }
            int bestHost = -1;
            double bestDistance = Double.MAX_VALUE;
            for (int hostIndex = 0; hostIndex < groups.size(); hostIndex++) {
                if (hostIndex == markerIndex || merged[hostIndex]) {
                    continue;
                }
                GlyphGroup host = metrics.get(hostIndex);
                if (host.fontSize() - marker.fontSize() < INLINE_SCRIPT_SIZE_DELTA) {
                    continue;
                }
                double dy = Math.abs(marker.y() - host.y());
                if (dy > INLINE_SCRIPT_MAX_DY) {
                    continue;
                }
                if (marker.minX() < host.minX() - 1f
                        || marker.minX() > host.maxX() + 1f) {
                    continue;
                }
                if (dy < bestDistance) {
                    bestDistance = dy;
                    bestHost = hostIndex;
                }
            }
            if (bestHost < 0) {
                continue;
            }
            groups.get(bestHost).addAll(groups.get(markerIndex));
            groups.get(bestHost).sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
            merged[markerIndex] = true;
        }
        for (int i = groups.size() - 1; i >= 0; i--) {
            if (merged[i]) {
                groups.remove(i);
            }
        }
    }

    private static GlyphGroup glyphGroup(List<TextPosition> glyphs) {
        StringBuilder text = new StringBuilder();
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        for (TextPosition glyph : glyphs) {
            String unicode = glyph.getUnicode();
            if (unicode != null) {
                text.append(unicode);
            }
            double start = glyph.getXDirAdj();
            minX = Math.min(minX, start);
            maxX = Math.max(maxX, start + Math.max(0, glyph.getWidthDirAdj()));
        }
        float y = glyphs.isEmpty() ? 0f : (float) glyphs.get(0).getYDirAdj();
        return new GlyphGroup(
                text.toString().strip(),
                (float) minX,
                (float) maxX,
                y,
                dominantFontSize(glyphs));
    }

    private record GlyphGroup(String text, float minX, float maxX, float y, float fontSize) {

        private boolean isInlineMarker() {
            return INLINE_MARKER.matcher(text).matches();
        }
    }

    /**
     * Detects the left edge of the second column of a two-column page.
     *
     * <p>A repeated mid-page line start alone is not enough: IBM error-code
     * pages indent right-column paragraphs to a second level, so the most
     * frequent start can be an indent <em>inside</em> the right column rather
     * than the column itself. Splitting there cuts the first words off a
     * right-column line and interleaves them with the left column, which is how
     * {@code "An The en SQLCODE -911 ..."} was produced on page 477 of the
     * Db2 z/OS codes book.</p>
     *
     * <p>The gutter is therefore the mid-page column start that is preceded by
     * the widest glyph-free corridor. The usual evidence guards still apply: a
     * real page gutter has content on both sides and at least two full-width
     * lines that cross it, while a table in one column has neither.</p>
     *
     * @param lines     provisional single-line rows of the page
     * @param positions glyphs of the page, used for the horizontal coverage
     * @return gutter x position, or {@code null} for single-column pages
     */
    private static Float detectColumnGutter(List<PdfLine> lines, List<TextPosition> positions) {
        if (lines == null || lines.size() < MIN_COLUMN_STARTS * 2 || positions == null) {
            return null;
        }
        float left = Float.MAX_VALUE;
        float right = Float.NEGATIVE_INFINITY;
        for (PdfLine line : lines) {
            left = Math.min(left, line.x());
            right = Math.max(right, line.x() + line.width());
        }
        float span = right - left;
        if (span < 60f) {
            return null;
        }

        float from = left + span * COLUMN_MARGIN_FRACTION;
        float to = left + span * (1f - COLUMN_MARGIN_FRACTION);
        Map<Float, Float> gapByStart = new HashMap<>();
        float bestX = 0f;
        float bestGap = -1f;
        int bestCount = 0;
        for (PdfLine candidate : lines) {
            float x = candidate.x();
            if (x < from || x > to || candidate.width() <= 0f) {
                continue;
            }
            int count = 0;
            for (PdfLine line : lines) {
                if (Math.abs(line.x() - x) <= COLUMN_X_TOLERANCE) {
                    count++;
                }
            }
            if (count < MIN_COLUMN_STARTS) {
                continue;
            }
            Float cached = gapByStart.get(x);
            if (cached == null) {
                cached = corridorWidth(lines, positions, left, x, from);
                gapByStart.put(x, cached);
            }
            float gap = cached;
            if (gap < MIN_COLUMN_GUTTER_WIDTH) {
                continue;
            }

            int leftOnly = 0;
            int crossing = 0;
            for (PdfLine line : lines) {
                float end = line.x() + line.width();
                if (end < x - COLUMN_GUTTER_MARGIN) {
                    leftOnly++;
                } else if (line.x() < x - COLUMN_GUTTER_MARGIN
                        && end > x + COLUMN_GUTTER_MARGIN) {
                    crossing++;
                }
            }
            if (leftOnly < MIN_COLUMN_STARTS || crossing < 2) {
                continue;
            }
            // The widest corridor wins, not the most frequent indent. Ties go
            // to the more frequent start, then to the leftmost one.
            if (gap > bestGap + 0.01f
                    || (Math.abs(gap - bestGap) <= 0.01f && count > bestCount)
                    || (Math.abs(gap - bestGap) <= 0.01f && count == bestCount && x < bestX)) {
                bestGap = gap;
                bestX = x;
                bestCount = count;
            }
        }
        return bestGap >= MIN_COLUMN_GUTTER_WIDTH ? bestX : null;
    }

    /**
     * Detects a narrow sidebar in the left page band when the primary
     * mid-page detector found nothing.
     *
     * <p>Doc 111 page 271 (z/OS basics, DISP) has a sidebar with short labels
     * ("Job step:", "The JCL", "statements that", ...) at x = 95.76 and a wide
     * prose column at x = 164.16. The gutter is only 16.8 % into the text
     * span, so {@link #detectColumnGutter} never examines it. Lowering the
     * global 25 % margin is unsafe: on pages 236 and 268 of the same manual the
     * left main column would then be cut and definitions would fuse with prose.
     * This detector therefore runs only when the primary one returned
     * {@code null}, and it demands stronger local evidence.</p>
     *
     * <p>Candidates are line starts in
     * [{@code left + 0.08*span}, {@code left + 0.25*span}). The leftmost
     * candidate that passes all gates wins, not the widest gap: a narrower
     * candidate further left is the column edge, while a later indent inside
     * the main column is not.</p>
     *
     * @param lines     provisional single-line rows of the page
     * @param positions glyphs of the page, used for the corridor check
     * @return gutter and shared sidebar start, or {@code null} for
     *         single-column pages
     */
    private static SideColumnGutter detectSideColumnGutter(List<PdfLine> lines,
            List<TextPosition> positions) {
        if (lines == null || lines.size() < MIN_COLUMN_STARTS * 2 || positions == null) {
            return null;
        }
        float left = Float.MAX_VALUE;
        float right = Float.NEGATIVE_INFINITY;
        for (PdfLine line : lines) {
            left = Math.min(left, line.x());
            right = Math.max(right, line.x() + line.width());
        }
        float span = right - left;
        if (span < 60f) {
            return null;
        }
        float from = left + span * SIDE_COLUMN_MIN_FRACTION;
        float to = left + span * SIDE_COLUMN_MAX_FRACTION;

        Set<Float> candidates = new TreeSet<>();
        for (PdfLine line : lines) {
            if (line.x() >= from && line.x() < to && line.width() > 0f) {
                candidates.add(line.x());
            }
        }
        for (float x : candidates) {
            if (sideCorridorWidth(positions, x) < MIN_SIDE_COLUMN_GUTTER) {
                continue;
            }
            Float sideStart = sideColumnStart(lines, x, span, left);
            if (sideStart != null) {
                return new SideColumnGutter(x, sideStart);
            }
        }
        return null;
    }

    /**
     * Width of the glyph-free strip immediately left of a side gutter.
     *
     * <p>Baselines whose ink reaches across the gutter are full-width headings
     * or bands and are skipped. For every other baseline the rightmost glyph
     * end left of the gutter is the start of the strip. This rejects table and
     * code pages where a left cell or word ends exactly on the candidate: the
     * corridor is zero, so splitting there would cut a word or cell in half.
     * The same pages still produced three short line ends, which is why the
     * line-level gates alone were not enough.</p>
     *
     * @param positions glyphs of the page
     * @param x         candidate gutter
     * @return corridor width in points, or {@link Float#MAX_VALUE} when no
     *         glyph sits left of the gutter
     */
    private static float sideCorridorWidth(List<TextPosition> positions, float x) {
        float maxEnd = Float.NEGATIVE_INFINITY;
        for (List<TextPosition> group : groupByBaseline(positions)) {
            float minStart = Float.MAX_VALUE;
            float maxGroupEnd = Float.NEGATIVE_INFINITY;
            for (TextPosition glyph : group) {
                if (glyph.getUnicode() == null || glyph.getUnicode().isBlank()) {
                    continue;
                }
                double start = glyph.getXDirAdj();
                double end = start + Math.max(0, glyph.getWidthDirAdj());
                minStart = Math.min(minStart, (float) start);
                maxGroupEnd = Math.max(maxGroupEnd, (float) end);
            }
            // A full-width heading or band may cross the gutter between glyphs
            // rather than inside one glyph; use the whole group extent.
            if (minStart < x - COLUMN_EDGE_JITTER
                    && maxGroupEnd > x + COLUMN_EDGE_JITTER) {
                continue;
            }
            float leftEnd = Float.NEGATIVE_INFINITY;
            for (TextPosition glyph : group) {
                if (glyph.getUnicode() == null || glyph.getUnicode().isBlank()) {
                    continue;
                }
                double start = glyph.getXDirAdj();
                double end = start + Math.max(0, glyph.getWidthDirAdj());
                if (start < x - COLUMN_EDGE_JITTER && end <= x + COLUMN_EDGE_JITTER) {
                    leftEnd = Math.max(leftEnd, (float) end);
                }
            }
            maxEnd = Math.max(maxEnd, leftEnd);
        }
        return maxEnd == Float.NEGATIVE_INFINITY ? Float.MAX_VALUE : x - maxEnd;
    }

    /** Detected side-column gutter and the shared left edge of its lines. */
    private record SideColumnGutter(float gutter, float startX) {
    }

    /**
     * Applies the side-column gates for one candidate gutter.
     *
     * <p>The sidebar may be made of short labels, so its lines only have to
     * share one start edge. The main column must look like running prose
     * (single-cell lines with several words), which rejects figure labels,
     * short definition-list terms and table rows that also leave a small gap
     * in the left band.</p>
     *
     * @return shared sidebar start when the candidate passes, else
     *         {@code null}
     */
    private static Float sideColumnStart(List<PdfLine> lines, float x, float span, float left) {
        int starts = 0;
        int crossing = 0;
        int mainProse = 0;
        int mainProseAtCandidate = 0;
        float sideStartMin = Float.MAX_VALUE;
        float sideStartMax = Float.NEGATIVE_INFINITY;
        int sideLines = 0;
        for (PdfLine line : lines) {
            float start = line.x();
            float end = start + line.width();
            boolean mainProseLine = isMainProse(line);
            if (Math.abs(start - x) <= COLUMN_X_TOLERANCE) {
                starts++;
                if (mainProseLine) {
                    mainProseAtCandidate++;
                }
            }
            if (start < x
                    && end >= x - MAX_SIDE_GUTTER
                    && end <= x - MIN_SIDE_COLUMN_GUTTER) {
                sideLines++;
                sideStartMin = Math.min(sideStartMin, start);
                sideStartMax = Math.max(sideStartMax, start);
            }
            if (start < x - COLUMN_GUTTER_MARGIN && end > x + COLUMN_GUTTER_MARGIN) {
                crossing++;
            }
            // Table rows split into several wide-gap cells; a real main text
            // column starts with single-cell prose lines.
            if (start >= x - COLUMN_X_TOLERANCE && mainProseLine) {
                mainProse++;
            }
        }
        if (starts < MIN_COLUMN_STARTS
                || sideLines < MIN_COLUMN_STARTS
                || crossing < MIN_SIDE_CROSSING_LINES
                || mainProse < MIN_MAIN_COLUMN_PROSE_LINES) {
            return null;
        }
        // Figure labels can sit near a gutter but rarely align on one edge.
        if (sideStartMax - sideStartMin > COLUMN_X_TOLERANCE) {
            return null;
        }
        // The sidebar must be a real band, not an indent inside a column.
        if (x - sideStartMin < span * SIDE_COLUMN_MIN_WIDTH_FRACTION) {
            return null;
        }
        // It must also sit at the page margin, not at a body/table indent.
        if (sideStartMin - left > span * SIDE_COLUMN_MAX_START_OFFSET_FRACTION) {
            return null;
        }
        // The gutter must carry the dominant run of main-column prose. On a
        // table or bullet page the body text starts at the page margin and an
        // indented continuation column only holds a minority of the prose;
        // cutting at that indent splits words.
        if (mainProseAtCandidate < dominantProseCount(lines)) {
            return null;
        }
        return sideStartMin;
    }

    private static boolean isMainProse(PdfLine line) {
        return line.cells().size() <= 1
                && line.text().strip().split("\\s+").length >= MIN_MAIN_COLUMN_WORDS;
    }

    private static int dominantProseCount(List<PdfLine> lines) {
        int best = 0;
        for (PdfLine line : lines) {
            if (!isMainProse(line)) {
                continue;
            }
            int count = 0;
            for (PdfLine other : lines) {
                if (isMainProse(other)
                        && Math.abs(other.x() - line.x()) <= COLUMN_X_TOLERANCE) {
                    count++;
                }
            }
            best = Math.max(best, count);
        }
        return best;
    }

    /**
     * Width of the glyph-free strip immediately left of a candidate column
     * start, measured next to the body of the second column.
     *
     * <p>Only ink between the first and last line of the mid-page zone counts.
     * That zone contains the whole right column, while running headers and
     * footers start at the left page margin. On page 142 of the Db2 z/OS codes
     * book the footer reaches into the gutter band and would otherwise hide a
     * 28 pt corridor that is empty for the whole body of the page. Measuring
     * against the zone, not against each candidate's own lines, keeps the
     * page-477 rule intact: bullets at the column start still sit in the strip
     * left of an indent candidate.</p>
     *
     * <p>The strip ends at the rightmost glyph <em>edge</em> left of the
     * candidate. Rasterising glyphs into 0.5 pt bins used to quantise a real
     * gutter down: on page 223 the left column is justified to x = 341.01 while
     * the right column starts at x = 346.02, so the gutter is 5 pt wide, but a
     * bin scan plus the old epsilon reported 4.5 pt and the 6 pt gate rejected
     * the page. Glyphs of the candidate column itself are skipped; PDFBox
     * reports their left edge with sub-point jitter.</p>
     */
    private static float corridorWidth(List<PdfLine> lines, List<TextPosition> positions,
            float left, float x, float zoneStart) {
        float yFrom = Float.MAX_VALUE;
        float yTo = Float.NEGATIVE_INFINITY;
        for (PdfLine line : lines) {
            if (line.x() >= zoneStart) {
                yFrom = Math.min(yFrom, line.y());
                yTo = Math.max(yTo, line.y());
            }
        }
        if (yFrom > yTo) {
            return 0f;
        }
        float corridorStart = left;
        for (TextPosition glyph : positions) {
            if (glyph == null) {
                continue;
            }
            String unicode = glyph.getUnicode();
            if (unicode == null || unicode.isBlank()) {
                continue;
            }
            double y = glyph.getYDirAdj();
            if (y < yFrom - LINE_Y_TOLERANCE || y > yTo + LINE_Y_TOLERANCE) {
                continue;
            }
            double start = glyph.getXDirAdj();
            double end = start + Math.max(0, glyph.getWidthDirAdj());
            if (start >= x - COLUMN_EDGE_JITTER) {
                // The candidate column's own left edge, possibly rounded up or
                // down by PDFBox; it is not ink between the columns.
                continue;
            }
            if (end > x) {
                // Ink that reaches across the candidate leaves no corridor.
                return 0f;
            }
            corridorStart = Math.max(corridorStart, (float) end);
        }
        return x - corridorStart;
    }

    /**
     * Splits each baseline group at the column gutter and returns two-column
     * reading order: left column top-to-bottom, then right column. A group with
     * a glyph crossing the gutter is a full-width heading or table row and
     * starts a new band, so it cannot be mistaken for two column lines.
     */
    private static List<PdfLine> columnLines(List<List<TextPosition>> groups, float gutter,
            int page) {
        return columnLines(groups, gutter, page, null);
    }

    /**
     * Column split with an optional sidebar left edge.
     *
     * <p>On a side-column page a full-width heading or footer often starts at
     * the page margin, a few points left of the sidebar edge. Such a line is
     * still a band even when a word gap happens to sit exactly on the gutter
     * and no single glyph crosses it; splitting there would cut the heading in
     * the middle of a word. A group that starts clearly left of the sidebar
     * edge and reaches across the gutter is therefore always kept whole.</p>
     */
    private static List<PdfLine> columnLines(List<List<TextPosition>> groups, float gutter,
            int page, Float sideColumnStart) {
        List<PdfLine> result = new ArrayList<>();
        List<PdfLine> left = new ArrayList<>();
        List<PdfLine> right = new ArrayList<>();
        for (List<TextPosition> group : groups) {
            if (sideColumnStart != null && isSideColumnBand(group, gutter, sideColumnStart)) {
                flushColumns(result, left, right);
                PdfLine band = toLine(group, page);
                if (band != null) {
                    result.add(band);
                }
                continue;
            }
            List<TextPosition> leftGlyphs = new ArrayList<>();
            List<TextPosition> rightGlyphs = new ArrayList<>();
            boolean spansGutter = false;
            for (TextPosition glyph : group) {
                double start = glyph.getXDirAdj();
                double end = start + Math.max(0, glyph.getWidthDirAdj());
                if (start < gutter - 0.5 && end > gutter + 0.5) {
                    spansGutter = true;
                    break;
                }
                if (end <= gutter + 0.5) {
                    leftGlyphs.add(glyph);
                } else {
                    rightGlyphs.add(glyph);
                }
            }
            if (spansGutter) {
                flushColumns(result, left, right);
                PdfLine span = toLine(group, page);
                if (span != null) {
                    result.add(span);
                }
                continue;
            }
            PdfLine leftLine = toLine(leftGlyphs, page);
            if (leftLine != null) {
                left.add(leftLine);
            }
            PdfLine rightLine = toLine(rightGlyphs, page);
            if (rightLine != null) {
                right.add(rightLine);
            }
        }
        flushColumns(result, left, right);
        return List.copyOf(result);
    }

    private static boolean isSideColumnBand(List<TextPosition> group, float gutter,
            float sideColumnStart) {
        double minX = Double.MAX_VALUE;
        double maxEnd = Double.NEGATIVE_INFINITY;
        for (TextPosition glyph : group) {
            String unicode = glyph.getUnicode();
            if (unicode == null || unicode.isBlank()) {
                continue;
            }
            double start = glyph.getXDirAdj();
            double end = start + Math.max(0, glyph.getWidthDirAdj());
            minX = Math.min(minX, start);
            maxEnd = Math.max(maxEnd, end);
        }
        // A full-width heading may start only a few points left of the
        // sidebar edge (page 271: 3.6 pt). Keep a 1.5 pt margin so the
        // heading is treated as a band, not split at a word gap on the
        // gutter, while a genuine sidebar label at the shared edge still
        // splits.
        return minX < sideColumnStart - 1.5f
                && maxEnd > gutter + COLUMN_EDGE_JITTER;
    }

    private static void flushColumns(List<PdfLine> result, List<PdfLine> left,
            List<PdfLine> right) {
        result.addAll(left);
        result.addAll(right);
        left.clear();
        right.clear();
    }

    private static PdfLine toLine(List<TextPosition> glyphs, int page) {
        if (glyphs.isEmpty()) {
            return null;
        }
        List<TextPosition> ordered = new ArrayList<>(glyphs);
        ordered.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));

        StyleRuns raw = new StyleRuns();
        double previousEnd = Double.NEGATIVE_INFINITY;
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        List<PdfCell> cells = new ArrayList<>();
        int cellStart = 0;
        double cellStartX = Double.NaN;

        for (TextPosition glyph : ordered) {
            String unicode = glyph.getUnicode();
            if (unicode == null || unicode.isEmpty()) {
                continue;
            }
            unicode = unicode.replace('\u00A0', ' ').replace('\t', ' ');
            double startX = glyph.getXDirAdj();
            double endX = startX + Math.max(0, glyph.getWidthDirAdj());
            String fontName = glyph.getFont() == null ? "" : glyph.getFont().getName();
            boolean bold = isBoldFont(fontName);
            boolean italic = isItalicFont(fontName);
            boolean monospaced = isMonospacedFont(fontName);
            if (Double.isNaN(cellStartX)) {
                cellStartX = startX;
            }

            if (previousEnd > Double.NEGATIVE_INFINITY
                    && !unicode.isEmpty()
                    && !Character.isWhitespace(unicode.charAt(0))
                    && !raw.endsWithSpace()) {
                double gap = startX - previousEnd;
                double fontSize = Math.max(0.5, glyph.getFontSizeInPt());
                double spaceWidth = Math.max(0.5, fontSize * 0.5);
                if (gap > spaceWidth * 0.6) {
                    int spaces = (int) Math.round(gap / spaceWidth);
                    spaces = Math.max(1, Math.min(MAX_GAP_SPACES, spaces));
                    if (spaces >= 2) {
                        // A wide gap is the same cell boundary the table
                        // detector uses; remember the exact glyph edges so
                        // alignment does not depend on the character offset.
                        addRawCell(cells, raw.text(), cellStart, cellStartX, previousEnd);
                        raw.append(" ".repeat(spaces), bold, italic, monospaced);
                        cellStart = raw.text().length();
                        cellStartX = startX;
                    } else {
                        raw.append(" ", bold, italic, monospaced);
                    }
                } else if (gap > fontSize * 0.18) {
                    raw.append(" ", bold, italic, monospaced);
                }
            }

            raw.append(unicode, bold, italic, monospaced);
            previousEnd = Math.max(previousEnd, endX);
            minX = Math.min(minX, startX);
            maxX = Math.max(maxX, endX);
        }

        if (raw.isEmpty() || minX == Double.POSITIVE_INFINITY) {
            return null;
        }
        String text = cleanLineText(raw.text());
        if (text.isBlank()) {
            return null;
        }
        if (!Double.isNaN(cellStartX)) {
            addRawCell(cells, raw.text(), cellStart, cellStartX, maxX);
        }
        List<InlineSpan> spans = cleanLineSpans(raw.spans());
        spans = InlineSpans.verified(spans, text);

        return new PdfLine(
                text,
                (float) minX,
                baselineY(ordered),
                (float) Math.max(0, maxX - minX),
                dominantFontSize(ordered),
                dominantStyle(ordered, PdfLayoutExtractor::isBoldFont),
                dominantStyle(ordered, PdfLayoutExtractor::isItalicFont),
                dominantStyle(ordered, PdfLayoutExtractor::isMonospacedFont),
                page,
                spans,
                cells);
    }

    private static void addRawCell(List<PdfCell> cells, String raw, int start, double startX,
            double endX) {
        if (start < 0 || start >= raw.length()) {
            return;
        }
        String value = cleanLineText(raw.substring(start)).strip();
        if (!value.isEmpty()) {
            cells.add(new PdfCell(value, (float) startX, (float) endX));
        }
    }

    /**
     * Accumulates per-glyph text and style. Adjacent glyphs with the same font
     * style collapse into one run, so a line produces a handful of spans
     * instead of one span per character.
     */
    private static final class StyleRuns {

        private final List<InlineSpan> spans = new ArrayList<>();
        private StringBuilder current = new StringBuilder();
        private boolean bold;
        private boolean italic;
        private boolean monospaced;

        private void append(String text, boolean bold, boolean italic, boolean monospaced) {
            if (text == null || text.isEmpty()) {
                return;
            }
            if (current.length() > 0
                    && (this.bold != bold || this.italic != italic
                            || this.monospaced != monospaced)) {
                flush();
            }
            this.bold = bold;
            this.italic = italic;
            this.monospaced = monospaced;
            current.append(text);
        }

        private void flush() {
            if (current.length() > 0) {
                spans.add(new InlineSpan(current.toString(), bold, italic, monospaced));
                current = new StringBuilder();
            }
        }

        private boolean isEmpty() {
            return current.length() == 0 && spans.isEmpty();
        }

        private boolean endsWithSpace() {
            return current.length() > 0
                    && current.charAt(current.length() - 1) == ' ';
        }

        private String text() {
            StringBuilder text = new StringBuilder();
            for (InlineSpan span : spans) {
                text.append(span.text());
            }
            return text.append(current).toString();
        }

        private List<InlineSpan> spans() {
            List<InlineSpan> result = new ArrayList<>(spans);
            if (current.length() > 0) {
                result.add(new InlineSpan(current.toString(), bold, italic, monospaced));
            }
            return InlineSpans.compact(result);
        }
    }

    /**
     * Baseline of the dominant (largest) font in the line. A merged inline
     * marker may sit a few points above the host; taking the leftmost glyph
     * would shift the whole line and distort line-height and footer math.
     */
    private static float baselineY(List<TextPosition> glyphs) {
        float bestSize = -Float.MAX_VALUE;
        float baseline = 0f;
        for (TextPosition glyph : glyphs) {
            float size = glyph.getFontSizeInPt();
            if (size > bestSize) {
                bestSize = size;
                baseline = (float) glyph.getYDirAdj();
            }
        }
        return baseline;
    }

    /**
     * Keeps leading indentation and table-cell gaps, but removes trailing
     * whitespace and control characters.
     */
    private static String cleanLineText(String raw) {
        String value = raw
                .replace('\u2028', ' ')
                .replace('\u2029', ' ')
                .replace('\f', ' ')
                .replace('\u000B', ' ');
        return value.stripTrailing();
    }

    /** Applies {@link #cleanLineText(String)} to every run without losing styles. */
    private static List<InlineSpan> cleanLineSpans(List<InlineSpan> spans) {
        List<InlineSpan> cleaned = new ArrayList<>(spans.size());
        for (InlineSpan span : spans) {
            cleaned.add(new InlineSpan(
                    span.text()
                            .replace('\u2028', ' ')
                            .replace('\u2029', ' ')
                            .replace('\f', ' ')
                            .replace('\u000B', ' '),
                    span.bold(), span.italic(), span.monospaced()));
        }
        return InlineSpans.stripTrailing(cleaned);
    }

    private static float dominantFontSize(List<TextPosition> glyphs) {
        Map<Float, Integer> weights = new HashMap<>();
        for (TextPosition glyph : glyphs) {
            String unicode = glyph.getUnicode();
            if (unicode == null) {
                continue;
            }
            float size = Math.round(glyph.getFontSizeInPt() * 10f) / 10f;
            weights.merge(size, Math.max(1, unicode.length()), Integer::sum);
        }
        return heaviest(weights, 0f);
    }

    /**
     * @param matchesFont predicate that classifies a font name, for example
     *                    {@link #isBoldFont(String)}
     */
    private static boolean dominantStyle(List<TextPosition> glyphs,
            Predicate<String> matchesFont) {
        Map<Boolean, Integer> weights = new HashMap<>();
        for (TextPosition glyph : glyphs) {
            String unicode = glyph.getUnicode();
            if (unicode == null) {
                continue;
            }
            String name = glyph.getFont() == null ? "" : glyph.getFont().getName();
            weights.merge(matchesFont.test(name), Math.max(1, unicode.length()), Integer::sum);
        }
        int matching = weights.getOrDefault(Boolean.TRUE, 0);
        int total = matching + weights.getOrDefault(Boolean.FALSE, 0);
        return total > 0 && matching * 2 > total;
    }

    private static float heaviest(Map<Float, Integer> weights, float fallback) {
        float best = fallback;
        int bestWeight = -1;
        for (Map.Entry<Float, Integer> entry : weights.entrySet()) {
            if (entry.getValue() > bestWeight) {
                best = entry.getKey();
                bestWeight = entry.getValue();
            }
        }
        return best;
    }

    static boolean isBoldFont(String fontName) {
        if (fontName == null) {
            return false;
        }
        String name = fontName.toLowerCase(Locale.ROOT);
        return name.contains("bold")
                || name.contains("black")
                || name.contains("heavy")
                || name.contains("semibold")
                || name.contains("demi");
    }

    static boolean isItalicFont(String fontName) {
        if (fontName == null) {
            return false;
        }
        String name = fontName.toLowerCase(Locale.ROOT);
        return name.contains("italic")
                || name.contains("oblique")
                || name.contains("slanted");
    }

    static boolean isMonospacedFont(String fontName) {
        if (fontName == null) {
            return false;
        }
        String name = fontName.toLowerCase(Locale.ROOT);
        return name.contains("mono")
                || name.contains("courier")
                || name.contains("consolas")
                || name.contains("menlo")
                || name.contains("inconsolata")
                || name.contains("lucida console")
                || name.contains("lucidaconsole");
    }

    // ------------------------------------------------------------------
    // Classification
    // ------------------------------------------------------------------

    /**
     * Classifies extracted lines into layout blocks.
     *
     * <p>Deterministic and free of I/O. Input order is preserved; lines are
     * expected to be in reading order, as produced by
     * {@link #extract(PDDocument)}.</p>
     *
     * @param pages extracted pages, may be {@code null}
     * @return blocks in document order, never {@code null}
     */
    public List<PdfBlock> classify(List<PdfPage> pages) {
        if (pages == null || pages.isEmpty()) {
            return List.of();
        }
        Stats stats = stats(pages);
        List<PdfBlock> blocks = new ArrayList<>();

        for (PdfPage page : pages) {
            if (page == null || page.lines().isEmpty()) {
                continue;
            }
            List<PdfLine> lines = page.lines();
            int index = mergePageBreakCatalogTitle(blocks, lines, stats);
            while (index < lines.size()) {
                PdfLine line = lines.get(index);
                if (TextNormalizer.normalizeProse(line.text()).isEmpty()) {
                    index++;
                    continue;
                }

                int tableEnd = tableEnd(lines, index, stats);
                if (tableEnd >= index) {
                    blocks.add(block(PdfBlockKind.TABLE, lines, index, tableEnd, true));
                    index = tableEnd + 1;
                    continue;
                }

                // Two-column key/value tables never reach tableEnd because the
                // three-cell gate protects the footer pass. Detect them from
                // exact cell geometry before the catalogue-entry rules: bold
                // code rows otherwise look like one entry per row.
                int twoColumnEnd = twoColumnTableEnd(lines, index, stats);
                if (twoColumnEnd >= index) {
                    blocks.add(block(PdfBlockKind.TABLE, lines, index, twoColumnEnd, true));
                    index = twoColumnEnd + 1;
                    continue;
                }

                // Catalogue entries start with a bold code title. Detect them
                // before the bold-body rule: the old workaround kept the title
                // whole by calling it a TABLE (and thereby detached it from its
                // body), while a single-line title fell through to prose and
                // ended up at the tail of whatever chunk preceded it. A real
                // aligned table was already consumed above.
                int catalogEnd = catalogEntryEnd(lines, index, stats);
                if (catalogEnd >= index) {
                    blocks.add(block(PdfBlockKind.CATALOG_ENTRY, lines, index, catalogEnd, false));
                    index = catalogEnd + 1;
                    continue;
                }

                // IBM error-code catalogs set the SQLCODE message in bold body
                // text across several lines. Those are table/prose content, not
                // a section heading; classifying them as headings shredded the
                // -803 text into tiny blocks.
                int boldRunEnd = boldBodyRunEnd(lines, index, stats);
                if (boldRunEnd >= index) {
                    PdfBlockKind kind = SQL_CODE_ROW.matcher(
                            TextNormalizer.normalizeProse(line.text())).matches()
                                    ? PdfBlockKind.TABLE : PdfBlockKind.PROSE;
                    blocks.add(block(kind, lines, index, boldRunEnd,
                            kind == PdfBlockKind.TABLE));
                    index = boldRunEnd + 1;
                    continue;
                }

                if (isHeading(line, stats)) {
                    int headingEnd = headingEnd(lines, index, stats);
                    blocks.add(block(PdfBlockKind.HEADING, lines, index, headingEnd, false));
                    index = headingEnd + 1;
                    continue;
                }

                if (isCodeLine(line)) {
                    int codeEnd = codeEnd(lines, index, stats);
                    blocks.add(block(PdfBlockKind.CODE, lines, index, codeEnd, true));
                    index = codeEnd + 1;
                    continue;
                }

                // COBOL syntax diagrams are set in a smaller proportional font
                // than the body and place several tokens on each visual row.
                // Treating them as prose joins the rows with spaces and turns
                // the diagram into misleading running text.
                if (isSyntaxLine(line, stats)) {
                    int syntaxEnd = syntaxEnd(lines, index, stats);
                    blocks.add(block(PdfBlockKind.SYNTAX, lines, index, syntaxEnd, true));
                    index = syntaxEnd + 1;
                    continue;
                }

                if (listItem(line) != null) {
                    int listEnd = listEnd(lines, index, stats);
                    blocks.add(listBlock(lines, index, listEnd));
                    index = listEnd + 1;
                    continue;
                }

                if (isCaption(line, stats)) {
                    String caption = TextNormalizer.normalizeProse(line.text());
                    List<InlineSpan> captionSpans = line.spans().stream().anyMatch(InlineSpan::styled)
                            ? normalizeSpans(line.spans(), true, caption)
                            : List.of();
                    blocks.add(new PdfBlock(
                            PdfBlockKind.CAPTION,
                            caption,
                            line.page(), line.page(),
                            captionSpans));
                    index++;
                    continue;
                }

                int proseEnd = proseEnd(lines, index, stats);
                blocks.add(block(PdfBlockKind.PROSE, lines, index, proseEnd, false));
                index = proseEnd + 1;
            }
        }
        return PdfTableMerger.merge(blocks);
    }

    private static PdfBlock block(
            PdfBlockKind kind, List<PdfLine> lines, int from, int to, boolean keepLineBreaks) {
        if (kind == PdfBlockKind.TABLE) {
            return tableBlock(lines, from, to);
        }
        StringBuilder joined = new StringBuilder();
        List<InlineSpan> joinedSpans = new ArrayList<>();
        boolean hasStyles = false;
        for (int i = from; i <= to; i++) {
            if (joined.length() > 0) {
                joined.append(keepLineBreaks ? '\n' : ' ');
                joinedSpans.add(InlineSpan.plain(keepLineBreaks ? "\n" : " "));
            }
            joined.append(lines.get(i).text().stripTrailing());
            List<InlineSpan> lineSpans = InlineSpans.stripTrailing(lines.get(i).spans());
            if (lineSpans.stream().anyMatch(InlineSpan::styled)) {
                hasStyles = true;
            }
            joinedSpans.addAll(lineSpans);
        }
        String text = keepLineBreaks
                ? TextNormalizer.normalizeBlock(joined.toString())
                : TextNormalizer.normalizeProse(joined.toString());
        List<InlineSpan> spans = hasStyles
                ? normalizeSpans(joinedSpans, !keepLineBreaks, text)
                : List.of();
        return new PdfBlock(
                kind,
                text,
                lines.get(from).page(),
                lines.get(to).page(),
                spans);
    }

    /**
     * Builds a canonical Markdown table from the exact cell edges. Empty cells
     * stay empty and columns are aligned by their left edge instead of by a
     * character offset, so the renderer no longer has to repair shifted rows.
     *
     * <p>Headerless tables get an all-empty header row; the renderer recognizes
     * it and emits {@code <tbody>} without a synthetic header. A layout rule
     * directly below the first row is treated as a header separator.</p>
     */
    private static PdfBlock tableBlock(List<PdfLine> lines, int from, int to) {
        List<List<Cell>> rows = new ArrayList<>();
        boolean ruleBelowFirst = false;
        int textRows = 0;
        for (int i = from; i <= to; i++) {
            List<Cell> cells = cells(lines.get(i));
            if (cells.isEmpty()) {
                continue;
            }
            if (isRuleCells(cells)) {
                if (textRows == 1) {
                    ruleBelowFirst = true;
                }
                continue;
            }
            rows.add(cells);
            textRows++;
        }
        rows = mergeWrappedRows(rows);
        if (rows.size() < 2) {
            return plainBlock(PdfBlockKind.TABLE, lines, from, to);
        }
        int maxColumns = rows.stream().mapToInt(List::size).max().orElse(0);
        int modeColumns = dominantCellCount(rows);
        // A single corrupt row must not widen the whole table. A four-column
        // header above two-column data is still legitimate, so only collapse
        // to the mode when a row has more than twice the usual cell count.
        int columns = maxColumns > modeColumns * 2 ? modeColumns : maxColumns;
        if (columns < 2) {
            return plainBlock(PdfBlockKind.TABLE, lines, from, to);
        }

        List<Cell> template = rows.stream()
                .filter(row -> row.size() == columns)
                .findFirst()
                .orElse(rows.get(0));
        List<Float> columnStarts = template.stream().map(Cell::startX).sorted().toList();
        List<List<String>> grid = new ArrayList<>(rows.size());
        for (List<Cell> row : rows) {
            List<String> cells = new ArrayList<>(java.util.Collections.nCopies(columns, ""));
            boolean[] used = new boolean[columns];
            for (Cell cell : row) {
                int column = columnIndex(columnStarts, cell.startX(), used);
                if (column >= 0) {
                    cells.set(column, escapeTableCell(cell.text()));
                    used[column] = true;
                }
            }
            grid.add(cells);
        }

        boolean header = ruleBelowFirst
                || looksLikeHeader(grid.get(0));
        List<List<String>> outRows = new ArrayList<>(grid.size() + 1);
        if (!header) {
            outRows.add(new ArrayList<>(java.util.Collections.nCopies(columns, "")));
        }
        outRows.addAll(grid);
        StringBuilder markdown = new StringBuilder();
        appendMarkdownRow(markdown, outRows.get(0));
        appendMarkdownSeparator(markdown, columns);
        for (int i = 1; i < outRows.size(); i++) {
            appendMarkdownRow(markdown, outRows.get(i));
        }
        return new PdfBlock(
                PdfBlockKind.TABLE,
                markdown.toString().stripTrailing(),
                lines.get(from).page(),
                lines.get(to).page());
    }

    private static PdfBlock plainBlock(
            PdfBlockKind kind, List<PdfLine> lines, int from, int to) {
        StringBuilder joined = new StringBuilder();
        for (int i = from; i <= to; i++) {
            if (joined.length() > 0) {
                joined.append('\n');
            }
            joined.append(lines.get(i).text().stripTrailing());
        }
        return new PdfBlock(kind, TextNormalizer.normalizeBlock(joined.toString()),
                lines.get(from).page(), lines.get(to).page());
    }

    /**
     * Assigns a cell to the last column whose left edge is at or before the
     * cell. Right-aligned numeric cells land in the same column as their
     * left-aligned header, and already-used slots push the cell to the next
     * free column.
     */
    private static int columnIndex(List<Float> columnStarts, float cellStart, boolean[] used) {
        int candidate = 0;
        for (int i = 0; i < columnStarts.size(); i++) {
            if (columnStarts.get(i) <= cellStart + TABLE_X_TOLERANCE) {
                candidate = i;
            }
        }
        for (int i = candidate; i < used.length; i++) {
            if (!used[i]) {
                return i;
            }
        }
        for (int i = 0; i < candidate; i++) {
            if (!used[i]) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Joins a cell that a PDF wrapped onto the next visual row. IBM tables
     * frequently break a long identifier or data type across two rows
     * ({@code xs:nonNegativeInteg} / {@code er}). Both cells are short
     * fragments that continue the previous row's cells without a space.
     */
    private static List<List<Cell>> mergeWrappedRows(List<List<Cell>> rows) {
        List<List<Cell>> merged = new ArrayList<>(rows.size());
        for (List<Cell> row : rows) {
            if (!merged.isEmpty() && isWrappedContinuation(
                    merged.get(merged.size() - 1), row)) {
                merged.set(merged.size() - 1,
                        joinCells(merged.get(merged.size() - 1), row));
            } else {
                merged.add(row);
            }
        }
        return merged;
    }

    private static boolean isWrappedContinuation(List<Cell> previous, List<Cell> current) {
        if (previous.size() < 2 || previous.size() != current.size()) {
            return false;
        }
        String previousLeft = previous.get(0).text().strip();
        String currentLeft = current.get(0).text().strip();
        String previousRight = previous.get(previous.size() - 1).text().strip();
        String currentRight = current.get(current.size() - 1).text().strip();
        boolean leftFragment = previousLeft.length() >= 6
                && (Character.isUpperCase(previousLeft.charAt(previousLeft.length() - 1))
                        || previousLeft.endsWith("_"))
                && currentLeft.length() <= 12
                && currentLeft.matches("[A-Z0-9_]+");
        boolean rightFragment = previousRight.length() >= 8 && currentRight.length() <= 4;
        return leftFragment && rightFragment;
    }

    private static List<Cell> joinCells(List<Cell> previous, List<Cell> current) {
        List<Cell> joined = new ArrayList<>(previous.size());
        for (int i = 0; i < previous.size(); i++) {
            Cell left = previous.get(i);
            Cell right = current.get(i);
            joined.add(new Cell(left.text() + right.text(),
                    left.startX(), Math.max(left.endX(), right.endX())));
        }
        return joined;
    }

    private static int dominantCellCount(List<List<Cell>> rows) {
        Map<Integer, Integer> frequencies = new HashMap<>();
        int mode = 0;
        int best = 0;
        for (List<Cell> row : rows) {
            int count = frequencies.merge(row.size(), 1, Integer::sum);
            if (count > best) {
                best = count;
                mode = row.size();
            }
        }
        return mode;
    }

    private static boolean isRuleCells(List<Cell> cells) {
        for (Cell cell : cells) {
            if (!RULE_CELL.matcher(cell.text().strip()).matches()) {
                return false;
            }
        }
        return !cells.isEmpty();
    }

    private static final Pattern RULE_CELL = Pattern.compile("[-=_]{2,}");

    private static String escapeTableCell(String value) {
        return (value == null ? "" : value)
                .replace("|", "\\|")
                .replace('\n', ' ')
                .replace('\r', ' ')
                .strip();
    }

    private static void appendMarkdownRow(StringBuilder out, List<String> cells) {
        out.append('|');
        for (String cell : cells) {
            out.append(' ').append(cell).append(" |");
        }
        out.append('\n');
    }

    private static void appendMarkdownSeparator(StringBuilder out, int columns) {
        out.append('|');
        for (int i = 0; i < columns; i++) {
            out.append(" --- |");
        }
        out.append('\n');
    }

    private static boolean looksLikeHeader(List<String> row) {
        if (row == null || row.isEmpty()) {
            return false;
        }
        String first = row.get(0).strip();
        boolean firstStartsDigit = !first.isEmpty() && Character.isDigit(first.charAt(0));
        int letterCells = 0;
        int nonLetterCells = 0;
        for (String cell : row) {
            String value = cell.strip();
            if (value.isEmpty()) {
                continue;
            }
            if (value.chars().anyMatch(Character::isLetter)) {
                letterCells++;
            } else {
                nonLetterCells++;
            }
        }
        return letterCells > 0 && !firstStartsDigit && letterCells >= nonLetterCells;
    }

    /**
     * Applies the same normalization as {@link TextNormalizer} to the styled
     * runs and verifies the result against the already normalized block text.
     * Any divergence (an exotic Unicode composition, for example) drops the
     * styles rather than letting presentation text drift from retrieval text.
     */
    private static List<InlineSpan> normalizeSpans(List<InlineSpan> spans, boolean prose,
            String expected) {
        if (spans == null || spans.isEmpty()) {
            return List.of();
        }
        String raw = InlineSpans.text(spans);
        List<StyledChar> cleaned = cleanStyledCharacters(spans);
        List<StyledChar> normalized = prose
                ? normalizeStyledProse(cleaned)
                : normalizeStyledBlock(cleaned);
        String actual = styledText(normalized);
        if (!actual.equals(expected)) {
            return InlineSpans.verified(List.of(), expected);
        }
        return InlineSpans.verified(toSpans(normalized), expected);
    }

    private record StyledChar(char value, boolean bold, boolean italic, boolean monospaced) {
    }

    private static String styledText(List<StyledChar> chars) {
        StringBuilder text = new StringBuilder(chars.size());
        for (StyledChar character : chars) {
            text.append(character.value());
        }
        return text.toString();
    }

    private static List<InlineSpan> toSpans(List<StyledChar> chars) {
        List<InlineSpan> spans = new ArrayList<>();
        StringBuilder run = new StringBuilder();
        boolean bold = false;
        boolean italic = false;
        boolean monospaced = false;
        for (StyledChar character : chars) {
            if (run.length() > 0
                    && (character.bold() != bold || character.italic() != italic
                            || character.monospaced() != monospaced)) {
                spans.add(new InlineSpan(run.toString(), bold, italic, monospaced));
                run = new StringBuilder();
            }
            bold = character.bold();
            italic = character.italic();
            monospaced = character.monospaced();
            run.append(character.value());
        }
        if (run.length() > 0) {
            spans.add(new InlineSpan(run.toString(), bold, italic, monospaced));
        }
        return InlineSpans.compact(spans);
    }

    private static List<StyledChar> cleanStyledCharacters(List<InlineSpan> spans) {
        String raw = InlineSpans.text(spans);
        List<StyledChar> result = new ArrayList<>(raw.length());
        int offset = 0;
        for (InlineSpan span : spans) {
            int end = offset + span.text().length();
            for (int i = offset; i < end; i++) {
                result.add(new StyledChar(raw.charAt(i),
                        span.bold(), span.italic(), span.monospaced()));
            }
            offset = end;
        }

        List<StyledChar> cleaned = new ArrayList<>(result.size());
        for (int i = 0; i < result.size();) {
            int codePoint = raw.codePointAt(i);
            int width = Character.charCount(codePoint);
            StyledChar style = result.get(i);
            if (codePoint == '\r') {
                boolean followedByLineFeed = i + width < raw.length()
                        && raw.charAt(i + width) == '\n';
                if (!followedByLineFeed) {
                    cleaned.add(new StyledChar('\n', style.bold(), style.italic(),
                            style.monospaced()));
                }
                i += width;
                continue;
            }
            String normalized = Normalizer.normalize(
                    new String(Character.toChars(codePoint)), Normalizer.Form.NFKC);
            normalized = applyLigatures(normalized);
            for (int c = 0; c < normalized.length(); c++) {
                char value = normalized.charAt(c);
                if (value == '\u00A0' || value == '\u2007'
                        || value == '\u2009' || value == '\u202F') {
                    value = ' ';
                }
                cleaned.add(new StyledChar(value, style.bold(), style.italic(),
                        style.monospaced()));
            }
            i += width;
        }
        return cleaned;
    }

    private static String applyLigatures(String value) {
        return value
                .replace("\uFB00", "ff")
                .replace("\uFB01", "fi")
                .replace("\uFB02", "fl")
                .replace("\uFB03", "ffi")
                .replace("\uFB04", "ffl")
                .replace("\uFB05", "st")
                .replace("\uFB06", "st");
    }

    private static List<StyledChar> normalizeStyledProse(List<StyledChar> chars) {
        List<StyledChar> withoutSoftHyphens = removeSoftHyphenation(chars);
        List<StyledChar> collapsed = new ArrayList<>(withoutSoftHyphens.size());
        boolean pendingSpace = false;
        for (StyledChar character : withoutSoftHyphens) {
            if (isRegexWhitespace(character.value())) {
                pendingSpace = true;
                continue;
            }
            if (pendingSpace && !collapsed.isEmpty()) {
                collapsed.add(new StyledChar(' ', character.bold(), character.italic(),
                        character.monospaced()));
            }
            pendingSpace = false;
            collapsed.add(character);
        }
        return collapsed;
    }

    private static List<StyledChar> removeSoftHyphenation(List<StyledChar> chars) {
        List<StyledChar> result = new ArrayList<>(chars.size());
        int index = 0;
        while (index < chars.size()) {
            char value = chars.get(index).value();
            if (value == '-' && !result.isEmpty()
                    && Character.isLetter(result.get(result.size() - 1).value())) {
                int after = index + 1;
                while (after < chars.size()
                        && (chars.get(after).value() == ' ' || chars.get(after).value() == '\t')) {
                    after++;
                }
                if (after < chars.size() && chars.get(after).value() == '\n') {
                    after++;
                    while (after < chars.size()
                            && (chars.get(after).value() == ' '
                                    || chars.get(after).value() == '\t')) {
                        after++;
                    }
                    if (after < chars.size() && Character.isLetter(chars.get(after).value())) {
                        index = after;
                        continue;
                    }
                }
            }
            result.add(chars.get(index));
            index++;
        }
        return result;
    }

    private static List<StyledChar> normalizeStyledBlock(List<StyledChar> chars) {
        List<StyledChar> withoutTrailingSpaces = new ArrayList<>(chars.size());
        for (int i = 0; i < chars.size(); i++) {
            char value = chars.get(i).value();
            if (value == ' ' || value == '\t') {
                int next = i + 1;
                while (next < chars.size()
                        && (chars.get(next).value() == ' ' || chars.get(next).value() == '\t')) {
                    next++;
                }
                if (next >= chars.size() || chars.get(next).value() == '\n') {
                    i = next - 1;
                    continue;
                }
            }
            withoutTrailingSpaces.add(chars.get(i));
        }

        List<StyledChar> withoutExcessBreaks = new ArrayList<>(withoutTrailingSpaces.size());
        int lineBreaks = 0;
        for (StyledChar character : withoutTrailingSpaces) {
            if (character.value() == '\n') {
                lineBreaks++;
                if (lineBreaks > 2) {
                    continue;
                }
            } else {
                lineBreaks = 0;
            }
            withoutExcessBreaks.add(character);
        }
        int start = 0;
        while (start < withoutExcessBreaks.size()
                && withoutExcessBreaks.get(start).value() == '\n') {
            start++;
        }
        List<StyledChar> result = new ArrayList<>(withoutExcessBreaks.subList(start,
                withoutExcessBreaks.size()));
        int end = result.size();
        while (end > 0 && Character.isWhitespace(result.get(end - 1).value())) {
            end--;
        }
        return new ArrayList<>(result.subList(0, end));
    }

    private static boolean isRegexWhitespace(char value) {
        return value == ' ' || value == '\t' || value == '\n'
                || value == '\u000B' || value == '\f' || value == '\r';
    }

    // ------------------------------------------------------------------
    // Table detection
    // ------------------------------------------------------------------

    /**
     * @return index of the last row of the table starting at {@code start}, or
     *         {@code -1} if this line does not start a usable table
     */
    private int tableEnd(List<PdfLine> lines, int start, Stats stats) {
        if (!isTableRow(lines.get(start))) {
            return -1;
        }
        int end = start;
        while (end + 1 < lines.size()) {
            PdfLine current = lines.get(end);
            PdfLine next = lines.get(end + 1);
            if (!isTableRow(next)) {
                break;
            }
            double gap = next.y() - current.y();
            double limit = TABLE_GAP_FACTOR * stats.medianLineHeight();
            if (gap < 0 || gap > Math.max(limit,
                    TABLE_GAP_FACTOR * Math.max(current.fontSize(), next.fontSize()))) {
                break;
            }
            end++;
        }
        if (end == start) {
            return -1;
        }
        if (!columnsLookAligned(lines.subList(start, end + 1))) {
            return -1;
        }
        return end;
    }

    /**
     * A table row has at least three cells separated by two or more spaces.
     *
     * <p>Package-visible because the parser uses the same definition when it
     * removes running footers: a line that looks like a table row is data and
     * must not be discarded just because it recurs on the same baseline.</p>
     */
    static boolean isTableRow(PdfLine line) {
        if (line == null || line.text().isBlank()) {
            return false;
        }
        return cells(line).size() >= 3;
    }

    /**
     * Compares approximated cell starts across consecutive rows. If exact
     * starts cannot be recovered (proportional fonts), an identical cell
     * count and an identical left edge are accepted as table structure.
     */
    private static boolean columnsLookAligned(List<PdfLine> rows) {
        int minCells = Integer.MAX_VALUE;
        float minX = Float.MAX_VALUE;
        float maxX = Float.NEGATIVE_INFINITY;
        boolean sameCellCount = true;
        int firstCount = -1;

        for (PdfLine row : rows) {
            List<Cell> cells = cells(row);
            if (cells.isEmpty()) {
                return false;
            }
            if (firstCount < 0) {
                firstCount = cells.size();
            } else if (firstCount != cells.size()) {
                sameCellCount = false;
            }
            minCells = Math.min(minCells, cells.size());
            minX = Math.min(minX, row.x());
            maxX = Math.max(maxX, row.x());
        }
        if (minCells < 3) {
            return false;
        }

        int alignedColumns = 0;
        for (int column = 0; column < minCells; column++) {
            float min = Float.MAX_VALUE;
            float max = Float.NEGATIVE_INFINITY;
            for (PdfLine row : rows) {
                float start = cellStartX(row, cells(row).get(column));
                min = Math.min(min, start);
                max = Math.max(max, start);
            }
            if (max - min <= TABLE_X_TOLERANCE) {
                alignedColumns++;
            }
        }
        if (alignedColumns >= 3) {
            return true;
        }
        return sameCellCount && maxX - minX <= TABLE_X_TOLERANCE;
    }

    /**
     * Returns the last line of a two-column key/value table starting at
     * {@code start}, or {@code -1} when the run does not look like a table.
     *
     * <p>Two-column tables are structurally invisible to {@link #tableEnd}
     * because {@link #isTableRow} requires three cells. The run must have at
     * least {@value #MIN_TWO_COLUMN_ROWS} rows, stable left and right column
     * edges from the exact glyph geometry, a real gutter and label-like left
     * cells. Index and table-of-contents runs are rejected explicitly.</p>
     */
    private static int twoColumnTableEnd(List<PdfLine> lines, int start, Stats stats) {
        if (!isTwoColumnRow(lines.get(start))) {
            return -1;
        }
        int end = start;
        while (end + 1 < lines.size()) {
            PdfLine current = lines.get(end);
            PdfLine next = lines.get(end + 1);
            if (!isTwoColumnRow(next)) {
                break;
            }
            double gap = next.y() - current.y();
            double limit = TWO_COLUMN_GAP_FACTOR * Math.max(stats.medianLineHeight(),
                    Math.max(current.fontSize(), next.fontSize()));
            if (gap < 0 || gap > limit) {
                break;
            }
            end++;
        }
        // A running footer can itself split into two cells ("762  Enterprise
        // COBOL ..."). It must not widen the table run. In production the
        // parser removes repeated footers first, but the extractor is also
        // used directly and must not depend on that pass.
        while (end > start && isFooterRow(lines.get(end))) {
            end--;
        }
        if (end - start + 1 < MIN_TWO_COLUMN_ROWS) {
            return -1;
        }
        List<PdfLine> run = lines.subList(start, end + 1);
        if (!twoColumnsLookAligned(run)
                || looksLikeIndexOrToc(run)
                || !looksLikeKeyValueTable(run)) {
            return -1;
        }
        return end;
    }

    private static boolean isFooterRow(PdfLine line) {
        List<Cell> cells = cells(line);
        if (cells.size() != 2) {
            return false;
        }
        String left = cells.get(0).text().strip();
        String right = cells.get(1).text().strip();
        if (left.matches("(?i)^(chapter|section|appendix|part)\\b.*")
                && right.matches("\\d{1,5}")) {
            return true;
        }
        return left.matches("\\d{1,5}")
                && right.length() >= 15
                && wordCount(right) >= 4;
    }

    private static boolean isTwoColumnRow(PdfLine line) {
        if (line == null || line.text().isBlank() || line.monospaced()) {
            return false;
        }
        List<Cell> cells = cells(line);
        return cells.size() == 2
                && !cells.get(0).text().isBlank()
                && !cells.get(1).text().isBlank();
    }

    private static boolean twoColumnsLookAligned(List<PdfLine> rows) {
        float minLeft = Float.MAX_VALUE;
        float maxLeft = Float.NEGATIVE_INFINITY;
        float minRight = Float.MAX_VALUE;
        float maxRight = Float.NEGATIVE_INFINITY;
        for (PdfLine row : rows) {
            List<Cell> cells = cells(row);
            Cell left = cells.get(0);
            Cell right = cells.get(1);
            if (right.startX() - left.endX() < MIN_TWO_COLUMN_GUTTER) {
                return false;
            }
            minLeft = Math.min(minLeft, left.startX());
            maxLeft = Math.max(maxLeft, left.startX());
            minRight = Math.min(minRight, right.startX());
            maxRight = Math.max(maxRight, right.startX());
        }
        if (maxLeft - minLeft > TABLE_X_TOLERANCE) {
            return false;
        }
        if (maxRight - minRight <= TABLE_X_TOLERANCE) {
            return true;
        }
        // Symbol matrices such as the COBOL reserved-word tables put a short
        // "X" in the right cell. Their two-cell split may come from glyph
        // spaces, so the approximated right edge is unstable; a uniform short
        // right column is still a reliable table signal.
        long distinctRight = rows.stream()
                .map(row -> cells(row).get(1).text())
                .distinct()
                .count();
        boolean shortRight = rows.stream()
                .allMatch(row -> cells(row).get(1).text().length() <= 4);
        if (shortRight && distinctRight <= 3) {
            return true;
        }
        // A table with single-token codes in the left column may right-align
        // numeric values in the second column, widening its start range. The
        // short, label-like left column still proves table structure.
        long shortLeft = rows.stream()
                .filter(row -> {
                    String left = cells(row).get(0).text().strip();
                    return left.length() <= 20 && wordCount(left) <= 3;
                })
                .count();
        return shortLeft * 5 >= rows.size() * 4 && maxRight - minRight <= 120;
    }

    /**
     * Index and TOC pages also split into two aligned columns. Dot leaders or
     * natural-language cells that both end in a page reference are the
     * distinguishing signals.
     */
    private static boolean looksLikeIndexOrToc(List<PdfLine> rows) {
        int dotted = 0;
        int naturalPageRefs = 0;
        int twoPageRefs = 0;
        for (PdfLine row : rows) {
            List<Cell> cells = cells(row);
            String left = cells.get(0).text().trim();
            String right = cells.get(1).text().trim();
            if (left.contains("..")) {
                dotted++;
            }
            boolean leftRef = PAGE_REFERENCE.matcher(left).matches();
            boolean rightRef = PAGE_REFERENCE.matcher(right).matches();
            boolean leftWord = NATURAL_WORD.matcher(left).find();
            boolean rightWord = NATURAL_WORD.matcher(right).find();
            if ((leftRef && (leftWord || rightWord))
                    || (rightRef && (leftWord || rightWord))) {
                naturalPageRefs++;
            }
            // "PUT ROUTINE 397 | 542": the entry text and its page number are
            // in the left cell, the second page number in the right cell.
            if (PAGE_REFERENCE.matcher(left).matches()
                    && NATURAL_WORD.matcher(left).find()
                    && right.matches("\\d{1,5}(?:\\s*[,;]\\s*\\d{1,5})*")) {
                twoPageRefs++;
            }
        }
        // Index pages mix entries with and without page numbers, so a strict
        // half is too weak for long runs; 40 % of entries is already clear.
        return dotted * 2 >= rows.size()
                || naturalPageRefs * 5 >= rows.size() * 2
                || twoPageRefs * 5 >= rows.size() * 2;
    }

    /**
     * A key/value table has a short label column. Reject definition-like prose
     * and hanging indents that merely align two long sentence columns.
     */
    private static boolean looksLikeKeyValueTable(List<PdfLine> rows) {
        int labelLike = 0;
        int proseRows = 0;
        int flowingProse = 0;
        int symbolRows = 0;
        Set<String> symbols = new HashSet<>();
        for (PdfLine row : rows) {
            List<Cell> cells = cells(row);
            String left = cells.get(0).text().strip();
            String right = cells.get(1).text().strip();
            // A bullet glyph or an invisible marker is not a key column. This
            // is the difference between a key/value table and a bullet list
            // whose marker happens to sit in its own wide-gap cell. A table of
            // distinct symbol keys (* / = $ , ; .) is still a table.
            if (!hasLetterOrDigit(left)) {
                symbolRows++;
                symbols.add(left);
                continue;
            }
            if (left.length() <= MAX_TWO_COLUMN_LEFT_CHARS
                    && wordCount(left) <= 5
                    && !left.endsWith(".")
                    && !left.contains(",")) {
                labelLike++;
            }
            if (wordCount(left) > 8 && wordCount(right) > 8) {
                proseRows++;
            }
            // In a two-column prose layout the left column ends mid-sentence
            // and the right column continues in lower case. A real key/value
            // table has short labels, not multi-word sentence starts.
            boolean rightSentence = wordCount(right) >= 3
                    && !right.isEmpty()
                    && Character.isLowerCase(right.charAt(0));
            if (wordCount(left) >= 3
                    && (left.endsWith(",") || left.endsWith("and")
                            || left.endsWith("the") || left.endsWith("of")
                            || left.endsWith("to") || left.endsWith("in")
                            || rightSentence)) {
                flowingProse++;
            }
        }
        boolean symbolTable = symbolRows * 4 >= rows.size() * 3 && symbols.size() >= 3;
        return (labelLike * 4 >= rows.size() * 3 || symbolTable)
                && proseRows * 2 < rows.size()
                && flowingProse * 2 < rows.size();
    }

    private static boolean hasLetterOrDigit(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** Exact left edge of a cell, captured while the glyphs were available. */
    private static float cellStartX(PdfLine line, Cell cell) {
        return cell.startX();
    }

    /**
     * Splits a line at runs of two or more spaces. Extracted lines carry exact
     * cell edges from the glyph gap; synthetic lines fall back to the character
     * offset. The split drops empty cells, so an empty column still shows up as
     * a row with fewer cells.
     */
    private static List<Cell> cells(PdfLine line) {
        if (line.cells() != null && !line.cells().isEmpty()) {
            List<Cell> result = new ArrayList<>(line.cells().size());
            for (PdfCell cell : line.cells()) {
                result.add(new Cell(cell.text(), cell.startX(), cell.endX()));
            }
            // Some PDFs encode a column gap as glyph spaces instead of a
            // positional gap. The exact geometry then sees one cell while the
            // reconstructed text still has the two-space separator.
            if (result.size() == 1) {
                List<Cell> fallback = regexCells(line);
                if (fallback.size() >= 2) {
                    return fallback;
                }
            }
            return result;
        }
        return regexCells(line);
    }

    private static List<Cell> regexCells(PdfLine line) {
        String text = line.text();
        List<Cell> cells = new ArrayList<>();
        Matcher matcher = CELL_SEPARATOR.matcher(text);
        int start = 0;
        while (matcher.find()) {
            addCell(cells, line, text, start, matcher.start());
            start = matcher.end();
        }
        addCell(cells, line, text, start, text.length());
        return cells;
    }

    private static void addCell(List<Cell> cells, PdfLine line, String text, int start, int end) {
        String value = text.substring(start, end).strip();
        if (!value.isEmpty()) {
            int length = text.length();
            float x = length == 0 ? line.x()
                    : line.x() + line.width() * ((float) start / length);
            float endX = length == 0 ? x
                    : line.x() + line.width() * ((float) end / length);
            cells.add(new Cell(value, x, endX));
        }
    }

    private record Cell(String text, float startX, float endX) {
    }

    // ------------------------------------------------------------------
    // Catalogue entry detection
    // ------------------------------------------------------------------

    /**
     * Returns the last visual line of a catalogue entry title, or {@code -1}
     * when {@code start} is not an entry start.
     *
     * <p>The Db2 codes catalog prints {@code -917 BIND PACKAGE FAILED} and its
     * longer variants in bold body text. The code prefix is essential for an
     * exact identifier search, so the whole title must stay one block. The
     * continuation rules are deliberately narrow: bold, same font size, the
     * normal title leading, and a mostly-uppercase line. A bold multi-line
     * prose run without a code prefix therefore still takes
     * the existing {@link #boldBodyRunEnd} path and is never shredded into
     * headings.</p>
     */
    private static int catalogEntryEnd(List<PdfLine> lines, int start, Stats stats) {
        // A two-column table does not reach tableEnd (it needs three cells), so
        // its bold code rows would otherwise each look like an entry start.
        if (isTwoColumnTableStart(lines, start)) {
            return -1;
        }
        PdfLine first = lines.get(start);
        if (!isCatalogEntryStart(first, stats)) {
            return -1;
        }
        String firstText = TextNormalizer.normalizeProse(first.text());
        // The cap must also protect the first line: a start line that cannot be
        // a real title is not an entry, even when it carries the code prefix.
        if (firstText.length() > MAX_CATALOG_TITLE_LENGTH) {
            return -1;
        }
        int end = start;
        StringBuilder title = new StringBuilder(firstText);
        while (end + 1 < lines.size() && end - start + 1 < MAX_CATALOG_TITLE_LINES) {
            PdfLine current = lines.get(end);
            PdfLine next = lines.get(end + 1);
            if (!isCatalogEntryContinuation(next, first)) {
                break;
            }
            double gap = next.y() - current.y();
            double limit = CATALOG_ENTRY_TITLE_GAP_FACTOR * stats.medianLineHeight();
            if (gap < 0 || gap > limit) {
                break;
            }
            String continuation = TextNormalizer.normalizeProse(next.text());
            if (title.length() + 1 + continuation.length() > MAX_CATALOG_TITLE_LENGTH) {
                break;
            }
            title.append(' ').append(continuation);
            end++;
        }
        // A title may start with lower-case placeholders only
        // ("-396 object-type object-name"); the caps come from the wrapped
        // continuation. A single-line title has no continuation to prove its
        // shape, so it must show the caps itself; a multi-line bold code run is
        // a title even when it is sentence-case.
        boolean titleLike = end > start
                || uppercaseShare(title.toString()) >= CATALOG_ENTRY_UPPERCASE_SHARE;
        return titleLike ? end : -1;
    }

    /**
     * Continues a catalogue title that a page break split. A long bold title
     * can end at the bottom of one page and resume with an upper-case line at
     * the top of the next; without this merge the remainder looks like a
     * heading and the entry body loses its title.
     *
     * @return number of lines consumed from the start of {@code lines}
     */
    private static int mergePageBreakCatalogTitle(List<PdfBlock> blocks, List<PdfLine> lines,
            Stats stats) {
        if (blocks.isEmpty() || lines.isEmpty()) {
            return 0;
        }
        PdfBlock previous = blocks.get(blocks.size() - 1);
        if (previous.kind() != PdfBlockKind.CATALOG_ENTRY
                || previous.pageTo() >= lines.get(0).page()
                || !endsWithContinuationSignal(previous.text())) {
            return 0;
        }
        PdfLine first = lines.get(0);
        if (!first.bold() || first.monospaced()) {
            return 0;
        }
        float size = first.fontSize();
        StringBuilder merged = new StringBuilder(previous.text());
        int index = 0;
        while (index < lines.size()) {
            PdfLine line = lines.get(index);
            if (!line.bold() || line.monospaced()
                    || Math.abs(line.fontSize() - size) > CATALOG_ENTRY_SIZE_TOLERANCE) {
                break;
            }
            String text = TextNormalizer.normalizeProse(line.text());
            if (text.isEmpty() || CATALOG_ENTRY_START.matcher(text).matches()) {
                break;
            }
            // A new entry body starts in title case, not in caps. Only a caps
            // run is a plausible continuation of the previous title.
            if (uppercaseShare(text) < CATALOG_ENTRY_UPPERCASE_SHARE) {
                break;
            }
            if (merged.length() + 1 + text.length() > MAX_CATALOG_TITLE_LENGTH) {
                break;
            }
            if (index > 0) {
                double gap = line.y() - lines.get(index - 1).y();
                if (gap < 0 || gap > CATALOG_ENTRY_TITLE_GAP_FACTOR * stats.medianLineHeight()) {
                    break;
                }
            }
            merged.append(' ').append(text);
            index++;
        }
        if (index == 0) {
            return 0;
        }
        blocks.set(blocks.size() - 1, new PdfBlock(
                PdfBlockKind.CATALOG_ENTRY,
                TextNormalizer.normalizeProse(merged.toString()),
                previous.pageFrom(),
                lines.get(index - 1).page()));
        return index;
    }

    /**
     * Recognises the first two rows of a two-column table. {@link #tableEnd}
     * only accepts rows with at least three cells, so a two-column table falls
     * through to the bold-body path; this guard keeps its code rows from being
     * read as catalogue entry titles.
     *
     * <p>Both rows need at least two cells, and the starts of the first two
     * cells must line up within {@link #TABLE_X_TOLERANCE}. A real entry title
     * has its code in the first cell and a wrapped continuation without a
     * second aligned cell on the following line, so it does not match.</p>
     */
    private static boolean isTwoColumnTableStart(List<PdfLine> lines, int start) {
        if (start + 1 >= lines.size()) {
            return false;
        }
        PdfLine first = lines.get(start);
        PdfLine second = lines.get(start + 1);
        List<Cell> firstCells = cells(first);
        List<Cell> secondCells = cells(second);
        if (firstCells.size() < 2 || secondCells.size() < 2) {
            return false;
        }
        return sameColumnStart(first, firstCells.get(0), second, secondCells.get(0))
                && sameColumnStart(first, firstCells.get(1), second, secondCells.get(1));
    }

    private static boolean sameColumnStart(PdfLine firstLine, Cell firstCell,
            PdfLine secondLine, Cell secondCell) {
        return Math.abs(cellStartX(firstLine, firstCell) - cellStartX(secondLine, secondCell))
                <= TABLE_X_TOLERANCE;
    }

    private static boolean isCatalogEntryStart(PdfLine line, Stats stats) {
        if (line == null || !line.bold() || line.monospaced()) {
            return false;
        }
        if (line.fontSize() > stats.bodyFontSize() + 0.75f) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        if (!CATALOG_ENTRY_START.matcher(text).matches()) {
            return false;
        }
        return HAS_LETTER.matcher(text).find();
    }

    private static boolean isCatalogEntryContinuation(PdfLine line, PdfLine first) {
        if (line == null || !line.bold() || line.monospaced()) {
            return false;
        }
        if (Math.abs(line.fontSize() - first.fontSize()) > CATALOG_ENTRY_SIZE_TOLERANCE) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        if (text.isEmpty() || text.length() > MAX_BOLD_HEADING_LENGTH) {
            return false;
        }
        // A new code starts the next entry, not a continuation of this title.
        return !CATALOG_ENTRY_START.matcher(text).matches();
    }

    private static double uppercaseShare(String text) {
        int letters = 0;
        int uppercase = 0;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (Character.isLetter(value)) {
                letters++;
                if (Character.isUpperCase(value)) {
                    uppercase++;
                }
            }
        }
        return letters == 0 ? 0d : (double) uppercase / letters;
    }

    // ------------------------------------------------------------------
    // Heading detection
    // ------------------------------------------------------------------

    /**
     * Returns the last line of a run of at least three bold, body-size lines
     * with several words, or {@code -1} when the line does not start such a
     * run. IBM manuals use this style for multi-line SQLCODE messages.
     */
    private static int boldBodyRunEnd(List<PdfLine> lines, int start, Stats stats) {
        int end = start;
        while (end < lines.size() && isBoldBodyText(lines.get(end), stats)) {
            end++;
        }
        return end - start >= 3 ? end - 1 : -1;
    }

    private static boolean isBoldBodyText(PdfLine line, Stats stats) {
        if (line == null || !line.bold() || line.monospaced()
                || line.fontSize() > stats.bodyFontSize() + 0.75f) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        return !text.isEmpty()
                && text.length() <= MAX_BOLD_HEADING_LENGTH
                && wordCount(text) >= 3;
    }

    private static boolean isHeading(PdfLine line, Stats stats) {
        if (line == null || line.monospaced()) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        if (text.isEmpty() || text.length() > MAX_HEADING_LENGTH) {
            return false;
        }
        if (!HAS_LETTER.matcher(text).find() || isTableRow(line)) {
            return false;
        }

        float body = stats.bodyFontSize();
        boolean large = line.fontSize() >= body + HEADING_SIZE_DELTA;
        boolean boldTitle = line.bold()
                && line.fontSize() >= body - 0.3f
                && text.length() <= MAX_BOLD_HEADING_LENGTH
                && wordCount(text) <= MAX_BOLD_HEADING_WORDS
                && !HEADING_END_PUNCTUATION.matcher(text).find()
                && !FOOTER_LIKE.matcher(text).find()
                && (Character.isUpperCase(text.codePointAt(0)) || line.fontSize() >= body + 0.5f);
        return large || boldTitle;
    }

    private int headingEnd(List<PdfLine> lines, int start, Stats stats) {
        PdfLine first = lines.get(start);
        int end = start;
        float columnWidth = stats.textWidth(first.page());
        while (end + 1 < lines.size()) {
            PdfLine current = lines.get(end);
            PdfLine next = lines.get(end + 1);
            if (!isHeading(next, stats)) {
                break;
            }
            if (Math.abs(next.fontSize() - first.fontSize()) > HEADING_SIZE_TOLERANCE) {
                break;
            }
            if (next.y() - current.y() < 0
                    || next.y() - current.y()
                    > HEADING_MERGE_GAP_FACTOR * stats.medianLineHeight()) {
                break;
            }
            if (startsNewHeading(next, columnWidth)
                    && !endsWithContinuationSignal(current.text())) {
                break;
            }
            if (!couldBeWrapped(current, columnWidth)) {
                break;
            }
            end++;
        }
        return end;
    }

    /**
     * A short line that starts with an uppercase letter and fills less than
     * half of the text column is its own heading, not the second visual line
     * of the previous heading.
     */
    private static boolean startsNewHeading(PdfLine line, float columnWidth) {
        if (columnWidth <= 0f) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        if (text.isEmpty() || !Character.isUpperCase(text.codePointAt(0))) {
            return false;
        }
        return wordCount(text) <= NEW_HEADING_MAX_WORDS
                && line.width() <= columnWidth * HEADING_CONTINUATION_WIDTH_FRACTION;
    }

    /**
     * A heading ending in a comma, a hyphen or a conjunction/preposition is
     * continued by the next line even if that line is short.
     */
    private static boolean endsWithContinuationSignal(String text) {
        String stripped = text.stripTrailing();
        if (stripped.isEmpty()) {
            return false;
        }
        char last = stripped.charAt(stripped.length() - 1);
        if (last == ',' || last == '-') {
            return true;
        }
        int space = stripped.lastIndexOf(' ');
        String lastWord = stripped.substring(space + 1).toLowerCase(Locale.ROOT);
        return CONTINUATION_WORDS.contains(lastWord);
    }

    /**
     * Only a heading line that fills a good part of the text column is
     * assumed to wrap. This prevents adjacent short headings such as
     * {@code "Notes"} and {@code "Example"} from being merged.
     */
    private static boolean couldBeWrapped(PdfLine line, float columnWidth) {
        if (columnWidth <= 0) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        if (TOC_LIKE.matcher(text).find()) {
            return false;
        }
        return line.width() >= columnWidth * HEADING_CONTINUATION_WIDTH_FRACTION;
    }

    // ------------------------------------------------------------------
    // Code detection
    // ------------------------------------------------------------------

    private static boolean isSyntaxLine(PdfLine line, Stats stats) {
        if (line == null || line.text().isBlank() || line.bold() || line.monospaced()) {
            return false;
        }
        if (stats == null || stats.bodyFontSize() <= 0
                || line.fontSize() > stats.bodyFontSize() - 1.0f) {
            return false;
        }
        String text = line.text().strip();
        return SYNTAX_TOKEN.matcher(text).find();
    }

    private int syntaxEnd(List<PdfLine> lines, int start, Stats stats) {
        int end = start;
        while (end + 1 < lines.size()) {
            PdfLine next = lines.get(end + 1);
            if (!isSyntaxLine(next, stats)) {
                break;
            }
            double gap = next.y() - lines.get(end).y();
            // Syntax diagrams leave larger vertical gaps between optional
            // branches than normal prose; keep the whole diagram together.
            double limit = 4.0 * stats.medianLineHeight();
            if (gap < 0 || gap > limit) {
                break;
            }
            end++;
        }
        return end;
    }

    private static boolean isCodeLine(PdfLine line) {
        if (line == null || line.text().isBlank()) {
            return false;
        }
        if (line.monospaced()) {
            return true;
        }
        String text = line.text();
        if (leadingSpaces(text) < 2) {
            return false;
        }
        String stripped = text.strip();
        return INDENTED_CODE_SIGNAL.matcher(stripped).find()
                || CODE_KEYWORD.matcher(stripped).matches();
    }

    private int codeEnd(List<PdfLine> lines, int start, Stats stats) {
        int end = start;
        while (end + 1 < lines.size()) {
            PdfLine current = lines.get(end);
            PdfLine next = lines.get(end + 1);
            if (!isCodeLine(next)) {
                break;
            }
            double gap = next.y() - current.y();
            double limit = CODE_GAP_FACTOR * stats.medianLineHeight();
            if (gap < 0 || gap > Math.max(limit,
                    CODE_GAP_FACTOR * Math.max(current.fontSize(), next.fontSize()))) {
                break;
            }
            end++;
        }
        return end;
    }

    // ------------------------------------------------------------------
    // List detection
    // ------------------------------------------------------------------

    private static ListItem listItem(PdfLine line) {
        if (line == null || line.text().isBlank()) {
            return null;
        }
        String stripped = line.text().stripLeading();
        Matcher bullet = BULLET.matcher(stripped);
        if (bullet.find()) {
            String item = stripped.substring(bullet.end()).strip();
            return item.isEmpty() ? null : new ListItem(item, line.x());
        }
        Matcher numbered = NUMBERED.matcher(stripped);
        if (numbered.find()) {
            String item = stripped.substring(numbered.end()).strip();
            return item.isEmpty() ? null : new ListItem(item, line.x());
        }
        return null;
    }

    private int listEnd(List<PdfLine> lines, int start, Stats stats) {
        int end = start;
        float markerX = lines.get(start).x();
        while (end + 1 < lines.size()) {
            PdfLine next = lines.get(end + 1);
            if (isHeading(next, stats)
                    || isCodeLine(next)
                    || isTableRow(next)
                    || isCaption(next, stats)) {
                break;
            }
            ListItem item = listItem(next);
            if (item != null) {
                markerX = next.x();
                end++;
                continue;
            }
            double gap = next.y() - lines.get(end).y();
            if (gap < 0 || gap > PARAGRAPH_GAP_FACTOR * stats.medianLineHeight()) {
                break;
            }
            if (next.x() < markerX + 3f) {
                break;
            }
            end++;
        }
        return end;
    }

    private static PdfBlock listBlock(List<PdfLine> lines, int start, int end) {
        List<String> items = new ArrayList<>();
        for (int i = start; i <= end; i++) {
            ListItem item = listItem(lines.get(i));
            if (item != null) {
                items.add(TextNormalizer.normalizeProse(item.text()));
            } else if (!items.isEmpty()) {
                String continuation = TextNormalizer.normalizeProse(lines.get(i).text());
                if (!continuation.isEmpty()) {
                    int last = items.size() - 1;
                    items.set(last, items.get(last) + " " + continuation);
                }
            }
        }
        String text = items.stream()
                .map(item -> "- " + item)
                .collect(Collectors.joining("\n"));
        return new PdfBlock(
                PdfBlockKind.LIST,
                text,
                lines.get(start).page(),
                lines.get(end).page());
    }

    private record ListItem(String text, float x) {
    }

    // ------------------------------------------------------------------
    // Caption and prose detection
    // ------------------------------------------------------------------

    private static boolean isCaption(PdfLine line, Stats stats) {
        if (line == null || line.monospaced() || line.bold()) {
            return false;
        }
        if (line.fontSize() >= stats.bodyFontSize() + HEADING_SIZE_DELTA) {
            return false;
        }
        String text = TextNormalizer.normalizeProse(line.text());
        return text.length() <= MAX_HEADING_LENGTH && CAPTION.matcher(text).matches();
    }

    private int proseEnd(List<PdfLine> lines, int start, Stats stats) {
        int end = start;
        while (end + 1 < lines.size()) {
            PdfLine next = lines.get(end + 1);
            if (isHeading(next, stats)
                    || isCodeLine(next)
                    || isTableRow(next)
                    || listItem(next) != null
                    || isCaption(next, stats)
                    // Prose must not swallow a two-column table that follows a
                    // normal paragraph line. A single two-cell line is still
                    // prose; the run detector proves the table structure.
                    || (isTwoColumnRow(next)
                            && twoColumnTableEnd(lines, end + 1, stats) >= end + 1)) {
                break;
            }
            double gap = next.y() - lines.get(end).y();
            if (gap < 0 || gap > PARAGRAPH_GAP_FACTOR * stats.medianLineHeight()) {
                break;
            }
            end++;
        }
        return end;
    }

    // ------------------------------------------------------------------
    // Document statistics
    // ------------------------------------------------------------------

    private static Stats stats(List<PdfPage> pages) {
        List<PdfLine> all = new ArrayList<>();
        Map<Integer, Float> maxWidthByPage = new HashMap<>();
        for (PdfPage page : pages) {
            if (page == null) {
                continue;
            }
            float maxWidth = 0;
            for (PdfLine line : page.lines()) {
                all.add(line);
                if (!isTableRow(line)) {
                    maxWidth = Math.max(maxWidth, line.width());
                }
            }
            maxWidthByPage.put(page.page(), maxWidth);
        }
        float body = weightedMedianFontSize(all);
        float lineHeight = medianLineHeight(pages, body);
        Map<Integer, Float> columnWidthByPage = new HashMap<>();
        for (PdfPage page : pages) {
            if (page == null) {
                continue;
            }
            columnWidthByPage.put(page.page(), bodyColumnWidth(page.lines(), body));
        }
        return new Stats(body, lineHeight,
                Map.copyOf(maxWidthByPage), Map.copyOf(columnWidthByPage));
    }

    /**
     * Widest body-size, non-table line of a page: the text column width, which
     * is what a heading wraps within. Unlike the page maximum it is not
     * widened by tables or display lines.
     */
    private static float bodyColumnWidth(List<PdfLine> lines, float bodyFontSize) {
        float width = 0;
        for (PdfLine line : lines) {
            if (isTableRow(line)) {
                continue;
            }
            if (bodyFontSize > 0
                    && Math.abs(line.fontSize() - bodyFontSize) > 1.0f) {
                continue;
            }
            width = Math.max(width, line.width());
        }
        return width;
    }

    private static float weightedMedianFontSize(List<PdfLine> lines) {
        Map<Float, Integer> weights = new HashMap<>();
        for (PdfLine line : lines) {
            int weight = 0;
            for (int i = 0; i < line.text().length(); i++) {
                if (!Character.isWhitespace(line.text().charAt(i))) {
                    weight++;
                }
            }
            weights.merge(line.fontSize(), Math.max(1, weight), Integer::sum);
        }
        if (weights.isEmpty()) {
            return 0f;
        }
        List<Map.Entry<Float, Integer>> entries = new ArrayList<>(weights.entrySet());
        entries.sort(Map.Entry.comparingByKey());
        int total = entries.stream().mapToInt(Map.Entry::getValue).sum();
        int cumulative = 0;
        for (Map.Entry<Float, Integer> entry : entries) {
            cumulative += entry.getValue();
            if (cumulative * 2 >= total) {
                return entry.getKey();
            }
        }
        return entries.get(entries.size() - 1).getKey();
    }

    private static float medianLineHeight(List<PdfPage> pages, float bodyFontSize) {
        List<Double> gaps = new ArrayList<>();
        for (PdfPage page : pages) {
            if (page == null) {
                continue;
            }
            List<PdfLine> lines = page.lines();
            for (int i = 1; i < lines.size(); i++) {
                PdfLine previous = lines.get(i - 1);
                PdfLine current = lines.get(i);
                // Code and headings use different leading. Mixing them into
                // the body line height would make wrapped prose look like a
                // new paragraph.
                if (previous.monospaced() || current.monospaced()) {
                    continue;
                }
                if (bodyFontSize > 0) {
                    if (Math.abs(previous.fontSize() - bodyFontSize) > 1.0f
                            || Math.abs(current.fontSize() - bodyFontSize) > 1.0f) {
                        continue;
                    }
                }
                double gap = current.y() - previous.y();
                if (gap <= 0.5) {
                    continue;
                }
                // Paragraph and section gaps are outliers; keep only normal
                // line advances when a body size is known.
                if (bodyFontSize > 0 && gap > 2.5 * bodyFontSize) {
                    continue;
                }
                gaps.add(gap);
            }
        }
        if (gaps.isEmpty()) {
            return bodyFontSize > 0 ? Math.max(1f, bodyFontSize * 1.2f) : 1f;
        }
        gaps.sort(Double::compareTo);
        int middle = gaps.size() / 2;
        double median = gaps.size() % 2 == 0
                ? (gaps.get(middle - 1) + gaps.get(middle)) / 2.0
                : gaps.get(middle);
        return (float) Math.max(0.5, median);
    }

    private static int leadingSpaces(String text) {
        int count = 0;
        while (count < text.length() && text.charAt(count) == ' ') {
            count++;
        }
        return count;
    }

    private static int wordCount(String text) {
        int words = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            boolean whitespace = Character.isWhitespace(text.charAt(i));
            if (!whitespace && !inWord) {
                words++;
            }
            inWord = !whitespace;
        }
        return words;
    }

    private record Stats(float bodyFontSize, float medianLineHeight,
            Map<Integer, Float> maxWidthByPage, Map<Integer, Float> columnWidthByPage) {

        private float maxWidth(int page) {
            return maxWidthByPage.getOrDefault(page, 0f);
        }

        /**
         * Text column width used for wrap decisions, falling back to the page
         * maximum when no body-size line was seen.
         */
        private float textWidth(int page) {
            float columnWidth = columnWidthByPage.getOrDefault(page, 0f);
            return columnWidth > 0f ? columnWidth : maxWidth(page);
        }
    }
}
