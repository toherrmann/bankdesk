package de.bankdesk.ui;

import de.bankdesk.bank.TanContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Überschrift und Zusatzzeile für TAN-Dialoge: für welchen Bank-Zugang die Rückfrage kommt, damit der Benutzer
 * weiß, mit welcher App er scannen bzw. freigeben muss (z. B. „Commerzbank privat“ / „Commerzbank · BLZ … ·
 * photoTAN“).
 *
 * @param heading Name des Zugangs, sonst der Bank, nie leer
 * @param detail  Bank laut Bankliste (wenn nicht schon in der Überschrift), BLZ und TAN-Verfahren; leer, wenn nichts
 *                davon bekannt ist
 * @param step    wofür die TAN gerade gilt (Einrichtung eines neuen Zugangs), sonst leer
 */
record TanTarget(String heading, String detail, String step) {

    /**
     * @param bankName Name der Bank aus der Bankliste zur BLZ oder {@code null}
     */
    static TanTarget of(TanContext context, String bankName) {
        String access = blankToNull(context.accessName());
        String bank = blankToNull(bankName);
        String heading = access != null ? access : bank != null ? bank : "Bank";
        List<String> parts = new ArrayList<>();
        if (bank != null && !heading.toLowerCase(Locale.ROOT).contains(bank.toLowerCase(Locale.ROOT))) {
            parts.add(bank);
        }
        if (blankToNull(context.bankCode()) != null) {
            parts.add("BLZ " + context.bankCode().trim());
        }
        if (blankToNull(context.tanMethod()) != null) {
            parts.add(context.tanMethod().trim());
        }
        String step = blankToNull(context.step());
        return new TanTarget(heading, String.join(" · ", parts), step == null ? "" : step);
    }

    /** Fenstertitel, z. B. „TAN-Abfrage – Commerzbank privat“. */
    String windowTitle(String prefix) {
        return prefix + " – " + heading;
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
