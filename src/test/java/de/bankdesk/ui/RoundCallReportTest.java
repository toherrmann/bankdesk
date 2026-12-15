package de.bankdesk.ui;

import de.bankdesk.service.SyncSummary;
import de.bankdesk.service.SyncSummary.AccountResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Zusammenfassung des Kontenrundrufs. Testdaten sind erfunden. */
class RoundCallReportTest {

    private static final AccountResult GIRO = new AccountResult(IBAN_GIRO, "Girokonto", false,
            new BigDecimal("-12.50"), "EUR", 3, 2);
    private static final AccountResult TAGESGELD = new AccountResult(IBAN_TAGESGELD, "Tagesgeld", true,
            null, "EUR", 0, 0);

    private static RoundCallReport.AccessOutcome testbank() {
        return RoundCallReport.AccessOutcome.success("Testbank",
                new SyncSummary(2, 1, 3, List.of("Saldo für Depot nicht abrufbar."), List.of(GIRO, TAGESGELD)));
    }

    @Test
    void zeigtJeKontoEineZeile() {
        RoundCallReport report = new RoundCallReport(List.of(testbank()));

        assertThat(report.rows()).containsExactly(
                new RoundCallReport.Row("Testbank", "Girokonto", new BigDecimal("-12.50"), "EUR", "3", "Abgerufen, 2 Vormerkungen", false),
                new RoundCallReport.Row("Testbank", "Tagesgeld", null, "EUR", "0", "Neues Konto, kein Saldo", false));
        assertThat(report.headline()).isEqualTo("1 von 1 Bank-Zugang abgerufen: 2 Konten, 3 neue Umsätze.");
        assertThat(report.messages()).containsExactly("„Testbank“: Saldo für Depot nicht abrufbar.");
        assertThat(report.hasProblems()).isTrue();
    }

    @Test
    void fehlerUndAbbruchAlsEigeneZeileUndMeldung() {
        RoundCallReport report = new RoundCallReport(List.of(
                testbank(),
                RoundCallReport.AccessOutcome.failed("Zweitbank", "9910 Anmeldung fehlgeschlagen"),
                RoundCallReport.AccessOutcome.cancelled("Drittbank"),
                RoundCallReport.AccessOutcome.failed("Viertbank", null)));

        assertThat(report.rows()).filteredOn(RoundCallReport.Row::problem)
                .extracting(RoundCallReport.Row::access, RoundCallReport.Row::result)
                .containsExactly(
                        tuple("Zweitbank", "Fehlgeschlagen"),
                        tuple("Drittbank", "Abgebrochen"),
                        tuple("Viertbank", "Fehlgeschlagen"));
        assertThat(report.messages()).containsExactly(
                "„Testbank“: Saldo für Depot nicht abrufbar.",
                "„Zweitbank“: fehlgeschlagen – 9910 Anmeldung fehlgeschlagen",
                "„Drittbank“: abgebrochen",
                "„Viertbank“: fehlgeschlagen – Unbekannter Fehler.");
        assertThat(report.headline()).isEqualTo("1 von 4 Bank-Zugängen abgerufen: 2 Konten, 3 neue Umsätze.");
    }

    @Test
    void zugangOhneKontenUndOhneHinweise() {
        RoundCallReport report = new RoundCallReport(List.of(
                RoundCallReport.AccessOutcome.success("Testbank", new SyncSummary(0, 0, 0, List.of()))));

        assertThat(report.rows()).extracting(RoundCallReport.Row::result).containsExactly("Keine Konten");
        assertThat(report.messages()).isEmpty();
        assertThat(report.hasProblems()).isFalse();
        assertThat(report.headline()).isEqualTo("1 von 1 Bank-Zugang abgerufen: 0 Konten, 0 neue Umsätze.");
    }

    @Test
    void ohneUmsatzabrufBleibtNeueUmsaetzeLeer() {
        AccountResult balanceOnly = new AccountResult(IBAN_GIRO, "Girokonto", false, BigDecimal.TEN, "EUR", null, 0);
        RoundCallReport report = new RoundCallReport(List.of(RoundCallReport.AccessOutcome.success("Testbank",
                new SyncSummary(1, 0, 0, List.of(), List.of(balanceOnly)))));

        assertThat(report.rows().getFirst().newBookings()).isNull();
        assertThat(report.headline()).contains("1 Konto, 0 neue Umsätze.");
    }

    @Test
    void depotZeigtWertpapierumsaetze() {
        AccountResult depot = new AccountResult("0123456789", "Depot", false, new BigDecimal("1500.00"), "EUR", 3, 0,
                true);
        RoundCallReport report = new RoundCallReport(List.of(RoundCallReport.AccessOutcome.success("Testbank",
                new SyncSummary(1, 0, 3, List.of(), List.of(depot)))));

        assertThat(report.rows().getFirst().result()).isEqualTo("Abgerufen, Depot, 3 Wertpapierumsätze");
    }
}
