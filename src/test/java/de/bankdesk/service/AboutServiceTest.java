package de.bankdesk.service;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class AboutServiceTest {

    @Test
    void liestSystemangaben() {
        Properties system = new Properties();
        system.setProperty("java.runtime.version", "27+12");
        system.setProperty("java.vendor", "Eclipse Adoptium");
        system.setProperty("javafx.runtime.version", "27.0.1+1");
        system.setProperty("os.name", "Linux");
        system.setProperty("os.version", "7.0.0");
        system.setProperty("os.arch", "amd64");

        AboutInfo info = AboutService.of("1.2.3", true, system);

        assertThat(info.version()).isEqualTo("1.2.3");
        assertThat(info.mode()).isEqualTo("Echtbetrieb – echte Banken");
        assertThat(info.java()).isEqualTo("27+12 (Eclipse Adoptium)");
        assertThat(info.javaFx()).isEqualTo("27.0.1+1");
        assertThat(info.os()).isEqualTo("Linux 7.0.0 (amd64)");
        assertThat(info.asText()).isEqualTo("""
                BankDesk 1.2.3
                Betriebsart: Echtbetrieb – echte Banken
                Java: 27+12 (Eclipse Adoptium)
                JavaFX: 27.0.1+1
                Betriebssystem: Linux 7.0.0 (amd64)
                """);
    }

    @Test
    void fehlendeAngabenAlsFragezeichen() {
        AboutInfo info = AboutService.of("Entwicklung", false, new Properties());

        assertThat(info.mode()).isEqualTo("Testbetrieb – Test-Bank");
        assertThat(info.java()).isEqualTo("? (?)");
        assertThat(info.javaFx()).isEqualTo("?");
        assertThat(info.os()).isEqualTo("? (?)");
    }

    @Test
    void paypalAdresseIstHttps() {
        assertThat(AboutService.PAYPAL).isEqualTo("https://www.paypal.me/TorstenBankDesk");
    }
}
