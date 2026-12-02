package io.github.dkruempe.kb.ingest.diagram;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds diagram-like clusters of vector paths and text on PDF pages.
 *
 * <p>Vector diagrams are not tagged in a PDF: they are ordinary painted paths
 * between ordinary text runs. The detector therefore collects the path
 * geometry with {@link PDFGraphicsStreamEngine} and the text line boxes with
 * {@link PDFTextStripper}, drops page furniture (full-width rules, headers and
 * footers) and table grids, then groups the remaining items into clusters by
 * bounding-box proximity. A cluster becomes a {@link VectorDiagram} when it has
 * enough paths and text, is large enough, and shows non-grid geometry.</p>
 *
 * <p>This class only reads the PDF. It does not alter pages, chunks, hashes or
 * the index and is safe to reuse between documents.</p>
 */
public class VectorDiagramDetector {

    private static final Logger log = LoggerFactory.getLogger(VectorDiagramDetector.class);

    /** Minimum painted paths in one diagram cluster. */
    static final int MIN_PATHS = 3;

    /** Minimum text lines in one diagram cluster. */
    static final int MIN_TEXT_LINES = 2;

    /** Smallest accepted diagram extent in points. */
    static final double MIN_WIDTH = 80.0;
    static final double MIN_HEIGHT = 40.0;

    /** A cluster may not cover more than this share of the page area. */
    static final double MAX_PAGE_AREA_FRACTION = 0.90;

    /** A cluster may not be wider/taller than this share of the page. */
    static final double MAX_PAGE_EXTENT_FRACTION = 0.95;

    /** Two paths closer than this belong to the same cluster. */
    static final double CLUSTER_X_GAP = 10.0;
    static final double CLUSTER_Y_GAP = 16.0;

    /** Text lines join a path cluster only when they are this close to it. */
    static final double TEXT_ATTACH_GAP = 6.0;

    /** Outside labels may be at most this much taller than inside labels. */
    static final double TEXT_HEIGHT_TOLERANCE = 1.2;

    /** Paths wider/taller than this share of the page are page furniture. */
    static final double FURNITURE_EXTENT_FRACTION = 0.85;

    /** Page-edge band used to drop running headers and footers. */
    static final double FURNITURE_EDGE_FRACTION = 0.10;

    /** A path thinner than this is an axis-aligned rule, not a box. */
    static final double THIN_RULE = 3.0;

    /** A rule shorter than this is a tick or an icon detail. */
    static final double MIN_RULE_LENGTH = 20.0;

    /** A diagonal segment must be at least this long to count as arrow/line. */
    static final double MIN_DIAGONAL = 3.0;

    /** Baselines within this distance form one text line. */
    static final float TEXT_BASELINE_TOLERANCE = 1.5f;

    private static final int MAX_TEXT_LINES_PER_PAGE = 5000;

    /**
     * Detects diagram clusters in an open document.
     *
     * @return diagrams in page order, each page top-to-bottom
     */
    public List<VectorDiagram> detect(PDDocument pdf) throws IOException {
        if (pdf == null || pdf.getNumberOfPages() == 0) {
            return List.of();
        }
        List<PageContent> pages = new ArrayList<>(pdf.getNumberOfPages());
        boolean textNeeded = false;
        for (int pageIndex = 0; pageIndex < pdf.getNumberOfPages(); pageIndex++) {
            PDPage page = pdf.getPage(pageIndex);
            PDRectangle box = page.getCropBox();
            double pageWidth = Math.max(1.0, box.getWidth());
            double pageHeight = Math.max(1.0, box.getHeight());
            List<PathBox> paths = collectPaths(page);
            List<PathBox> kept = new ArrayList<>(paths.size());
            for (PathBox path : paths) {
                if (!isPageFurniture(path, pageWidth, pageHeight)) {
                    kept.add(path);
                }
            }
            if (kept.size() >= MIN_PATHS) {
                textNeeded = true;
            }
            pages.add(new PageContent(pageIndex + 1, pageWidth, pageHeight, kept));
        }
        if (!textNeeded) {
            return List.of();
        }

        Map<Integer, List<TextBox>> textByPage;
        try {
            textByPage = collectTextLines(pdf);
        } catch (IOException | RuntimeException e) {
            log.debug("Cannot read PDF text lines for diagram detection: {}",
                    e.getClass().getSimpleName());
            textByPage = Map.of();
        }

        List<VectorDiagram> diagrams = new ArrayList<>();
        for (PageContent content : pages) {
            if (content.paths().size() < MIN_PATHS) {
                continue;
            }
            List<TextBox> textLines = contentText(content, textByPage.get(content.page()));
            diagrams.addAll(clusterPage(content, textLines));
        }
        return List.copyOf(diagrams);
    }

    /** Convenience overload that opens and closes the PDF itself. */
    public List<VectorDiagram> detect(byte[] pdfBytes) throws IOException {
        if (pdfBytes == null || pdfBytes.length == 0) {
            return List.of();
        }
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            return detect(pdf);
        }
    }

    // ------------------------------------------------------------------
    // Vector paths
    // ------------------------------------------------------------------

    private static List<PathBox> collectPaths(PDPage page) {
        PathCollector collector = new PathCollector(page);
        try {
            collector.processPage(page);
        } catch (IOException | RuntimeException e) {
            log.debug("Cannot read PDF vector paths on page {}: {}",
                    page.getCOSObject() == null ? "?" : "page", e.getClass().getSimpleName());
            return List.of();
        }
        return collector.paths;
    }

    /**
     * Stream engine that records one {@link PathBox} per painted path. Clipping
     * paths are deliberately ignored because {@code endPath} discards them;
     * paths that are clipped and then painted still reach the paint callback.
     */
    private static final class PathCollector extends PDFGraphicsStreamEngine {

        private final List<PathBox> paths = new ArrayList<>();
        private MutablePath current;

        PathCollector(PDPage page) {
            super(page);
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            ensurePath();
            current.add(p0);
            current.add(p1);
            current.add(p2);
            current.add(p3);
            current.rectangle = true;
        }

        @Override
        public void drawImage(PDImage pdImage) {
            // Raster images are handled by PdfImageExtractor.
        }

        @Override
        public void clip(int windingRule) {
            // The clipping path is only painted when a following paint operator
            // is processed; endPath discards it. Keep the current path intact.
        }

        @Override
        public void moveTo(float x, float y) {
            ensurePath();
            current.add(x, y);
            current.lastX = x;
            current.lastY = y;
            current.hasPoint = true;
        }

        @Override
        public void lineTo(float x, float y) {
            ensurePath();
            if (current.hasPoint) {
                double dx = Math.abs(x - current.lastX);
                double dy = Math.abs(y - current.lastY);
                if (dx > 0.25 && dy > 0.25 && Math.hypot(dx, dy) >= MIN_DIAGONAL) {
                    current.diagonal = true;
                }
            }
            current.add(x, y);
            current.lastX = x;
            current.lastY = y;
            current.hasPoint = true;
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            ensurePath();
            current.curve = true;
            current.add(x1, y1);
            current.add(x2, y2);
            current.add(x3, y3);
            current.lastX = x3;
            current.lastY = y3;
            current.hasPoint = true;
        }

        @Override
        public Point2D getCurrentPoint() {
            return current == null || !current.hasPoint
                    ? new Point2D.Float(0, 0)
                    : new Point2D.Float(current.lastX, current.lastY);
        }

        @Override
        public void closePath() {
            if (current != null) {
                current.closed = true;
            }
        }

        @Override
        public void endPath() {
            current = null;
        }

        @Override
        public void strokePath() {
            flush(false, true);
        }

        @Override
        public void fillPath(int windingRule) {
            flush(true, false);
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            flush(true, true);
        }

        @Override
        public void shadingFill(COSName shadingName) {
            // Shading fills have no path geometry worth clustering.
        }

        private void ensurePath() {
            if (current == null) {
                current = new MutablePath();
            }
        }

        private void flush(boolean filled, boolean stroked) {
            if (current != null && current.hasPoint) {
                float lineWidth = 0f;
                if (stroked) {
                    try {
                        lineWidth = getGraphicsState().getLineWidth();
                    } catch (RuntimeException ignored) {
                        // Very broken content streams still count as paths.
                    }
                }
                PathBox box = current.toBox(filled, stroked, lineWidth);
                if (box.width() > 0 || box.height() > 0) {
                    paths.add(box);
                }
            }
            current = null;
        }
    }

    private static final class MutablePath {
        private double minX = Double.MAX_VALUE;
        private double minY = Double.MAX_VALUE;
        private double maxX = -Double.MAX_VALUE;
        private double maxY = -Double.MAX_VALUE;
        private boolean hasPoint;
        private boolean curve;
        private boolean diagonal;
        private boolean rectangle;
        private boolean closed;
        private float lastX;
        private float lastY;

        private void add(Point2D point) {
            add(point.getX(), point.getY());
        }

        private void add(double x, double y) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            hasPoint = true;
        }

        private PathBox toBox(boolean filled, boolean stroked, float lineWidth) {
            double expansion = stroked ? Math.max(0, lineWidth) / 2.0 : 0.0;
            return new PathBox(minX - expansion, minY - expansion, maxX + expansion,
                    maxY + expansion, curve, diagonal, rectangle, closed, filled, stroked,
                    lineWidth);
        }
    }

    // ------------------------------------------------------------------
    // Text lines
    // ------------------------------------------------------------------

    private static Map<Integer, List<TextBox>> collectTextLines(PDDocument pdf) throws IOException {
        WordCollector collector = new WordCollector();
        collector.setSortByPosition(true);
        collector.getText(pdf);
        return collector.linesByPage();
    }

    /** Collects word boxes and merges them into text lines by baseline. */
    private static final class WordCollector extends PDFTextStripper {

        private final List<WordBox> words = new ArrayList<>();

        WordCollector() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            if (text == null || text.isBlank() || positions == null || positions.isEmpty()) {
                return;
            }
            float x0 = Float.MAX_VALUE;
            float x1 = -Float.MAX_VALUE;
            float y0 = Float.MAX_VALUE;
            float y1 = -Float.MAX_VALUE;
            for (TextPosition position : positions) {
                float x = position.getTextMatrix().getTranslateX();
                float baseline = position.getTextMatrix().getTranslateY();
                float width = Math.max(0f, position.getWidthDirAdj());
                float height = Math.max(0f, position.getHeightDir());
                x0 = Math.min(x0, x);
                x1 = Math.max(x1, x + width);
                y0 = Math.min(y0, baseline - height);
                y1 = Math.max(y1, baseline);
            }
            if (x1 <= x0 || y1 <= y0) {
                return;
            }
            words.add(new WordBox(getCurrentPageNo(), x0, y0, x1, y1, text.strip()));
        }

        private Map<Integer, List<TextBox>> linesByPage() {
            Map<Integer, List<WordBox>> grouped = new LinkedHashMap<>();
            words.sort(Comparator.comparingInt(WordBox::page)
                    .thenComparing(Comparator.comparingDouble(WordBox::y1).reversed())
                    .thenComparingDouble(WordBox::x0));
            for (WordBox word : words) {
                grouped.computeIfAbsent(word.page(), key -> new ArrayList<>()).add(word);
            }

            Map<Integer, List<TextBox>> result = new HashMap<>();
            for (Map.Entry<Integer, List<WordBox>> entry : grouped.entrySet()) {
                List<MutableLine> lines = new ArrayList<>();
                for (WordBox word : entry.getValue()) {
                    MutableLine line = null;
                    for (MutableLine candidate : lines) {
                        if (Math.abs(candidate.baseline - word.y1()) <= TEXT_BASELINE_TOLERANCE) {
                            line = candidate;
                            break;
                        }
                    }
                    if (line == null) {
                        line = new MutableLine(word.y1());
                        lines.add(line);
                    }
                    line.add(word);
                }
                List<TextBox> boxes = new ArrayList<>(lines.size());
                lines.sort(Comparator.comparingDouble((MutableLine line) -> line.baseline)
                        .reversed());
                for (MutableLine line : lines) {
                    boxes.add(line.toBox());
                    if (boxes.size() >= MAX_TEXT_LINES_PER_PAGE) {
                        break;
                    }
                }
                result.put(entry.getKey(), boxes);
            }
            return result;
        }
    }

    private static final class MutableLine {
        private final double baseline;
        private final List<WordBox> words = new ArrayList<>();

        private MutableLine(double baseline) {
            this.baseline = baseline;
        }

        private void add(WordBox word) {
            words.add(word);
        }

        private TextBox toBox() {
            words.sort(Comparator.comparingDouble(WordBox::x0));
            double x0 = Double.MAX_VALUE;
            double y0 = Double.MAX_VALUE;
            double x1 = -Double.MAX_VALUE;
            double y1 = -Double.MAX_VALUE;
            StringBuilder text = new StringBuilder();
            for (WordBox word : words) {
                x0 = Math.min(x0, word.x0());
                y0 = Math.min(y0, word.y0());
                x1 = Math.max(x1, word.x1());
                y1 = Math.max(y1, word.y1());
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(word.text());
            }
            return new TextBox(x0, y0, x1, y1, text.toString());
        }
    }

    // ------------------------------------------------------------------
    // Filtering and clustering
    // ------------------------------------------------------------------

    private static boolean isPageFurniture(PathBox path, double pageWidth, double pageHeight) {
        double width = path.width();
        double height = path.height();
        boolean wide = width >= FURNITURE_EXTENT_FRACTION * pageWidth;
        boolean tall = height >= FURNITURE_EXTENT_FRACTION * pageHeight;

        if (wide && height <= THIN_RULE) {
            return true;
        }
        if (tall && width <= THIN_RULE) {
            return true;
        }
        if (wide && tall) {
            return true;
        }

        double edgeY = FURNITURE_EDGE_FRACTION * pageHeight;
        double edgeX = FURNITURE_EDGE_FRACTION * pageWidth;
        boolean top = path.y0() >= pageHeight - edgeY;
        boolean bottom = path.y1() <= edgeY;
        if ((top || bottom) && (wide || height <= THIN_RULE)) {
            return true;
        }
        boolean left = path.x1() <= edgeX;
        boolean right = path.x0() >= pageWidth - edgeX;
        return (left || right) && (tall || width <= THIN_RULE);
    }

    private static List<TextBox> contentText(PageContent content, List<TextBox> textLines) {
        if (textLines == null || textLines.isEmpty()) {
            return List.of();
        }
        double edgeY = FURNITURE_EDGE_FRACTION * content.pageHeight();
        double edgeX = FURNITURE_EDGE_FRACTION * content.pageWidth();
        List<TextBox> kept = new ArrayList<>(textLines.size());
        for (TextBox line : textLines) {
            boolean top = line.y0() >= content.pageHeight() - edgeY;
            boolean bottom = line.y1() <= edgeY;
            boolean mostlyWide = line.width() >= 0.4 * content.pageWidth();
            if ((top || bottom) && mostlyWide) {
                continue;
            }
            boolean left = line.x1() <= edgeX && line.height() < 30;
            boolean right = line.x0() >= content.pageWidth() - edgeX && line.height() < 30;
            if (left || right) {
                continue;
            }
            kept.add(line);
        }
        return kept;
    }

    private static List<VectorDiagram> clusterPage(PageContent content, List<TextBox> textLines) {
        List<PathBox> paths = content.paths();
        if (paths.size() < MIN_PATHS || textLines.size() < MIN_TEXT_LINES) {
            return List.of();
        }

        List<List<PathBox>> clusters = new ArrayList<>(paths.size());
        for (PathBox path : paths) {
            List<PathBox> cluster = new ArrayList<>(1);
            cluster.add(path);
            clusters.add(cluster);
        }
        // Merge clusters by their growing bounding boxes: a frame and the
        // arrows inside it are not near each other path by path, but they are
        // inside the same box.
        boolean merged = true;
        while (merged) {
            merged = false;
            for (int i = 0; i < clusters.size() && !merged; i++) {
                Rectangle2D left = bounds(clusters.get(i));
                for (int j = i + 1; j < clusters.size(); j++) {
                    if (near(left, bounds(clusters.get(j)))) {
                        clusters.get(i).addAll(clusters.get(j));
                        clusters.remove(j);
                        merged = true;
                        break;
                    }
                }
            }
        }

        // Text lines never bridge two path clusters. Text inside the path box
        // belongs to the diagram; labels just outside it (trailing tokens,
        // captions) join only when they are no taller than the inside labels.
        // This keeps larger body prose above a frame out of the syntax box.
        List<Rectangle2D> boxes = new ArrayList<>(clusters.size());
        for (List<PathBox> cluster : clusters) {
            boxes.add(bounds(cluster));
        }
        Map<Integer, List<TextBox>> textGroups = new LinkedHashMap<>();
        double[] labelHeight = new double[clusters.size()];
        Arrays.fill(labelHeight, Double.MAX_VALUE);
        Set<TextBox> assigned = Collections.newSetFromMap(new IdentityHashMap<>());
        for (TextBox line : textLines) {
            int best = -1;
            double bestArea = -1;
            for (int i = 0; i < clusters.size(); i++) {
                Rectangle2D box = boxes.get(i);
                if (inside(box, line)
                        && box.getWidth() * box.getHeight() > bestArea) {
                    best = i;
                    bestArea = box.getWidth() * box.getHeight();
                }
            }
            if (best >= 0) {
                textGroups.computeIfAbsent(best, key -> new ArrayList<>()).add(line);
                labelHeight[best] = Math.min(labelHeight[best], line.height());
                assigned.add(line);
            }
        }
        for (TextBox line : textLines) {
            if (assigned.contains(line)) {
                continue;
            }
            int best = -1;
            double bestDistance = Double.MAX_VALUE;
            double bestArea = -1;
            for (int i = 0; i < clusters.size(); i++) {
                if (labelHeight[i] == Double.MAX_VALUE) {
                    continue;
                }
                double distance = distance(line, boxes.get(i));
                if (distance <= TEXT_ATTACH_GAP
                        && line.height() <= labelHeight[i] * TEXT_HEIGHT_TOLERANCE
                        && (distance < bestDistance
                                || (distance == bestDistance
                                        && boxes.get(i).getWidth()
                                                * boxes.get(i).getHeight() > bestArea))) {
                    best = i;
                    bestDistance = distance;
                    bestArea = boxes.get(i).getWidth() * boxes.get(i).getHeight();
                }
            }
            if (best >= 0) {
                textGroups.computeIfAbsent(best, key -> new ArrayList<>()).add(line);
            }
        }

        List<VectorDiagram> diagrams = new ArrayList<>();
        for (int i = 0; i < clusters.size(); i++) {
            List<TextBox> groupText = textGroups.getOrDefault(i, List.of());
            VectorDiagram diagram = toDiagram(content, clusters.get(i), groupText);
            if (diagram != null) {
                diagrams.add(diagram);
            }
        }
        if (diagrams.isEmpty()) {
            return List.of();
        }
        diagrams.sort(Comparator
                .comparingDouble((VectorDiagram diagram) -> diagram.bbox().getMaxY()).reversed()
                .thenComparingDouble(diagram -> diagram.bbox().getMinX()));
        List<VectorDiagram> ordered = new ArrayList<>(diagrams.size());
        for (int i = 0; i < diagrams.size(); i++) {
            VectorDiagram diagram = diagrams.get(i);
            ordered.add(new VectorDiagram(diagram.page(), diagram.bbox(), i,
                    diagram.textLines(), diagram.pathCount()));
        }
        return List.copyOf(ordered);
    }

    private static VectorDiagram toDiagram(PageContent content, List<PathBox> paths,
            List<TextBox> text) {
        if (paths.size() < MIN_PATHS || text.size() < MIN_TEXT_LINES) {
            return null;
        }

        double x0 = Double.MAX_VALUE;
        double y0 = Double.MAX_VALUE;
        double x1 = -Double.MAX_VALUE;
        double y1 = -Double.MAX_VALUE;
        for (PathBox path : paths) {
            x0 = Math.min(x0, path.x0());
            y0 = Math.min(y0, path.y0());
            x1 = Math.max(x1, path.x1());
            y1 = Math.max(y1, path.y1());
        }
        for (TextBox line : text) {
            x0 = Math.min(x0, line.x0());
            y0 = Math.min(y0, line.y0());
            x1 = Math.max(x1, line.x1());
            y1 = Math.max(y1, line.y1());
        }
        double width = x1 - x0;
        double height = y1 - y0;
        if (width < MIN_WIDTH || height < MIN_HEIGHT) {
            return null;
        }
        double pageArea = content.pageWidth() * content.pageHeight();
        if (width * height > MAX_PAGE_AREA_FRACTION * pageArea
                || width > MAX_PAGE_EXTENT_FRACTION * content.pageWidth()
                || height > MAX_PAGE_EXTENT_FRACTION * content.pageHeight()) {
            return null;
        }
        if (looksLikeTable(paths)) {
            return null;
        }
        if (!hasDiagramGeometry(paths)) {
            return null;
        }

        text.sort(Comparator.comparingDouble((TextBox line) -> line.y1()).reversed());
        List<String> lines = new ArrayList<>(text.size());
        for (TextBox line : text) {
            if (line.text() != null && !line.text().isBlank()) {
                lines.add(line.text());
            }
        }
        return new VectorDiagram(content.page(), new Rectangle2D.Double(x0, y0, width, height),
                0, lines, paths.size());
    }

    private static boolean hasDiagramGeometry(List<PathBox> paths) {
        if (paths.size() >= 5) {
            return true;
        }
        for (PathBox path : paths) {
            if (path.curve() || path.diagonal()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A regular grid of thin horizontal and vertical rules without any curve,
     * diagonal or filled non-rectangle is a table, not a diagram. Diagrams with
     * arrows have diagonals and survive this filter.
     */
    static boolean looksLikeTable(List<PathBox> paths) {
        int horizontal = 0;
        int vertical = 0;
        boolean diagramGeometry = false;
        for (PathBox path : paths) {
            if (path.curve() || path.diagonal()) {
                diagramGeometry = true;
            }
            if (path.filled() && !path.rectangle()) {
                diagramGeometry = true;
            }
            if (path.height() <= THIN_RULE && path.width() >= MIN_RULE_LENGTH) {
                horizontal++;
            } else if (path.width() <= THIN_RULE && path.height() >= MIN_RULE_LENGTH) {
                vertical++;
            }
        }
        return !diagramGeometry && horizontal >= 3 && vertical >= 3;
    }

    private static boolean near(Rectangle2D a, Rectangle2D b) {
        double horizontalGap = Math.max(0,
                Math.max(a.getMinX(), b.getMinX()) - Math.min(a.getMaxX(), b.getMaxX()));
        double verticalGap = Math.max(0,
                Math.max(a.getMinY(), b.getMinY()) - Math.min(a.getMaxY(), b.getMaxY()));
        return horizontalGap <= CLUSTER_X_GAP && verticalGap <= CLUSTER_Y_GAP;
    }

    /** Union box of a non-empty path list. */
    private static Rectangle2D bounds(List<PathBox> paths) {
        double x0 = Double.MAX_VALUE;
        double y0 = Double.MAX_VALUE;
        double x1 = -Double.MAX_VALUE;
        double y1 = -Double.MAX_VALUE;
        for (PathBox path : paths) {
            x0 = Math.min(x0, path.x0());
            y0 = Math.min(y0, path.y0());
            x1 = Math.max(x1, path.x1());
            y1 = Math.max(y1, path.y1());
        }
        return new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0);
    }

    /** Text belongs to a cluster only when its baseline starts inside the box. */
    private static boolean inside(Rectangle2D box, TextBox line) {
        double x = (line.x0() + line.x1()) / 2.0;
        double baseline = line.y1();
        return x >= box.getMinX() && x <= box.getMaxX()
                && baseline >= box.getMinY() && baseline <= box.getMaxY();
    }

    /** Shortest box-to-box distance, zero when the boxes overlap. */
    private static double distance(Box a, Rectangle2D b) {
        double horizontalGap = Math.max(0,
                Math.max(a.x0(), b.getMinX()) - Math.min(a.x1(), b.getMaxX()));
        double verticalGap = Math.max(0,
                Math.max(a.y0(), b.getMinY()) - Math.min(a.y1(), b.getMaxY()));
        return Math.hypot(horizontalGap, verticalGap);
    }

    // ------------------------------------------------------------------
    // Internal boxes
    // ------------------------------------------------------------------

    private record PageContent(int page, double pageWidth, double pageHeight,
            List<PathBox> paths) {
    }

    private sealed interface Box permits PathBox, TextBox {
        double x0();

        double y0();

        double x1();

        double y1();

        default double width() {
            return x1() - x0();
        }

        default double height() {
            return y1() - y0();
        }
    }

    record PathBox(double x0, double y0, double x1, double y1, boolean curve,
            boolean diagonal, boolean rectangle, boolean closed, boolean filled, boolean stroked,
            double lineWidth) implements Box {
    }

    record TextBox(double x0, double y0, double x1, double y1, String text) implements Box {
    }

    private record WordBox(int page, double x0, double y0, double x1, double y1, String text) {
    }
}
