package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.DepotTransactionData;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Merkmal zur Duplikaterkennung von Wertpapierumsätzen: SHA-256 über Depot, Handelstag, Valuta, ISIN/WKN, Stückzahl,
 * Betrag, Referenz und Storno plus laufender Nummer für inhaltsgleiche Umsätze eines Abrufs. Wie bei
 * {@link BookingFingerprint} beginnt jeder Abruf am letzten bekannten Handelstag, damit die Nummer stabil bleibt.
 */
final class DepotFingerprint {

    private DepotFingerprint() {
    }

    /** Fingerprints in derselben Reihenfolge wie {@code transactions}. */
    static List<String> compute(String depot, List<DepotTransactionData> transactions) {
        Map<String, Integer> occurrences = new HashMap<>();
        List<String> result = new ArrayList<>(transactions.size());
        for (DepotTransactionData t : transactions) {
            String content = String.join("|", depot, String.valueOf(t.tradeDate()), String.valueOf(t.valueDate()),
                    text(t.isin()), text(t.wkn()), number(t.quantity()), number(t.amount()), text(t.currency()),
                    text(t.reference()), String.valueOf(t.cancelled()));
            int occurrence = occurrences.merge(content, 1, Integer::sum) - 1;
            result.add(sha256(content + "|" + occurrence));
        }
        return result;
    }

    private static String number(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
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
