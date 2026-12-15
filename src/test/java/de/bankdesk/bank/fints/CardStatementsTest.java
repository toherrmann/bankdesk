package de.bankdesk.bank.fints;

import de.bankdesk.bank.SyncResult.BookingData;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class CardStatementsTest {

    // Erfundene Daten im Aufbau von HIKKU v1 (Schlüssel wie in CardStatementResult)
    private static Properties segment() {
        Properties p = new Properties();
        p.setProperty("cardnumber", "5400000000001234");
        p.setProperty("balance.CreditDebit", "D");
        p.setProperty("balance.value", "1.234,56");
        p.setProperty("balance.curr", "EUR");
        p.setProperty("balance.date", "2026-12-15");
        p.setProperty("balance.time", "08:30:00");
        entry(p, "transactions", "20261210", "20261211", "D", "64,50", "Hotel am Markt", "Berlin");
        entry(p, "transactions_2", "", "20261212", "C", "350,00", "Ausgleich", null);
        entry(p, "transactions_3", "", "20261214", "D", "12,00", "Vorgemerkt Tankstelle", null);
        return p;
    }

    private static void entry(Properties p, String prefix, String bookingDate, String receiptDate, String creditDebit,
                              String value, String text1, String text2) {
        p.setProperty(prefix + ".cardnumber", "5400000000001234");
        p.setProperty(prefix + ".receiptdate", receiptDate);
        p.setProperty(prefix + ".bookingdate", bookingDate);
        p.setProperty(prefix + ".value", value);
        p.setProperty(prefix + ".currency", "EUR");
        p.setProperty(prefix + ".creditdebit", creditDebit);
        p.setProperty(prefix + ".text1", text1);
        if (text2 != null) {
            p.setProperty(prefix + ".text2", text2);
        }
        p.setProperty(prefix + ".merchant", "Händler");
        p.setProperty(prefix + ".reference", "REF-" + prefix);
    }

    @Test
    void liestSaldoUmsaetzeUndVormerkungen() {
        CardStatements.Statement statement = CardStatements.read(List.of(segment()), "EUR");

        assertThat(statement.balance().amount()).isEqualByComparingTo("-1234.56");
        assertThat(statement.balance().timestamp()).isEqualTo(LocalDateTime.of(2026, 12, 15, 8, 30));
        assertThat(statement.skipped()).isZero();

        assertThat(statement.booked()).hasSize(2);
        BookingData hotel = statement.booked().getFirst();
        assertThat(hotel.bookingDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(hotel.valueDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(hotel.amount()).isEqualByComparingTo("-64.50");
        assertThat(hotel.purpose()).isEqualTo("Hotel am Markt Berlin");
        assertThat(hotel.purposeLines()).containsExactly("Hotel am Markt", "Berlin");
        assertThat(hotel.counterpartyName()).isEqualTo("Händler");
        assertThat(hotel.bankReference()).isEqualTo("REF-transactions");

        // ohne Buchungsdatum gilt das Belegdatum
        BookingData credit = statement.booked().get(1);
        assertThat(credit.bookingDate()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(credit.amount()).isEqualByComparingTo("350.00");

        assertThat(statement.pending()).singleElement()
                .satisfies(p -> assertThat(p.amount()).isEqualByComparingTo("-12.00"));
    }

    @Test
    void mehrereSegmenteBeimBlaetternUndUnvollstaendigeUmsaetze() {
        Properties second = new Properties();
        entry(second, "transactions", "20261201", "", "D", "", "ohne Betrag", null);
        entry(second, "transactions_2", "20261202", "", "D", "5,00", "Kiosk", null);

        CardStatements.Statement statement = CardStatements.read(List.of(segment(), second), "EUR");

        assertThat(statement.booked()).hasSize(3);
        assertThat(statement.skipped()).isEqualTo(1);
        assertThat(statement.balance().amount()).isEqualByComparingTo("-1234.56");
    }

    @Test
    void betraegeUndDaten() {
        assertThat(CardStatements.amount("1.234,56", "D")).isEqualByComparingTo("-1234.56");
        assertThat(CardStatements.amount("12.5", "C")).isEqualByComparingTo("12.5");
        assertThat(CardStatements.amount("-3,00", "C")).isEqualByComparingTo("3.00");
        assertThat(CardStatements.amount("", "D")).isNull();
        assertThat(CardStatements.amount("abc", "D")).isNull();
        assertThat(CardStatements.date("20261231")).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(CardStatements.date("2026-12-31")).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(CardStatements.date("31.12.")).isNull();
    }
}
