package de.bankdesk.bank.mock;

import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.psd2.ConsentRequiredException;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.bank.psd2.Psd2Credentials;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * PSD2 ohne Enable Banking (Testmodus): deterministische Testdaten. Die „Mock-PSD2-Bank“ mit einem Geschäftskonto
 * und „Mock-PayPal“ (wie bei Enable Banking unter Deutschland) mit einem Konto ohne IBAN (Kennung {@link #PAYPAL_ID}). Die Freigabe
 * gelingt sofort; als Session gilt {@link #SESSION_ID} bzw. {@link #PAYPAL_SESSION_ID}, jede andere ist abgelaufen.
 */
@Component
@Profile("!fints")
public class MockPsd2Connector implements Psd2Connector {

    public static final String SESSION_ID = "mock-session";
    public static final String IBAN = "DE89370400440532013000";
    public static final String PAYPAL = "Mock-PayPal";
    public static final String PAYPAL_SESSION_ID = "mock-paypal-session";
    public static final String PAYPAL_ID = "mock-paypal@example.org";

    private static final int HISTORY_DAYS = 400;

    private final Clock clock;

    public MockPsd2Connector(Clock clock) {
        this.clock = clock;
    }

    @Override
    public List<Aspsp> aspsps(Psd2Credentials credentials, String country) {
        return List.of(new Aspsp("Mock-PSD2-Bank", country, Duration.ofDays(180), Set.of("personal", "business")),
                new Aspsp(PAYPAL, country, Duration.ofDays(180), Set.of("personal")));
    }

    @Override
    public boolean needsBrowser() {
        return false;
    }

    @Override
    public Authorization startAuthorization(Psd2Credentials credentials, Aspsp aspsp, String redirectUrl,
                                            Instant validUntil, String psuType) {
        // Gleich die Rückleitung mit Code: die Freigabe gelingt ohne Browser.
        String separator = URI.create(redirectUrl).getRawQuery() == null ? "?" : "&";
        String code = PAYPAL.equals(aspsp.name()) ? "mock-paypal-code" : "mock-code";
        return new Authorization(URI.create(redirectUrl + separator + "code=" + code + "&state=mock-state"),
                "mock-state");
    }

    @Override
    public Session createSession(Psd2Credentials credentials, String code) {
        return new Session("mock-paypal-code".equals(code) ? PAYPAL_SESSION_ID : SESSION_ID,
                LocalDateTime.now(clock).plusDays(90));
    }

    @Override
    public SyncResult synchronize(Psd2Credentials credentials, String sessionId, SyncRequest request) {
        if (PAYPAL_SESSION_ID.equals(sessionId)) {
            return new SyncResult(List.of(payPal(request)), List.of(), null);
        }
        if (!SESSION_ID.equals(sessionId)) {
            throw new ConsentRequiredException("Mock-PSD2: Die Freigabe ist abgelaufen.");
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate since = request.sinceFor(IBAN) != null ? request.sinceFor(IBAN) : today.minusDays(HISTORY_DAYS);
        AccountData account = new AccountData(IBAN, null, "Geschäftskonto", "Business Giro", "EUR",
                "Mustermann GmbH",
                request.balances()
                        ? new BalanceData(new BigDecimal("5432.10"), "EUR", LocalDateTime.now(clock)) : null,
                request.bookings() ? bookings(since, today) : null,
                request.bookings() ? List.of(new BookingData(today, null, new BigDecimal("-19.99"), "EUR",
                        "Bürobedarf Muster", null, "Kartenzahlung", null)) : null,
                Set.of());
        return new SyncResult(List.of(account), List.of(), null);
    }

    @Override
    public void deleteSession(Psd2Credentials credentials, String sessionId) {
        // nichts zu tun
    }

    /**
     * PayPal-Konto ohne IBAN: freitags ein Einkauf, am 15. eine Erstattung, am 1. ein Abo in US-Dollar (PayPal
     * führt Umsätze in Fremdwährung im selben Konto); wie bei PayPal ohne Verwendungszweck, aber mit E-Mail-Adresse der
     * Gegenpartei; nur Tage vor heute.
     */
    private AccountData payPal(SyncRequest request) {
        LocalDate today = LocalDate.now(clock);
        LocalDate since = request.sinceFor(PAYPAL_ID) != null ? request.sinceFor(PAYPAL_ID)
                : today.minusDays(HISTORY_DAYS);
        List<BookingData> booked = new ArrayList<>();
        for (LocalDate day = since; day.isBefore(today); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == java.time.DayOfWeek.FRIDAY) {
                booked.add(new BookingData(day, day, new BigDecimal("-24.90"), "EUR", "Musterversand",
                        null, null, null, null, null, "shop@musterversand.example"));
            }
            if (day.getDayOfMonth() == 15) {
                booked.add(new BookingData(day, day, new BigDecimal("12.50"), "EUR", "Erika Beispiel",
                        null, null, null, null, null, "erika.beispiel@example.org"));
            }
            if (day.getDayOfMonth() == 1) {
                // Name in fremder Schrift wie bei manchen Händlern; erkennbar nur an der E-Mail-Adresse
                booked.add(new BookingData(day, day, new BigDecimal("-9.99"), "USD", "示例商店",
                        null, null, null, null, null, "billing@musterdienst.example"));
            }
        }
        return new AccountData(null, null, "PayPal", "PayPal-Konto", "EUR", "Erika Mustermann",
                request.balances()
                        ? new BalanceData(new BigDecimal("87.35"), "EUR", LocalDateTime.now(clock)) : null,
                request.bookings() ? booked : null,
                request.bookings() ? List.of() : null,
                Set.of(), PAYPAL_ID);
    }

    /** Montags ein Zahlungseingang, am 1. des Monats die Miete; nur Tage vor heute (gebucht). */
    private static List<BookingData> bookings(LocalDate since, LocalDate today) {
        List<BookingData> result = new ArrayList<>();
        for (LocalDate day = since; day.isBefore(today); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == java.time.DayOfWeek.MONDAY) {
                result.add(new BookingData(day, day, new BigDecimal("1190.00"), "EUR", "Kunde AG",
                        "DE40123456780000123456", "Rechnung " + day.getDayOfYear() + "/" + day.getYear(), null));
            }
            if (day.getDayOfMonth() == 1) {
                result.add(new BookingData(day, day, new BigDecimal("-850.00"), "EUR", "Vermieter GmbH",
                        "DE02120300000000202051", "Büromiete " + day.getMonthValue() + "/" + day.getYear(), null));
            }
        }
        return result;
    }
}
