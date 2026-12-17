package de.bankdesk.demo;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Schreibt ein animiertes GIF (Endlosschleife) fortlaufend, ohne alle Bilder im Speicher zu halten. Gleiche
 * aufeinanderfolgende Bilder werden zu einem Frame mit längerer Dauer zusammengefasst; von jedem weiteren Frame
 * wird nur das geänderte Rechteck geschrieben, der Rest bleibt stehen. Das hält die Dateien trotz Full HD klein.
 */
final class GifWriter implements Closeable {

    private final ImageWriter writer;
    private final ImageOutputStream out;
    /** Zuletzt geschriebenes Bild (Vergleich für das geänderte Rechteck). */
    private BufferedImage written;
    /** Noch nicht geschriebenes Bild; seine Dauer wächst, solange gleiche Bilder folgen. */
    private BufferedImage pending;
    private int pendingDelay;

    GifWriter(Path file) {
        try {
            writer = ImageIO.getImageWritersByFormatName("gif").next();
            out = ImageIO.createImageOutputStream(file.toFile());
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void add(BufferedImage image, int delayMs) {
        if (pending != null && changedArea(pending, image) == null) {
            pendingDelay += delayMs;
            return;
        }
        flush();
        pending = image;
        pendingDelay = delayMs;
    }

    private void flush() {
        if (pending == null) {
            return;
        }
        try {
            Rectangle area = written == null ? new Rectangle(0, 0, pending.getWidth(), pending.getHeight())
                    : changedArea(written, pending);
            if (area == null) {
                area = new Rectangle(0, 0, 1, 1);
            }
            BufferedImage part = copy(pending, area);
            ImageTypeSpecifier type = ImageTypeSpecifier.createFromRenderedImage(part);
            IIOMetadata metadata = writer.getDefaultImageMetadata(type, writer.getDefaultWriteParam());
            configure(metadata, pendingDelay, area, written == null);
            writer.writeToSequence(new IIOImage(part, null, metadata), writer.getDefaultWriteParam());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        written = pending;
        pending = null;
    }

    @Override
    public void close() {
        flush();
        try {
            writer.endWriteSequence();
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
    }

    private static Rectangle changedArea(BufferedImage a, BufferedImage b) {
        int w = a.getWidth();
        int h = a.getHeight();
        int[] rowA = new int[w];
        int[] rowB = new int[w];
        int minX = w;
        int minY = h;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < h; y++) {
            a.getRGB(0, y, w, 1, rowA, 0, w);
            b.getRGB(0, y, w, 1, rowB, 0, w);
            for (int x = 0; x < w; x++) {
                if (rowA[x] != rowB[x]) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = y;
                }
            }
        }
        return maxX < 0 ? null : new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    private static BufferedImage copy(BufferedImage image, Rectangle area) {
        BufferedImage part = new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_RGB);
        part.getGraphics().drawImage(image, -area.x, -area.y, null);
        return part;
    }

    private static void configure(IIOMetadata metadata, int delayMs, Rectangle area, boolean first)
            throws IOException {
        String format = metadata.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(format);

        IIOMetadataNode descriptor = child(root, "ImageDescriptor");
        descriptor.setAttribute("imageLeftPosition", Integer.toString(area.x));
        descriptor.setAttribute("imageTopPosition", Integer.toString(area.y));
        descriptor.setAttribute("imageWidth", Integer.toString(area.width));
        descriptor.setAttribute("imageHeight", Integer.toString(area.height));

        IIOMetadataNode control = child(root, "GraphicControlExtension");
        control.setAttribute("disposalMethod", "doNotDispose");
        control.setAttribute("userInputFlag", "FALSE");
        control.setAttribute("transparentColorFlag", "FALSE");
        control.setAttribute("delayTime", Integer.toString(Math.max(2, Math.round(delayMs / 10f))));
        control.setAttribute("transparentColorIndex", "0");

        if (first) {
            IIOMetadataNode extensions = child(root, "ApplicationExtensions");
            IIOMetadataNode loop = new IIOMetadataNode("ApplicationExtension");
            loop.setAttribute("applicationID", "NETSCAPE");
            loop.setAttribute("authenticationCode", "2.0");
            loop.setUserObject(new byte[]{1, 0, 0}); // Endlosschleife
            extensions.appendChild(loop);
        }
        metadata.setFromTree(format, root);
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equalsIgnoreCase(name)) {
                return (IIOMetadataNode) root.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }
}
