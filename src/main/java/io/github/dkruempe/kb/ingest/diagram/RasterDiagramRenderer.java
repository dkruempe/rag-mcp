package io.github.dkruempe.kb.ingest.diagram;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Renders a {@link VectorDiagram} as a 300 DPI PNG.
 *
 * <p>The page is rendered with {@link PDFRenderer}, then cropped to the diagram
 * bounding box. PDFBox renders the page with rotation and crop box applied; the
 * same transform is used here to put the user-space box onto the rendered
 * pixels. A small padding keeps the outer stroke of a frame from being clipped
 * at the crop edge; the detector bbox itself is not changed.</p>
 */
public class RasterDiagramRenderer {

    /** Raster fallback resolution. */
    public static final float DPI = 300f;

    /** Padding in PDF points added on each side of the crop. */
    static final double PADDING_POINTS = 2.0;

    /** Renders the full page at {@link #DPI}. */
    public BufferedImage renderPage(PDDocument pdf, int pageIndex) throws IOException {
        return new PDFRenderer(pdf).renderImageWithDPI(pageIndex, DPI, ImageType.RGB);
    }

    /** Renders one diagram from an open document. */
    public byte[] render(PDDocument pdf, VectorDiagram diagram) throws IOException {
        if (diagram == null) {
            throw new IllegalArgumentException("diagram must not be null");
        }
        PDPage page = pdf.getPage(diagram.pageIndex());
        BufferedImage pageImage = renderPage(pdf, diagram.pageIndex());
        return cropToPng(pageImage, page, diagram);
    }

    /** Convenience overload that opens and closes the PDF itself. */
    public byte[] render(byte[] pdfBytes, VectorDiagram diagram) throws IOException {
        if (pdfBytes == null || pdfBytes.length == 0) {
            throw new IllegalArgumentException("pdfBytes must not be empty");
        }
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            return render(pdf, diagram);
        }
    }

    /** Crops one already rendered page image to the diagram box and encodes PNG. */
    public byte[] cropToPng(BufferedImage pageImage, PDPage page, VectorDiagram diagram)
            throws IOException {
        Rectangle crop = pixelBounds(page, diagram.bbox(), DPI / 72f, PADDING_POINTS);
        int x = Math.max(0, Math.min(crop.x, pageImage.getWidth() - 1));
        int y = Math.max(0, Math.min(crop.y, pageImage.getHeight() - 1));
        int width = Math.max(1, Math.min(crop.width, pageImage.getWidth() - x));
        int height = Math.max(1, Math.min(crop.height, pageImage.getHeight() - y));

        BufferedImage source = pageImage.getSubimage(x, y, width, height);
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(copy, "png", output)) {
            throw new IOException("PNG writer is not available");
        }
        return output.toByteArray();
    }

    /**
     * Maps a PDF user-space box to pixel coordinates of the image produced by
     * {@link PDFRenderer#renderImageWithDPI(int, float, ImageType)}.
     */
    static Rectangle pixelBounds(PDPage page, Rectangle2D userBox, float scale,
            double paddingPoints) {
        PDRectangle cropBox = page.getCropBox();
        AffineTransform transform = new AffineTransform();
        transform.scale(scale, scale);
        int rotation = page.getRotation() % 360;
        if (rotation < 0) {
            rotation += 360;
        }
        if (rotation != 0) {
            double translateX = 0;
            double translateY = 0;
            switch (rotation) {
                case 90 -> translateX = cropBox.getHeight();
                case 180 -> {
                    translateX = cropBox.getWidth();
                    translateY = cropBox.getHeight();
                }
                case 270 -> translateY = cropBox.getWidth();
                default -> {
                    // Unsupported rotation; PDFRenderer also ignores the angle.
                }
            }
            transform.translate(translateX, translateY);
            transform.rotate(Math.toRadians(rotation));
        }
        transform.translate(0, cropBox.getHeight());
        transform.scale(1, -1);
        transform.translate(-cropBox.getLowerLeftX(), -cropBox.getLowerLeftY());

        double padding = Math.max(0, paddingPoints);
        Rectangle2D padded = new Rectangle2D.Double(
                userBox.getMinX() - padding,
                userBox.getMinY() - padding,
                userBox.getWidth() + 2 * padding,
                userBox.getHeight() + 2 * padding);

        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double[][] corners = {
                {padded.getMinX(), padded.getMinY()},
                {padded.getMaxX(), padded.getMinY()},
                {padded.getMaxX(), padded.getMaxY()},
                {padded.getMinX(), padded.getMaxY()}
        };
        for (double[] corner : corners) {
            Point2D point = transform.transform(new Point2D.Double(corner[0], corner[1]), null);
            minX = Math.min(minX, point.getX());
            minY = Math.min(minY, point.getY());
            maxX = Math.max(maxX, point.getX());
            maxY = Math.max(maxY, point.getY());
        }

        int x = (int) Math.floor(minX);
        int y = (int) Math.floor(minY);
        int width = Math.max(1, (int) Math.ceil(maxX) - x);
        int height = Math.max(1, (int) Math.ceil(maxY) - y);
        return new Rectangle(x, y, width, height);
    }
}
