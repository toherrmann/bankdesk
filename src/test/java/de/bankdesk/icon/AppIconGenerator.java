package de.bankdesk.icon;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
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

/**
 * Erzeugt das Programmsymbol aus dem 3D-Logo {@code docs/assets/bank-logo-3d.png} (1024 × 1024, ohne Animation).
 * Aufruf mit {@code ./gradlew appIcons}; die Dateien werden committet: {@code src/packaging/icons/bankdesk.png|.ico|.icns}
 * für jpackage, {@code src/main/resources/icons/} für Fenster und Info-Dialog, {@code docs/assets/favicon.png} und
 * {@code docs/assets/bankdesk.png} für die Projektseite. Läuft nicht mit {@code ./gradlew test}.
 */
@EnabledIfSystemProperty(named = "bankdesk.icons", matches = "true")
class AppIconGenerator {

    @Test
    void erzeugen() throws Exception {
        Path project = Path.of(System.getProperty("bankdesk.icons.project", ".")).toAbsolutePath();
        Path packaging = Files.createDirectories(project.resolve("src/packaging/icons"));
        Path resources = Files.createDirectories(project.resolve("src/main/resources/icons"));
        Path site = project.resolve("docs/assets");
        BufferedImage source = ImageIO.read(site.resolve("bank-logo-3d.png").toFile());

        Map<Integer, byte[]> png = new LinkedHashMap<>();
        for (int size : List.of(16, 24, 32, 48, 64, 128, 256, 512, 1024)) {
            png.put(size, toPng(scale(source, size)));
        }

        Files.write(packaging.resolve("bankdesk.png"), png.get(512));
        Files.write(packaging.resolve("bankdesk.ico"), ico(png, List.of(16, 24, 32, 48, 64, 128, 256)));
        Files.write(packaging.resolve("bankdesk.icns"), icns(png));
        for (int size : List.of(16, 32, 64, 128, 256)) {
            Files.write(resources.resolve("bankdesk-" + size + ".png"), png.get(size));
        }
        Files.write(site.resolve("favicon.png"), png.get(32));
        Files.write(site.resolve("bankdesk.png"), png.get(256));
    }

    /** Verkleinert in Halbierungsschritten (bilinear), damit kleine Größen nicht flimmern; letzter Schritt bikubisch. */
    private static BufferedImage scale(BufferedImage source, int size) {
        BufferedImage image = source;
        while (image.getWidth() / 2 >= size) {
            image = resize(image, image.getWidth() / 2, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        }
        return image.getWidth() == size ? image : resize(image, size, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    }

    private static BufferedImage resize(BufferedImage image, int size, Object interpolation) {
        BufferedImage target = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = target.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(image, 0, 0, size, size, null);
        g.dispose();
        return target;
    }

    private static byte[] toPng(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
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
