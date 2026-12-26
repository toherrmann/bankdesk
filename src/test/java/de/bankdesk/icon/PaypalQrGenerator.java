package de.bankdesk.icon;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import de.bankdesk.service.AboutService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Erzeugt den QR-Code mit der PayPal-Adresse ({@link AboutService#PAYPAL}) für den Dialog „Über BankDesk“, mit
 * {@code ./gradlew appIcons}. Die Datei {@code src/main/resources/images/paypal-qr.png} wird committet; ZXing ist nur
 * Testabhängigkeit und wird nicht ausgeliefert. {@code PaypalQrTest} prüft, dass das Bild zur Adresse passt.
 */
@EnabledIfSystemProperty(named = "bankdesk.icons", matches = "true")
class PaypalQrGenerator {

    /** Pixel je Modul; der Dialog zeigt das Bild verkleinert, damit es auch auf HiDPI-Bildschirmen scharf bleibt. */
    private static final int MODULE = 8;
    private static final int QUIET_ZONE = 4;

    @Test
    void erzeugen() throws Exception {
        Path project = Path.of(System.getProperty("bankdesk.icons.project", ".")).toAbsolutePath();
        Path target = Files.createDirectories(project.resolve("src/main/resources/images")).resolve("paypal-qr.png");

        BitMatrix matrix = new QRCodeWriter().encode(AboutService.PAYPAL, BarcodeFormat.QR_CODE, 0, 0,
                Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 0));
        int modules = matrix.getWidth() + 2 * QUIET_ZONE;
        BufferedImage image = new BufferedImage(modules * MODULE, modules * MODULE, BufferedImage.TYPE_BYTE_BINARY);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int mx = x / MODULE - QUIET_ZONE;
                int my = y / MODULE - QUIET_ZONE;
                boolean dark = mx >= 0 && my >= 0 && mx < matrix.getWidth() && my < matrix.getHeight() && matrix.get(mx, my);
                image.setRGB(x, y, dark ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        ImageIO.write(image, "png", target.toFile());
    }
}
