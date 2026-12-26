package de.bankdesk.icon;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.kordamp.ikonli.javafx.FontIcon;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Erzeugt das Programmsymbol: das Logo der Kopfzeile ({@code fas-landmark}, Font Awesome Free, CC BY 4.0) weiß auf
 * abgerundetem Blau. Aufruf mit {@code ./gradlew appIcons}; die Dateien werden committet:
 * {@code src/packaging/icons/bankdesk.png|.ico|.icns} für jpackage und {@code src/main/resources/icons/} für die Fenster.
 * Läuft nicht mit {@code ./gradlew test}.
 */
@EnabledIfSystemProperty(named = "bankdesk.icons", matches = "true")
class AppIconGenerator {

    /** {@code -bd-blue} aus bankdesk.css. */
    private static final Color BLUE = Color.web("#2087AB");

    @Test
    void erzeugen() throws Exception {
        Path project = Path.of(System.getProperty("bankdesk.icons.project", ".")).toAbsolutePath();
        Path packaging = Files.createDirectories(project.resolve("src/packaging/icons"));
        Path resources = Files.createDirectories(project.resolve("src/main/resources/icons"));

        Platform.startup(() -> { });
        Map<Integer, byte[]> png = new LinkedHashMap<>();
        for (int size : List.of(16, 24, 32, 48, 64, 128, 256, 512, 1024)) {
            png.put(size, render(size));
        }
        Platform.exit();

        Files.write(packaging.resolve("bankdesk.png"), png.get(512));
        Files.write(packaging.resolve("bankdesk.ico"), ico(png, List.of(16, 24, 32, 48, 64, 128, 256)));
        Files.write(packaging.resolve("bankdesk.icns"), icns(png));
        for (int size : List.of(16, 32, 64, 256)) {
            Files.write(resources.resolve("bankdesk-" + size + ".png"), png.get(size));
        }
    }

    private static byte[] render(int size) throws Exception {
        CompletableFuture<byte[]> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                double margin = Math.round(size * 0.04);
                Rectangle background = new Rectangle(size - 2 * margin, size - 2 * margin, BLUE);
                background.setArcWidth(size * 0.36);
                background.setArcHeight(size * 0.36);
                FontIcon logo = new FontIcon("fas-landmark");
                logo.setIconColor(Color.WHITE);
                logo.setIconSize((int) Math.round(size * 0.56));
                StackPane pane = new StackPane(background, logo);
                pane.setPrefSize(size, size);
                pane.setMinSize(size, size);
                pane.setMaxSize(size, size);
                pane.setStyle("-fx-background-color: transparent;");
                Scene scene = new Scene(pane, size, size, Color.TRANSPARENT);
                pane.applyCss();
                pane.layout();
                SnapshotParameters parameters = new SnapshotParameters();
                parameters.setFill(Color.TRANSPARENT);
                WritableImage image = scene.getRoot().snapshot(parameters, new WritableImage(size, size));
                result.complete(toPng(image));
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        return result.get();
    }

    private static byte[] toPng(WritableImage image) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(buffered, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Windows-ICO mit PNG-Einträgen (ab Windows Vista). */
    private static byte[] ico(Map<Integer, byte[]> png, List<Integer> sizes) {
        int headerSize = 6 + 16 * sizes.size();
        int total = headerSize + sizes.stream().mapToInt(size -> png.get(size).length).sum();
        ByteBuffer buffer = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) sizes.size());
        int offset = headerSize;
        for (int size : sizes) {
            byte[] data = png.get(size);
            buffer.put((byte) (size >= 256 ? 0 : size)).put((byte) (size >= 256 ? 0 : size));
            buffer.put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32);
            buffer.putInt(data.length).putInt(offset);
            offset += data.length;
        }
        sizes.forEach(size -> buffer.put(png.get(size)));
        return buffer.array();
    }

    /** macOS-ICNS mit PNG-Einträgen. */
    private static byte[] icns(Map<Integer, byte[]> png) throws IOException {
        Map<String, Integer> types = new LinkedHashMap<>();
        types.put("icp4", 16);
        types.put("icp5", 32);
        types.put("icp6", 64);
        types.put("ic07", 128);
        types.put("ic08", 256);
        types.put("ic09", 512);
        types.put("ic10", 1024);
        types.put("ic11", 32);
        types.put("ic12", 64);
        types.put("ic13", 256);
        types.put("ic14", 512);
        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(chunks);
        for (Map.Entry<String, Integer> type : types.entrySet()) {
            byte[] data = png.get(type.getValue());
            out.writeBytes(type.getKey());
            out.writeInt(8 + data.length);
            out.write(data);
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        DataOutputStream header = new DataOutputStream(file);
        header.writeBytes("icns");
        header.writeInt(8 + chunks.size());
        header.write(chunks.toByteArray());
        return file.toByteArray();
    }
}
