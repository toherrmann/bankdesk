package de.bankdesk.service;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Der committete QR-Code im Dialog „Über BankDesk“ muss genau die PayPal-Adresse enthalten. */
class PaypalQrTest {

    @Test
    void qrCodeEnthaeltPaypalAdresse() throws Exception {
        BufferedImage image;
        try (InputStream in = getClass().getResourceAsStream("/images/paypal-qr.png")) {
            assertThat(in).as("QR-Code fehlt, ./gradlew appIcons").isNotNull();
            image = ImageIO.read(in);
        }
        int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        RGBLuminanceSource source = new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels);

        String text = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();

        assertThat(text).isEqualTo(AboutService.PAYPAL);
    }
}
