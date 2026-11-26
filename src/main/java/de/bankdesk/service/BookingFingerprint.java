package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Merkmal zur Duplikaterkennung. FinTS liefert nicht in jeder Antwort eine stabile Buchungs-ID,
 * deshalb ein SHA-256 über die fachlichen Daten (Konto, Buchungstag, Valuta, Betrag, Währung,
 * Gegenpartei, Verwendungszweck) plus laufender Nummer für inhaltsgleiche Buchungen.
 *
 * <p>Die laufende Nummer zählt gleiche Buchungen innerhalb eines Abrufs. Damit sie bei einem
 * erneuten Abruf gleich vergeben wird, muss jeder Abruf ganze Buchungstage enthalten – der Abruf
 * beginnt deshalb am letzten bekannten Buchungstag (siehe {@code AccountSyncService}).
 */
final class BookingFingerprint {

    private BookingFingerprint() {
    }

    /** Fingerprints in derselben Reihenfolge wie {@code bookings}. */
    static List<String> compute(String iban, List<BookingData> bookings) {
        Map<String, Integer> occurrences = new HashMap<>();
        List<String> result = new ArrayList<>(bookings.size());
        for (BookingData booking : bookings) {
            String content = content(iban, booking);
            int occurrence = occurrences.merge(content, 1, Integer::sum) - 1;
            result.add(sha256(content + "|" + occurrence));
        }
        return result;
    }

    private static String content(String iban, BookingData b) {
        return String.join("|",
                iban,
                String.valueOf(b.bookingDate()),
                String.valueOf(b.valueDate()),
                b.amount() == null ? "" : b.amount().stripTrailingZeros().toPlainString(),
                text(b.currency()),
                text(b.counterpartyIban()),
                text(b.counterpartyName()),
                text(b.purpose()));
    }

    private static String text(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
