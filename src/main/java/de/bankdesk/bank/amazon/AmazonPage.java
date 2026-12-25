package de.bankdesk.bank.amazon;

import java.net.URI;

/**
 * Eine geladene Amazon-Seite.
 *
 * @param url       Adresse nach dem Laden (nach Weiterleitungen, z. B. zur Anmeldung)
 * @param title     Titel der Seite
 * @param text      sichtbarer Text ({@code document.body.innerText}); daraus liest der Parser
 * @param structure DOM-Gerüst ohne Text (nur für die Strukturprobe), sonst leer
 */
public record AmazonPage(URI url, String title, String text, String structure) {

    public AmazonPage {
        title = title == null ? "" : title;
        text = text == null ? "" : text;
        structure = structure == null ? "" : structure;
    }

    @Override
    public String toString() {
        // Nie den Inhalt: er enthält Bestellungen und Zahlungsdaten.
        return "AmazonPage[" + (url == null ? "-" : url.getPath()) + "]";
    }
}
