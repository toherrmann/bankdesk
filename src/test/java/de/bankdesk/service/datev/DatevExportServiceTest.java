package de.bankdesk.service.datev;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.service.BookingFilter;
import de.bankdesk.service.BookingFilter.Direction;
import de.bankdesk.service.BookingQueryService;
import de.bankdesk.service.FixedClockConfig;
import de.bankdesk.service.PendingBookingService;
import de.bankdesk.service.ValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Erfundene Umsätze; heute ist {@link FixedClockConfig#TODAY} (26.11.2026). */
@DataJpaTest
@Import({DatevExportService.class, BookingQueryService.class, PendingBookingService.class, FixedClockConfig.class})
class DatevExportServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = LocalDate.of(2026, 10, 31);

    @Autowired private TestEntityManager em;
    @Autowired private DatevExportService service;

    @TempDir Path dir;

    private Account giro;

    @BeforeEach
    void setUp() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        ChartOfAccounts skr04 = em.persist(new ChartOfAccounts("SKR04"));
        giro = TestData.account(access, IBAN_GIRO, "Giro");
        giro.setChartOfAccounts(skr04);
        em.persist(giro);
        booking(LocalDate.of(2026, 10, 2), "-950.00", "Vermieter GmbH", "Miete Oktober", "6310", "a");
        booking(LocalDate.of(2026, 10, 15), "2500.00", "Arbeitgeber AG", "Gehalt", "4400", "b");
        booking(LocalDate.of(2026, 9, 30), "-10.00", "Vorher", "September", "6300", "c");
        booking(LocalDate.of(2026, 11, 1), "-20.00", "Nachher", "November", null, "d");
        em.flush();
        em.clear();
    }

    private void booking(LocalDate date, String amount, String counterparty, String purpose, String ledger,
                         String fingerprint) {
        BookingEntry entry = TestData.booking(giro, date, amount, fingerprint);
        entry.setCounterparty(counterparty);
        entry.setPurpose(purpose);
        entry.setLedgerAccountNumber(ledger);
        em.persist(entry);
    }

    private DatevExportForm form(BookingFilter filter) {
        return new DatevExportForm(giro.getId(), FROM, TO, filter, "1234567", "42", "1800", dir.resolve(
                DatevExportService.FILE_NAME));
    }

    @Test
    void vorbelegungVormonatUndDateinameOhneFilter() {
        DatevExportDefaults defaults = service.defaults(giro.getId(), BookingFilter.NONE);

        assertThat(defaults.from()).isEqualTo(FROM);
        assertThat(defaults.to()).isEqualTo(TO);
        assertThat(defaults.file().getFileName().toString()).isEqualTo("EXTF_Buchungsstapel.csv");
        assertThat(defaults.consultantNumber()).isNull();
    }

    @Test
    void vorbelegungZeitraumAusDemFilter() {
        BookingFilter filter = BookingFilter.NONE.withFrom(LocalDate.of(2026, 3, 1)).withTo(LocalDate.of(2026, 5, 31));

        DatevExportDefaults defaults = service.defaults(giro.getId(), filter);

        assertThat(defaults.from()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(defaults.to()).isEqualTo(LocalDate.of(2026, 5, 31));
    }

    @Test
    void nurUmsaetzeImZeitraum() {
        DatevExportPreview preview = service.prepare(form(BookingFilter.NONE));

        assertThat(preview.errors()).isEmpty();
        assertThat(preview.count()).isEqualTo(2);
        assertThat(preview.incoming()).isEqualByComparingTo("2500");
        assertThat(preview.outgoing()).isEqualByComparingTo("-950");
    }

    @Test
    void mitFilterNurDieGefiltertenUmsaetze() {
        assertThat(service.prepare(form(BookingFilter.NONE.withText("miete"))).count()).isEqualTo(1);
        assertThat(service.prepare(form(BookingFilter.NONE.withDirection(Direction.INCOMING))).count()).isEqualTo(1);
        assertThat(service.prepare(form(BookingFilter.NONE.withMinAmount(new BigDecimal("1000")))).count())
                .isEqualTo(1);
        assertThat(service.prepare(form(BookingFilter.NONE.withText("gibt es nicht"))).errors())
                .containsExactly("Im Zeitraum gibt es keine Umsätze, die den Filter erfüllen.");
    }

    @Test
    void umsaetzeOhneSachkontoSperrenDenExport() {
        DatevExportForm november = new DatevExportForm(giro.getId(), LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), null, "1234567", "42", "1800", dir.resolve("x.csv"));

        assertThat(service.prepare(november).errors())
                .containsExactly("1 Umsatz hat kein Sachkonto (frühester am 01.11.2026).");
        assertThatThrownBy(() -> service.export(november)).isInstanceOf(ValidationException.class);
        assertThat(dir.resolve("x.csv")).doesNotExist();
    }

    @Test
    void pruefregeln() {
        DatevExportForm wrong = new DatevExportForm(giro.getId(), LocalDate.of(2025, 12, 1), TO, null, "999", "0",
                "18x", dir.resolve("fehlt").resolve("x.csv"));

        assertThat(service.prepare(wrong).errors()).containsExactly(
                "Die Beraternummer muss eine Zahl von 1001 bis 9999999 sein.",
                "Die Mandantennummer muss eine Zahl von 1 bis 99999 sein.",
                "Das Sachkonto des Bankkontos muss aus 4 bis 8 Ziffern bestehen.",
                "Der Zeitraum muss in einem Wirtschaftsjahr (Kalenderjahr) liegen.",
                "Der Ordner der Exportdatei existiert nicht.");
        assertThat(service.prepare(new DatevExportForm(giro.getId(), TO, FROM, null, "1001", "1", "1800",
                dir.resolve("x.csv"))).errors()).containsExactly("Der Zeitraum beginnt nach seinem Ende.");
    }

    @Test
    void sachkontenMitAndererStellenzahlAlsDasBankkonto() {
        DatevExportForm form = new DatevExportForm(giro.getId(), FROM, TO, null, "1234567", "42", "18000",
                dir.resolve("x.csv"));

        assertThat(service.prepare(form).errors())
                .containsExactly("Sachkonten mit anderer Stellenzahl als das Bankkonto (5): 4400, 6310.");
    }

    @Test
    void schreibtDateiUndMerktDieWerteAmKonto() throws Exception {
        Path file = dir.resolve(DatevExportService.FILE_NAME);
        Files.writeString(file, "alt");

        DatevExportResult result = service.export(form(BookingFilter.NONE));
        em.flush();
        em.clear();

        assertThat(result.count()).isEqualTo(2);
        assertThat(result.file()).isEqualTo(file.toAbsolutePath());
        List<String> lines = Files.readAllLines(file, DatevBookingBatchWriter.CHARSET);
        assertThat(lines).hasSize(4);
        assertThat(lines.get(0)).startsWith("\"EXTF\";700;21;\"Buchungsstapel\";13;20261126100000000;")
                .contains(";1234567;42;20260101;4;20261001;20261031;\"BankDesk Giro\";")
                .contains(";\"EUR\";;\"\";;;04;");
        assertThat(lines.get(2)).startsWith("950,00;\"S\";\"\";;;\"\";6310;1800;\"\";0210;")
                .contains(";\"Vermieter GmbH Miete Oktober\";");
        assertThat(lines.get(3)).startsWith("2500,00;\"H\";").contains(";4400;1800;");
        assertThat(dir).isDirectoryNotContaining("glob:**.tmp");

        Account stored = em.find(Account.class, giro.getId());
        assertThat(stored.getDatevConsultantNumber()).isEqualTo("1234567");
        assertThat(stored.getDatevClientNumber()).isEqualTo("42");
        assertThat(stored.getLedgerAccountNumber()).isEqualTo("1800");
        assertThat(stored.getDatevExportDir()).isEqualTo(dir.toAbsolutePath().toString());

        DatevExportDefaults defaults = service.defaults(giro.getId(), null);
        assertThat(defaults.consultantNumber()).isEqualTo("1234567");
        assertThat(defaults.bankLedgerAccount()).isEqualTo("1800");
        assertThat(defaults.file()).isEqualTo(file.toAbsolutePath());
    }
}
