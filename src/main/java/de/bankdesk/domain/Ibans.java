package de.bankdesk.domain;

import de.speedbanking.iban.Formatter;
import de.speedbanking.iban.Iban;

import java.util.Locale;

/**
 * Schreibweise von IBANs für Eingabe und Anzeige. Die Prüfung selbst (Zeichen, Länge je Land,
 * Prüfziffer Modulo 97) übernimmt {@link Iban} aus iban-commons. Diese ist in der
 * Standard-Konfiguration streng (keine Leerzeichen, keine Kleinbuchstaben); Eingaben werden
 * deshalb vorher mit {@link #normalize(String)} bereinigt, statt die globale {@code IbanConfig}
 * zu ändern.
 */
public final class Ibans {

    private Ibans() {
    }

    /** Entfernt Leerraum und wandelt in Großbuchstaben um; {@code null} wird zu "". */
    public static String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
    }

    /** Prüft beliebig geschriebenen Text (mit Leerzeichen, Kleinbuchstaben) auf eine gültige IBAN. */
    public static boolean isValid(String text) {
        return Iban.isValid(normalize(text));
    }

    /** Vierergruppen für die Anzeige, auch für ungültigen Text; {@code null} oder leer ergibt "". */
    public static String format(String text) {
        String formatted = Formatter.format(normalize(text));
        return formatted == null ? "" : formatted;
    }

    /**
     * Kontokennung für die Anzeige: IBANs und reine Ziffernfolgen (Konto- und Kartennummern) in Vierergruppen,
     * andere Kennungen (PSD2-Konten ohne IBAN, z. B. die E-Mail-Adresse bei PayPal) unverändert;
     * {@code null} ergibt "".
     */
    public static String formatIdentifier(String text) {
        if (text == null) {
            return "";
        }
        return isValid(text) || isDigits(text) ? format(text) : text.strip();
    }

    /** Kontokennung zum Kopieren: IBANs und Ziffernfolgen ohne Leerzeichen, andere Kennungen unverändert. */
    public static String normalizeIdentifier(String text) {
        if (text == null) {
            return "";
        }
        return isValid(text) || isDigits(text) ? normalize(text) : text.strip();
    }

    /** Nur Ziffern (Leerraum erlaubt), z. B. eine Karten- oder Kontonummer. */
    public static boolean isDigits(String text) {
        return text != null && normalize(text).matches("\\d+");
    }
}
