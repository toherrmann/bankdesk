package de.bankdesk.ui;

import de.bankdesk.service.AccessFetchOutcome;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.StatementsFetchOutcome;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class FetchAllReportTest {

    private static AccountView account(long id, String name) {
        return new AccountView(id, 1L, "Commerzbank", name, "Giro", "DE40123456780000123456", null, "EUR", null,
                BigDecimal.ZERO, null, null, null, null, Set.of());
    }

    private static FetchAllReport report(List<FetchAllReport.AccessStep<StatementsFetchOutcome>> steps) {
        return FetchAllReport.of(steps, BankActions::describe, StatementsFetchOutcome::warnings,
                outcomes -> outcomes.stream().mapToInt(StatementsFetchOutcome::added).sum() + " neu.");
    }

    @Test
    void alleKontenErfolgreich() {
        var outcome = new AccessFetchOutcome<>(List.of(
                new AccessFetchOutcome.AccountResult<>(account(1, "Giro"),
                        new StatementsFetchOutcome(2, 0, 2, List.of(), null), null),
                new AccessFetchOutcome.AccountResult<>(account(2, "Geschäft"),
                        new StatementsFetchOutcome(1, 0, 1, List.of(), null), null)), null);

        FetchAllReport report = report(List.of(
                new FetchAllReport.AccessStep<>("Commerzbank", BankActions.Result.SUCCESS, null, outcome)));

        assertThat(report.errors()).isFalse();
        assertThat(report.warnings()).isFalse();
        assertThat(report.text()).startsWith("2 Konten abgerufen. 3 neu.")
                .contains("Commerzbank\n  • Giro: 2 neue Kontoauszüge archiviert. 2 Empfangsquittungen gesendet.")
                .contains("  • Geschäft: 1 neuer Kontoauszug archiviert.");
    }

    @Test
    void fehlerVonKontoUndZugangWerdenGemeldet() {
        var outcome = new AccessFetchOutcome<StatementsFetchOutcome>(List.of(
                new AccessFetchOutcome.AccountResult<>(account(1, "Giro"), null, "Bank meldet 9010")), null);

        FetchAllReport report = report(List.of(
                new FetchAllReport.AccessStep<>("Commerzbank", BankActions.Result.SUCCESS, null, outcome),
                new FetchAllReport.AccessStep<>("DKB", BankActions.Result.FAILED, "Verbindung fehlgeschlagen", null),
                new FetchAllReport.AccessStep<>("Sparkasse", BankActions.Result.CANCELLED, null, null)));

        assertThat(report.errors()).isTrue();
        assertThat(report.text()).contains("Giro: Fehler – Bank meldet 9010")
                .contains("DKB: Fehler – Verbindung fehlgeschlagen")
                .contains("Sparkasse: abgebrochen.");
    }

    @Test
    void hinweiseDerBank() {
        var outcome = new AccessFetchOutcome<>(List.of(new AccessFetchOutcome.AccountResult<>(account(1, "Giro"),
                new StatementsFetchOutcome(0, 0, 0, List.of("Kontoauszüge: 3010 Keine Einträge"), null), null)),
                "PIN konnte nicht gespeichert werden.");

        FetchAllReport report = report(List.of(
                new FetchAllReport.AccessStep<>("Commerzbank", BankActions.Result.SUCCESS, null, outcome)));

        assertThat(report.errors()).isFalse();
        assertThat(report.warnings()).isTrue();
        assertThat(report.text()).contains("3010 Keine Einträge").contains("PIN konnte nicht gespeichert werden.");
    }
}
