package de.bankdesk.bank.amazon;

import de.bankdesk.bank.SyncResult;

import java.util.List;

/** Ergebnis eines Amazon-Abrufs: Konto mit Zahlungen wie bei den Banken, dazu die Bestellungen mit Artikeln. */
public record AmazonResult(SyncResult sync, List<AmazonOrderData> orders) {

    public AmazonResult {
        orders = orders == null ? List.of() : List.copyOf(orders);
    }
}
