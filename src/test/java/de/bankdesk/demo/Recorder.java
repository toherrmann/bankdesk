package de.bankdesk.demo;

import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Nimmt Bilder der laufenden Anwendung auf. Die Headless-Plattform von JavaFX hat einen festen Bildschirm von
 * 1000 × 1000 Pixeln; deshalb wird nicht der Bildschirm abfotografiert, sondern jedes offene Fenster per
 * {@link Scene#snapshot} gezeichnet und zusammengesetzt: Hauptfenster, darüber Dialoge mit Titelleiste und
 * Schatten, darüber Popups (Auswahllisten), zuletzt ein gezeichneter Mauszeiger.
 */
final class Recorder {

    static final int TITLE_BAR = 34;

    private final Stage main;
    private final int width;
    private final int height;
    private GifWriter gif;
    private Path gifFile;
    private BufferedImage base;
    private double cursorX;
    private double cursorY;
    private boolean cursorVisible = true;
    private Runnable beforeCapture = () -> { };

    Recorder(Stage main, int width, int height) {
        this.main = main;
        this.width = width;
        this.height = height;
        this.cursorX = width * 0.6;
        this.cursorY = height * 0.6;
    }

    // ---- Aufnahme ---------------------------------------------------------------------------

    /** Läuft im JavaFX-Thread vor jeder Aufnahme (z. B. Spaltenbreiten anpassen). */
    void beforeCapture(Runnable action) {
        beforeCapture = action;
    }

    /** Neues Bild der Fenster, ohne Frame. */
    void refresh() {
        Fx.settle();
        Fx.run(beforeCapture);
        base = Fx.call(this::composeWindows);
    }

    /** Hält den aktuellen Zustand für die angegebene Zeit. */
    void hold(int millis) {
        refresh();
        add(millis, false);
    }

    /** Hält den aktuellen Zustand und nimmt dabei mehrmals auf (für laufende Fortschrittsanzeigen). */
    void film(int millis, int step) {
        for (int t = 0; t < millis; t += step) {
            hold(step);
            Fx.sleep(step);
        }
    }

    private void add(int millis, boolean click) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.drawImage(base, 0, 0, null);
        if (cursorVisible) {
            drawCursor(g, cursorX, cursorY, click);
        }
        g.dispose();
        if (gif == null) {
            try {
                gifFile = Files.createTempFile("bankdesk-demo", ".gif");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            gif = new GifWriter(gifFile);
        }
        gif.add(image, millis);
    }

    void hideCursor() {
        cursorVisible = false;
    }

    void showCursor() {
        cursorVisible = true;
    }

    // ---- Maus ---------------------------------------------------------------------------------

    /** Bewegt den Zeiger sichtbar zur Mitte des Knotens. */
    void moveTo(Node node) {
        Point2D target = Fx.call(() -> onScreen(node, 0.5, 0.5));
        moveTo(target.getX(), target.getY());
    }

    /** Bewegt den Zeiger zu einem Punkt relativ zum Knoten (0..1 der Breite/Höhe). */
    void moveTo(Node node, double fx, double fy) {
        Point2D target = Fx.call(() -> onScreen(node, fx, fy));
        moveTo(target.getX(), target.getY());
    }

    void moveTo(double x, double y) {
        refresh();
        double startX = cursorX;
        double startY = cursorY;
        double distance = Math.hypot(x - startX, y - startY);
        int steps = (int) Math.max(3, Math.min(12, distance / 60));
        for (int i = 1; i <= steps; i++) {
            double t = ease((double) i / steps);
            cursorX = startX + (x - startX) * t;
            cursorY = startY + (y - startY) * t;
            add(40, false);
        }
    }

    /** Zeigt einen Klick an der aktuellen Stelle (Ring um den Zeiger). */
    void clickMark() {
        add(140, true);
    }

    /**
     * Verschiebung, mit der ein Fenster gezeichnet wird: Dialoge mittig über dem Hauptfenster. Die Headless-Plattform
     * rückt sie an den Rand ihres 1000 × 1000 Pixel großen Bildschirms; ihre echte Lage bleibt dafür unverändert.
     */
    Point2D offset(Window window) {
        if (window == null || window == main) {
            return Point2D.ZERO;
        }
        if (window instanceof PopupWindow popup) {
            return offset(popup.getOwnerWindow());
        }
        Scene scene = window.getScene();
        double w = scene.getWidth();
        double h = scene.getHeight() + TITLE_BAR;
        double x = Math.round((width - w) / 2);
        double y = Math.max(8, Math.round((height - h) / 2)) + TITLE_BAR;
        return new Point2D(x - (window.getX() + scene.getX()), y - (window.getY() + scene.getY()));
    }

    private Point2D onScreen(Node node, double fx, double fy) {
        Bounds b = node.localToScreen(node.getLayoutBounds());
        Point2D shift = offset(node.getScene().getWindow());
        return new Point2D(b.getMinX() + b.getWidth() * fx + shift.getX(), b.getMinY() + b.getHeight() * fy + shift.getY());
    }

    private static double ease(double t) {
        return t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
    }

    // ---- Ausgabe ------------------------------------------------------------------------------

    /** Schreibt die bisher aufgenommenen Frames als GIF und beginnt eine neue Aufnahme. */
    void writeGif(Path file) {
        try {
            Files.createDirectories(file.getParent());
            gif.close();
            Files.move(gifFile, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        gif = null;
    }

    /** Speichert das aktuelle Bild als PNG (zur Kontrolle). */
    void writePng(Path file) {
        refresh();
        try {
            Files.createDirectories(file.getParent());
            javax.imageio.ImageIO.write(base, "png", file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- Zeichnen -----------------------------------------------------------------------------

    private BufferedImage composeWindows() {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(snapshot(main.getScene()), 0, 0, null);

        List<Window> windows = new ArrayList<>(Window.getWindows());
        for (Window window : windows) {
            if (window == main || !window.isShowing() || window instanceof PopupWindow) {
                continue;
            }
            drawDialog(g, window);
        }
        for (Window window : windows) {
            if (window.isShowing() && window instanceof PopupWindow) {
                Scene scene = window.getScene();
                Point2D shift = offset(window);
                g.drawImage(snapshot(scene), (int) Math.round(window.getX() + scene.getX() + shift.getX()),
                        (int) Math.round(window.getY() + scene.getY() + shift.getY()), null);
            }
        }
        g.dispose();
        return image;
    }

    private void drawDialog(Graphics2D g, Window window) {
        Scene scene = window.getScene();
        BufferedImage content = snapshot(scene);
        Point2D shift = offset(window);
        int x = (int) Math.round(window.getX() + scene.getX() + shift.getX());
        int y = (int) Math.round(window.getY() + scene.getY() + shift.getY());
        int w = content.getWidth();
        int h = content.getHeight();
        int top = y - TITLE_BAR;

        // dunkler Schleier über dem Hauptfenster (modaler Dialog) und weicher Schatten
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.18f));
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, width, height);
        for (int i = 14; i > 0; i--) {
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.035f));
            g.fill(new RoundRectangle2D.Double(x - i, top - i + 6, w + 2 * i, h + TITLE_BAR + 2 * i, 18, 18));
        }
        g.setComposite(AlphaComposite.SrcOver);

        // Titelleiste wie ein schlichter Fensterrahmen
        g.setColor(new Color(0xEE, 0xEC, 0xE8));
        g.fill(new RoundRectangle2D.Double(x, top, w, TITLE_BAR + 12, 12, 12));
        g.setColor(new Color(0xD4, 0xD0, 0xC8));
        g.drawLine(x, y - 1, x + w - 1, y - 1);
        String title = window instanceof Stage stage ? stage.getTitle() : "";
        if (title != null && !title.isEmpty()) {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.setColor(new Color(0x33, 0x33, 0x33));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(title, x + (w - fm.stringWidth(title)) / 2, top + (TITLE_BAR + fm.getAscent()) / 2 - 2);
        }
        // Schließen-Knopf
        int cx = x + w - 22;
        int cy = top + TITLE_BAR / 2;
        g.setColor(new Color(0xDD, 0xDA, 0xD4));
        g.fillOval(cx - 10, cy - 10, 20, 20);
        g.setColor(new Color(0x55, 0x55, 0x55));
        g.setStroke(new BasicStroke(1.6f));
        g.drawLine(cx - 4, cy - 4, cx + 4, cy + 4);
        g.drawLine(cx - 4, cy + 4, cx + 4, cy - 4);

        g.drawImage(content, x, y, null);
    }

    private static BufferedImage snapshot(Scene scene) {
        WritableImage image = scene.snapshot(null);
        int w = (int) image.getWidth();
        int h = (int) image.getHeight();
        int[] argb = new int[w * h];
        image.getPixelReader().getPixels(0, 0, w, h, javafx.scene.image.PixelFormat.getIntArgbInstance(), argb, 0, w);
        BufferedImage result = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        result.setRGB(0, 0, w, h, argb, 0, w);
        return result;
    }

    private static void drawCursor(Graphics2D g, double x, double y, boolean click) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int px = (int) Math.round(x);
        int py = (int) Math.round(y);
        if (click) {
            g.setColor(new Color(0xF2, 0x8C, 0x28, 150));
            g.setStroke(new BasicStroke(3f));
            g.drawOval(px - 16, py - 16, 32, 32);
        }
        Polygon arrow = new Polygon(
                new int[]{0, 0, 5, 9, 12, 8, 14},
                new int[]{0, 19, 14, 22, 20, 13, 13}, 7);
        arrow.translate(px, py);
        g.setColor(Color.BLACK);
        g.fillPolygon(arrow);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(1.4f));
        g.drawPolygon(arrow);
    }
}
