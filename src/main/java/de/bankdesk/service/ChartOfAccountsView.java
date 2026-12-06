package de.bankdesk.service;

/** Lesemodell eines Kontenplans für die Oberfläche. */
public record ChartOfAccountsView(long id, String name, long ledgerAccountCount) {

    @Override
    public String toString() {
        return name;
    }
}
