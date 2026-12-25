package de.bankdesk.service;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AccountViewTest {

    private static AccountView account(String iban, String accountNumber) {
        return new AccountView(1L, 1L, "Zugang", "Konto", null, iban, null, "EUR", null, null, null, null, null, null,
                Set.of(), accountNumber);
    }

    @Test
    void ibanUndKartennummerInViererGruppen() {
        assertThat(account("DE89370400440532013000", null).formattedIdentifier())
                .isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(account(null, "4111111111111111").formattedIdentifier()).isEqualTo("4111 1111 1111 1111");
    }

    @Test
    void andereKennungBleibtUnveraendert() {
        assertThat(account(null, "erika@example.org").formattedIdentifier()).isEqualTo("erika@example.org");
    }
}
