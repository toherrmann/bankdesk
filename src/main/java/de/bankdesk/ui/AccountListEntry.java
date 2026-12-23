package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountView;

import java.math.BigDecimal;

/**
 * Zeile der Kontenliste im Bereich „Umsätze“: entweder ein Bank-Zugang als Gruppenkopf ({@code account == null})
 * oder eines seiner Konten.
 */
record AccountListEntry(BankAccess access, AccountView account) {

    static AccountListEntry of(BankAccess access) {
        return new AccountListEntry(access, null);
    }

    static AccountListEntry of(BankAccess access, AccountView account) {
        return new AccountListEntry(access, account);
    }

    /** Gruppenkopf (Bank-Zugang), überspannt beide Spalten. */
    boolean isAccess() {
        return account == null;
    }

    String label() {
        return isAccess() ? access.getName() : account.displayName();
    }

    BigDecimal balance() {
        return isAccess() ? null : account.balance();
    }

    String currency() {
        return isAccess() ? null : account.currency();
    }

    long accessId() {
        return access.getId();
    }
}
