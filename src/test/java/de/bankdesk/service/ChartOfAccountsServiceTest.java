package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.util.List;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@DataJpaTest
@Import({ChartOfAccountsService.class, AccountService.class, BookingQueryService.class,
        PendingBookingService.class})
class ChartOfAccountsServiceTest {

    @Autowired private TestEntityManager em;
    @Autowired private ChartOfAccountsService service;
    @Autowired private AccountService accountService;
    @Autowired private BookingQueryService bookingQueryService;

    @Test
    void legtPlaeneAnUndBenenntSieUm() {
        long skr04 = service.saveChart(null, " SKR04 ");
        long skr03 = service.saveChart(null, "SKR03");

        service.saveChart(skr04, "SKR 04");
        service.saveChart(skr03, "SKR03"); // eigener Name bleibt erlaubt

        assertThat(service.charts()).extracting(ChartOfAccountsView::name).containsExactly("SKR 04", "SKR03");
    }

    @Test
    void nameIstPflichtUndEindeutigOhneGrossKlein() {
        service.saveChart(null, "SKR03");

        assertThatThrownBy(() -> service.saveChart(null, "  ")).isInstanceOf(ValidationException.class);
        ValidationException duplicate = catchThrowableOfType(ValidationException.class,
                () -> service.saveChart(null, "skr03"));
        assertThat(duplicate.errors()).containsExactly("Es gibt schon einen Kontenplan „SKR03“.");
    }

    @Test
    void pflegtSachkontenJePlan() {
        long skr03 = service.saveChart(null, "SKR03");
        long skr04 = service.saveChart(null, "SKR04");

        long miete = service.saveLedgerAccount(skr03, null, " 4210 ", " Miete ");
        service.saveLedgerAccount(skr03, null, "1200", "Bank");
        service.saveLedgerAccount(skr04, null, "4210", "Grundstücksaufwendungen");
        service.saveLedgerAccount(skr03, miete, "4210", "Miete (Raumkosten)");

        assertThat(service.ledgerAccounts(skr03))
                .extracting(LedgerAccountView::number, LedgerAccountView::name)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("1200", "Bank"),
                        org.assertj.core.groups.Tuple.tuple("4210", "Miete (Raumkosten)"));
        assertThat(service.charts()).extracting(ChartOfAccountsView::ledgerAccountCount).containsExactly(2L, 1L);
    }

    @Test
    void sachkontoWirdGeprueft() {
        long skr03 = service.saveChart(null, "SKR03");
        service.saveLedgerAccount(skr03, null, "4210", "Miete");

        ValidationException empty = catchThrowableOfType(ValidationException.class,
                () -> service.saveLedgerAccount(skr03, null, "", ""));
        assertThat(empty.errors()).containsExactly("Bitte eine Kontonummer eingeben.", "Bitte eine Bezeichnung eingeben.");
        assertThatThrownBy(() -> service.saveLedgerAccount(skr03, null, "42a", "X"))
                .isInstanceOf(ValidationException.class);
        ValidationException duplicate = catchThrowableOfType(ValidationException.class,
                () -> service.saveLedgerAccount(skr03, null, "4210", "Doppelt"));
        assertThat(duplicate.errors()).singleElement().asString().contains("4210", "Miete");
    }

    @Test
    void loeschenEntferntPlanMitSachkontenUndZuordnung() {
        long skr03 = service.saveChart(null, "SKR03");
        long ledger = service.saveLedgerAccount(skr03, null, "4210", "Miete");
        long other = service.saveChart(null, "Privat");
        long kept = service.saveLedgerAccount(other, null, "100", "Haushalt");
        Account giro = giro();
        service.assignChart(giro.getId(), skr03);
        em.flush();

        service.deleteLedgerAccount(kept);
        service.deleteChart(skr03);

        assertThat(service.charts()).extracting(ChartOfAccountsView::name).containsExactly("Privat");
        assertThat(service.ledgerAccounts(skr03)).isEmpty();
        assertThat(service.ledgerAccounts(other)).isEmpty();
        assertThat(accountService.account(giro.getId()).orElseThrow().chartOfAccountsId()).isNull();
        assertThat(ledger).isPositive();
    }

    @Test
    void sachkontoDesBankkontosMitBezeichnungAusDemKontenplan() {
        long skr04 = service.saveChart(null, "SKR04");
        service.saveLedgerAccount(skr04, null, "1800", "Bank");
        Account giro = giro();
        em.flush();

        assertThat(service.assignLedgerAccount(giro.getId(), " 1800 ")).isEqualTo("1800");
        em.flush();
        em.clear();
        AccountView withoutChart = accountService.account(giro.getId()).orElseThrow();
        assertThat(withoutChart.ledgerAccountLabel()).as("ohne Kontenplan nur die Nummer").isEqualTo("1800");

        service.assignChart(giro.getId(), skr04);
        em.flush();
        em.clear();
        assertThat(accountService.account(giro.getId()).orElseThrow().ledgerAccountLabel()).isEqualTo("1800 Bank");
        assertThat(accountService.allAccounts()).extracting(AccountView::ledgerAccountName).containsExactly("Bank");

        assertThatThrownBy(() -> service.assignLedgerAccount(giro.getId(), "18x"))
                .isInstanceOf(ValidationException.class);
        service.assignLedgerAccount(giro.getId(), " ");
        em.flush();
        em.clear();
        assertThat(accountService.account(giro.getId()).orElseThrow().ledgerAccountNumber()).isNull();
    }

    @Test
    void zuordnungLiefertBezeichnungenInDerUmsatzansicht() {
        long skr03 = service.saveChart(null, "SKR03");
        service.saveLedgerAccount(skr03, null, "4210", "Miete");
        Account giro = giro();
        BookingEntry booking = TestData.booking(giro, LocalDate.of(2026, 11, 3), "-950.00", "a");
        booking.setLedgerAccountNumber("4210");
        em.persist(booking);
        em.flush();

        assertThat(bookingQueryService.bookings(giro.getId())).extracting(BookingRow::ledgerAccountName)
                .containsOnlyNulls();

        service.assignChart(giro.getId(), skr03);
        em.flush();
        em.clear();

        AccountView view = accountService.account(giro.getId()).orElseThrow();
        assertThat(view.chartOfAccountsId()).isEqualTo(skr03);
        assertThat(view.chartOfAccountsName()).isEqualTo("SKR03");
        assertThat(bookingQueryService.bookings(giro.getId())).extracting(BookingRow::ledgerAccountName)
                .containsExactly("Miete");

        service.assignChart(giro.getId(), null);
        em.flush();
        em.clear();
        assertThat(accountService.account(giro.getId()).orElseThrow().chartOfAccountsName()).isNull();
    }

    @Test
    void importInNeuenPlan() {
        ChartImportResult result = service.importLedgerAccounts(null, " SKR03 ", List.of(
                new ChartOfAccountsCsv.Entry("1200", "Bank"), new ChartOfAccountsCsv.Entry("4210", "Miete")));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.updated()).isZero();
        assertThat(result.chartName()).isEqualTo("SKR03");
        assertThat(service.ledgerAccounts(result.chartId())).extracting(LedgerAccountView::number)
                .containsExactly("1200", "4210");
    }

    @Test
    void importInVorhandenenPlanUeberschreibtBezeichnungen() {
        long skr03 = service.saveChart(null, "SKR03");
        service.saveLedgerAccount(skr03, null, "4210", "Miete alt");
        service.saveLedgerAccount(skr03, null, "1000", "Kasse");
        service.saveLedgerAccount(skr03, null, "1200", "Bank");

        ChartImportResult result = service.importLedgerAccounts(skr03, null, List.of(
                new ChartOfAccountsCsv.Entry("4210", "Miete"), new ChartOfAccountsCsv.Entry("1200", "Bank"),
                new ChartOfAccountsCsv.Entry("4530", "Kfz-Kosten")));

        assertThat(result).isEqualTo(new ChartImportResult(skr03, "SKR03", 1, 1));
        assertThat(service.ledgerAccounts(skr03)).extracting(LedgerAccountView::number, LedgerAccountView::name)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("1000", "Kasse"),
                        org.assertj.core.groups.Tuple.tuple("1200", "Bank"),
                        org.assertj.core.groups.Tuple.tuple("4210", "Miete"),
                        org.assertj.core.groups.Tuple.tuple("4530", "Kfz-Kosten"));
    }

    @Test
    void importMitVergebenemPlannamenSpeichertNichts() {
        service.saveChart(null, "SKR03");

        assertThatThrownBy(() -> service.importLedgerAccounts(null, "skr03",
                List.of(new ChartOfAccountsCsv.Entry("1200", "Bank")))).isInstanceOf(ValidationException.class);
        assertThat(service.charts()).hasSize(1);
    }

    private Account giro() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        return em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
    }
}
