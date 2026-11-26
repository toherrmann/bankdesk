package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BookingFingerprintTest {

    private static final String IBAN = "DE40123456780000123456";
    private static final LocalDate DAY = LocalDate.of(2026, 11, 20);

    private static BookingData booking(String amount, String purpose) {
        return new BookingData(DAY, DAY, new BigDecimal(amount), "EUR", "Laden", null, purpose, null);
    }

    @Test
    void gleicheDatenErgebenGleichenFingerprint() {
        List<String> first = BookingFingerprint.compute(IBAN, List.of(booking("-3.50", "Kaffee")));
        List<String> second = BookingFingerprint.compute(IBAN, List.of(booking("-3.5", "Kaffee")));

        assertThat(first).isEqualTo(second);
        assertThat(first.getFirst()).matches("[0-9a-f]{64}");
    }

    @Test
    void leerzeichenImVerwendungszweckSpielenKeineRolle() {
        assertThat(BookingFingerprint.compute(IBAN, List.of(booking("-1.00", "Miete  November "))))
                .isEqualTo(BookingFingerprint.compute(IBAN, List.of(booking("-1.00", "Miete November"))));
    }

    @Test
    void identischeBuchungenErhaltenUnterschiedlicheFingerprints() {
        List<String> prints = BookingFingerprint.compute(IBAN, List.of(
                booking("-3.50", "Kaffee"), booking("-3.50", "Kaffee"), booking("-3.50", "Kaffee")));

        assertThat(prints).doesNotHaveDuplicates().hasSize(3);
    }

    @Test
    void reihenfolgeAndererBuchungenAendertNichts() {
        BookingData coffee = booking("-3.50", "Kaffee");
        BookingData rent = booking("-950.00", "Miete");

        List<String> a = BookingFingerprint.compute(IBAN, List.of(coffee, rent, coffee));
        List<String> b = BookingFingerprint.compute(IBAN, List.of(rent, coffee, coffee));

        assertThat(a).containsExactlyInAnyOrderElementsOf(b);
    }

    @Test
    void unterschiedlicheKontenErgebenUnterschiedlicheFingerprints() {
        assertThat(BookingFingerprint.compute(IBAN, List.of(booking("-1.00", "X"))))
                .isNotEqualTo(BookingFingerprint.compute("DE48123456780900123456", List.of(booking("-1.00", "X"))));
    }
}
