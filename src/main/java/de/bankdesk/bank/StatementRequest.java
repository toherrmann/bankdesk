package de.bankdesk.bank;

import java.util.List;

/**
 * Ein Konto im Abruf elektronischer Kontoauszüge.
 *
 * @param iban            Konto
 * @param pendingReceipts Quittungen früherer Auszüge, die die Bank noch nicht bekommen hat
 */
public record StatementRequest(String iban, List<byte[]> pendingReceipts) {

    public StatementRequest {
        pendingReceipts = pendingReceipts == null ? List.of() : List.copyOf(pendingReceipts);
    }
}
