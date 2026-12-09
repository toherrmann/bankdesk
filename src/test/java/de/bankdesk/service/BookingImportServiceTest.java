package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.repo.LedgerRuleRepository;
import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.BookingImportService.BookingImportResult;
import de.bankdesk.service.BookingImportService.ImportStatus;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.LedgerRuleFilter;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.service.FixedClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

/** Testdaten sind erfunden. */
@DataJpaTest
@Import({BookingImportService.class, ImportFilterChain.class, LedgerRuleFilter.class, PurposeCleanupFilter.class, FixedClockConfig.class})
class BookingImportServiceTest {

    @Autowired private BookingImportService service;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private LedgerRuleRepository ruleRepository;

    private Account giro;

    @BeforeEach
    void setUp() {
        BankAccess access = accessRepository.save(TestData.access("Testbank"));
        giro = accountRepository.save(TestData.account(access, IBAN_GIRO, "Giro"));
    }

    private static ImportedBooking booking(int line, LocalDate date, String amount, String purpose) {
        return new ImportedBooking(line, date, date, new BigDecimal(amount), "EUR", "Testladen", null, purpose,
                "Einkauf", "4930");
    }

    private void bankBooking(LocalDate date, String fingerprint) {
        bookingRepository.save(TestData.booking(giro, date, "-1.00", fingerprint));
    }

    @Test
    void uebernimmtNurTageOhneUmsaetzeAuchLueckenUndNichtHeute() {
        LocalDate before = TODAY.minusDays(100);
        LocalDate gap = TODAY.minusDays(30);
        bankBooking(TODAY.minusDays(40), "a");
        bankBooking(TODAY.minusDays(20), "b");
        List<ImportedBooking> imported = List.of(
                booking(2, before, "-5.00", "Alt"),
                booking(3, TODAY.minusDays(40), "-5.00", "Schon da"),
                booking(4, gap, "-6.00", "Lücke"),
                booking(5, TODAY, "-7.00", "Heute"));

        assertThat(service.preview(giro.getId(), imported).statuses()).containsExactly(
                ImportStatus.NEW, ImportStatus.DAY_EXISTS, ImportStatus.NEW, ImportStatus.NOT_YET);
        BookingImportResult result = service.importBookings(giro.getId(), imported);

        assertThat(result).isEqualTo(new BookingImportResult(2, 2));
        List<BookingEntry> stored = bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(giro.getId());
        assertThat(stored).extracting(BookingEntry::getPurpose)
                .containsExactlyInAnyOrder("Testkauf", "Testkauf", "Lücke", "Alt");
        assertThat(stored).filteredOn(b -> "Alt".equals(b.getPurpose())).singleElement().satisfies(b -> {
            assertThat(b.getSource()).isEqualTo(BookingSource.IMPORT);
            assertThat(b.getCategory()).isEqualTo("Einkauf");
            assertThat(b.getLedgerAccountNumber()).isEqualTo("4930");
            assertThat(b.getFingerprint()).isNotBlank();
        });
    }

    @Test
    void erneuterImportErzeugtKeineDuplikate() {
        List<ImportedBooking> imported = List.of(booking(2, TODAY.minusDays(100), "-5.00", "A"),
                booking(3, TODAY.minusDays(99), "-6.00", "B"));
        service.importBookings(giro.getId(), imported);

        assertThat(service.preview(giro.getId(), imported).newCount()).isZero();
        assertThat(service.importBookings(giro.getId(), imported)).isEqualTo(new BookingImportResult(0, 2));
        assertThat(bookingRepository.findAll()).hasSize(2);
    }

    @Test
    void inhaltsgleicheBuchungenEinesTagesWerdenBeideGespeichert() {
        LocalDate day = TODAY.minusDays(50);

        BookingImportResult result = service.importBookings(giro.getId(),
                List.of(booking(2, day, "-2.50", "Kaffee"), booking(3, day, "-2.50", "Kaffee")));

        assertThat(result.created()).isEqualTo(2);
        assertThat(bookingRepository.findFingerprintsByAccountId(giro.getId())).hasSize(2);
    }

    @Test
    void sachkontenRegelGreiftBeimImportOhneSachkontoAusDerDatei() {
        LedgerRule rule = new LedgerRule();
        rule.setPosition(1);
        rule.setField(RuleField.PURPOSE);
        rule.setOperator(RuleOperator.CONTAINS);
        rule.setPattern("miete");
        rule.setDirection(RuleDirection.OUTGOING);
        rule.setLedgerAccountNumber("4210");
        ruleRepository.save(rule);
        LocalDate day = TODAY.minusDays(60);

        service.importBookings(giro.getId(), List.of(
                new ImportedBooking(2, day, day, new BigDecimal("-950.00"), "EUR", "Vermieter", null, "Miete Dezember",
                        null, null),
                new ImportedBooking(3, day, day, new BigDecimal("-950.00"), "EUR", "Vermieter", null, "Miete Januar",
                        null, "6310")));

        assertThat(bookingRepository.findAll())
                .extracting(BookingEntry::getPurpose, BookingEntry::getLedgerAccountNumber)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("Miete Dezember", "4210"),
                        org.assertj.core.groups.Tuple.tuple("Miete Januar", "6310"));
    }
}
