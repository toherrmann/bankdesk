package de.bankdesk.service;

import de.speedbanking.iban.IbanRegistry;
import org.junit.jupiter.api.Test;

import java.io.StringReader;

import static org.assertj.core.api.Assertions.assertThat;

/** Bankliste ohne Spring und ohne hbci4j-Initialisierung. */
class BankDirectoryTest {

    private static final String DATA = """
            # Kommentar
            12345678=Testbank|Teststadt|TESTDEFFXXX|09||https://fints.example.invalid/fints||300|
            87654321=Bank ohne FinTS|Irgendwo|NOFIDEFFXXX|09|||||
            11111111=Nur Name||||||
            """;

    private final BankDirectory directory = BankDirectory.of(new StringReader(DATA));

    @Test
    void findetBankMitFintsUrl() {
        assertThat(directory.findByBankCode("12345678")).contains(new BankDirectoryEntry(
                "12345678", "Testbank", "Teststadt", "TESTDEFFXXX", "https://fints.example.invalid/fints"));
    }

    @Test
    void ignoriertLeerzeichenInDerBlz() {
        assertThat(directory.findByBankCode(" 123 456 78 ")).isPresent();
    }

    @Test
    void leereSpaltenWerdenNull() {
        assertThat(directory.findByBankCode("87654321")).get()
                .extracting(BankDirectoryEntry::fintsUrl).isNull();
        assertThat(directory.findByBankCode("11111111")).contains(
                new BankDirectoryEntry("11111111", "Nur Name", null, null, null));
    }

    @Test
    void unbekannteOderUnvollstaendigeBlzLiefertNichts() {
        assertThat(directory.findByBankCode("99999999")).isEmpty();
        assertThat(directory.findByBankCode("1234567")).isEmpty();
        assertThat(directory.findByBankCode(null)).isEmpty();
    }

    @Test
    void ermitteltBlzAusDeutscherIban() {
        String iban = IbanRegistry.DE.builder().bankCode("12345678").accountNumber("1234567890").build().toString();

        assertThat(BankDirectory.bankCodeFromIban(iban)).contains("12345678");
        assertThat(BankDirectory.bankCodeFromIban(" " + iban.toLowerCase() + " ")).contains("12345678");
    }

    @Test
    void ungueltigeOderAuslaendischeIbanLiefertKeineBlz() {
        assertThat(BankDirectory.bankCodeFromIban("DE00123456781234567890")).isEmpty(); // falsche Prüfziffer
        assertThat(BankDirectory.bankCodeFromIban("AT611904300234573201")).isEmpty();   // gültig, aber Österreich
        assertThat(BankDirectory.bankCodeFromIban("12345678")).isEmpty();
        assertThat(BankDirectory.bankCodeFromIban(null)).isEmpty();
    }

    @Test
    void liestDieBanklisteAusHbci4j() {
        BankDirectory real = new BankDirectory();

        assertThat(real.size()).isGreaterThan(1000);
        assertThat(real.findByBankCode("50010517")).get()
                .extracting(BankDirectoryEntry::fintsUrl).asString().startsWith("https://");
    }
}
