package de.bankdesk;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Erzeugt Testobjekte. Alle Daten sind erfunden, keine echten Konten. */
public final class TestData {

    public static final String BLZ = "12345678";
    public static final String IBAN_GIRO = "DE40123456780000123456";
    public static final String IBAN_TAGESGELD = "DE48123456780900123456";

    private TestData() {
    }

    public static BankAccess access(String name) {
        BankAccess access = new BankAccess();
        access.setName(name);
        access.setBankCode(BLZ);
        access.setUserId("testuser");
        access.setFintsUrl("https://fints.example.invalid/fints");
        return access;
    }

    public static Account account(BankAccess access, String iban, String name) {
        Account account = new Account();
        account.setBankAccess(access);
        account.setIban(iban);
        account.setName(name);
        account.setCurrency("EUR");
        return account;
    }

    public static BookingEntry booking(Account account, LocalDate date, String amount, String fingerprint) {
        BookingEntry booking = new BookingEntry();
        booking.setAccount(account);
        booking.setBookingDate(date);
        booking.setValueDate(date);
        booking.setAmount(new BigDecimal(amount));
        booking.setCurrency("EUR");
        booking.setCounterparty("Testladen");
        booking.setPurpose("Testkauf");
        booking.setFingerprint(fingerprint);
        return booking;
    }
}
