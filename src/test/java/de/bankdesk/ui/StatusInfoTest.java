package de.bankdesk.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StatusInfoTest {

    private final StatusInfo statusInfo = new StatusInfo();

    @Test
    void showSetztHinweis() {
        statusInfo.show("Abruf abgeschlossen", "2 Konten abgerufen.");

        StatusInfo.Message message = statusInfo.getMessage();
        assertThat(message.text()).isEqualTo("Abruf abgeschlossen: 2 Konten abgerufen.");
        assertThat(message.warning()).isFalse();
    }

    @Test
    void mehrzeiligerTextWirdEinzeilig() {
        statusInfo.warn("Abruf abgeschlossen", "1 Konto abgerufen.\n• Umsätze nicht verfügbar\n\nBank: ok");

        StatusInfo.Message message = statusInfo.getMessage();
        assertThat(message.text()).isEqualTo("Abruf abgeschlossen: 1 Konto abgerufen. · Umsätze nicht verfügbar · Bank: ok");
        assertThat(message.warning()).isTrue();
    }

    @Test
    void gleicherTextMeldetErneut() {
        List<StatusInfo.Message> received = new ArrayList<>();
        statusInfo.messageProperty().addListener((obs, old, now) -> received.add(now));

        statusInfo.show("Keine Konten", "Bitte zuerst Salden aktualisieren.");
        statusInfo.show("Keine Konten", "Bitte zuerst Salden aktualisieren.");

        assertThat(received).hasSize(2);
    }
}
