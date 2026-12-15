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
 * PSD2 ohne Enable Banking (Testmodus): deterministische Testdaten für ein Geschäftskonto. Die Freigabe gelingt
 * sofort; als Session gilt {@link #SESSION_ID}, jede andere ist abgelaufen.
 */
@Component
@Profile("!fints")
public class MockPsd2Connector implements Psd2Connector {

    public static final String SESSION_ID = "mock-session";
    public static final String IBAN = "DE89370400440532013000";

    private static final int HISTORY_DAYS = 400;

    private final Clock clock;

    public MockPsd2Connector(Clock clock) {
        this.clock = clock;
    }

    @Override
    public List<Aspsp> aspsps(Psd2Credentials credentials, String country) {
        return List.of(new Aspsp("Mock-PSD2-Bank", country, Duration.ofDays(180)));
    }

    @Override
    public boolean needsBrowser() {
        return false;
    }

    @Override
    public Authorization startAuthorization(Psd2Credentials credentials, Aspsp aspsp, String redirectUrl,
                                            Instant validUntil) {
        // Gleich die Rückleitung mit Code: die Freigabe gelingt ohne Browser.
        String separator = URI.create(redirectUrl).getRawQuery() == null ? "?" : "&";
        return new Authorization(URI.create(redirectUrl + separator + "code=mock-code&state=mock-state"),
                "mock-state");
    }

    @Override
    public Session createSession(Psd2Credentials credentials, String code) {
        return new Session(SESSION_ID, LocalDateTime.now(clock).plusDays(90));
    }

    @Override
    public SyncResult synchronize(Psd2Credentials credentials, String sessionId, SyncRequest request) {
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
