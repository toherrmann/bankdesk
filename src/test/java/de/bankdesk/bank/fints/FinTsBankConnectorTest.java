package de.bankdesk.bank.fints;

import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.SyncRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Prüft die FinTS-Anbindung ohne Bankverbindung (Endpunkt mit .invalid-Domain). */
class FinTsBankConnectorTest {

    @TempDir private Path passportDir;

    private final BankInteraction interaction = mock(BankInteraction.class);

    private FinTsBankConnector connector(String productId) {
        return new FinTsBankConnector(interaction, productId, "0.1", passportDir.toString());
    }

    @Test
    void setztProduktregistrierungAlsKernelParameter() {
        var parameters = connector(" 1234567890ABCDEF ").kernelParameters();

        assertThat(parameters.getProperty("client.product.name")).isEqualTo("1234567890ABCDEF");
        assertThat(parameters.getProperty("client.product.version")).isEqualTo("0.1");
    }

    @Test
    void ohneProduktregistrierungBleibtHbci4jBeiSeinerTestRegistrierung() {
        assertThat(connector("").kernelParameters()).isEmpty();
    }

    @Test
    void unlesbarePassportDateiMeldetHinweisOhneBankverbindung() throws Exception {
        FinTsBankConnector connector = connector("");
        Path passport = connector.passportPath("12345678", "kunde");
        Files.writeString(passport, "kein gültiger Passport");

        BankLogin login = new BankLogin("12345678", "kunde", "falsch".toCharArray(), null);
        assertThatThrownBy(() -> connector.synchronize(login, new BankEndpoint("https://fints.example.invalid/fints"),
                SyncRequest.accountsAndBalances()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(FinTsBankConnector.PASSPORT_UNREADABLE)
                .hasNoCause();
        assertThat(passport).exists();
        verifyNoInteractions(interaction);
    }

    @Test
    void loeschtPassportDateiDesZugangs() throws Exception {
        FinTsBankConnector connector = connector("");
        Path passport = connector.passportPath("12345678", "kunde");
        Files.writeString(passport, "x");

        connector.deleteLocalData("12345678", "kunde");

        assertThat(passport).doesNotExist();
    }
}
