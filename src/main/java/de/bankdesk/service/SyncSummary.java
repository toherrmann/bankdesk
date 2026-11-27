package de.bankdesk.service;

import java.util.List;

/** Ergebnis eines Abrufs für die Anzeige. */
public record SyncSummary(int accounts, int newAccounts, int newBookings, List<String> warnings) {

    public SyncSummary {
        warnings = List.copyOf(warnings);
    }
}
