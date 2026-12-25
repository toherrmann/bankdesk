package de.bankdesk.bank.amazon;

import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.UserCancelledException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AmazonConnectorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    private static final URI SIGN_IN = URI.create("https://www.amazon.de/ap/signin?openid.return_to=x");

    /** Liefert erfundene Seiten; ohne Anmeldung landet jede Seite bei der Anmeldung. */
    private static final class FakeBrowser implements AmazonBrowser {
        boolean signedIn;
        boolean cancelLogin;
        final List<URI> opened = new ArrayList<>();
        final List<URI> logins = new ArrayList<>();

        @Override
        public AmazonPage open(URI url) {
            opened.add(url);
            return signedIn ? page(url) : new AmazonPage(SIGN_IN, "Amazon Anmelden", "E-Mail-Adresse", "");
        }

        @Override
        public AmazonPage requestLogin(URI target) {
            logins.add(target);
            if (cancelLogin) {
                throw new UserCancelledException();
            }
            signedIn = true;
            return page(target);
        }

        private static AmazonPage page(URI url) {
            return new AmazonPage(url, "Ihre Zahlungen", "24. Dezember 2026\nBestellnr. 302-1234567-7654321\n"
                    + "-23,45 €\nerika@example.org", "div.a-box\n  span.a-size-base");
        }
    }

    private static AmazonConnector connector(FakeBrowser browser, AmazonProbe probe) {
        return new AmazonConnector(browser, probe, CLOCK, Duration.ZERO);
    }

    @Test
    void anmeldungImFensterNurWennNoetig() {
        FakeBrowser browser = new FakeBrowser();
        AmazonConnector connector = connector(browser, new AmazonProbe(false, "unbenutzt"));

        SyncResult first = connector.synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(browser.logins).containsExactly(AmazonConnector.TRANSACTIONS);
        assertThat(browser.opened).containsExactly(AmazonConnector.TRANSACTIONS, AmazonConnector.orders(2026));
        assertThat(first.accounts()).singleElement().satisfies(account -> {
            assertThat(account.iban()).isNull();
            assertThat(account.accountNumber()).isEqualTo(AmazonConnector.ACCOUNT_ID);
            assertThat(account.allowedJobs()).isEmpty();
            assertThat(account.balance()).isNull();
        });

        connector.synchronize(SyncRequest.withBookings(Map.of()));
        assertThat(browser.logins).hasSize(1);
    }

    @Test
    void abbruchDerAnmeldung() {
        FakeBrowser browser = new FakeBrowser();
        browser.cancelLogin = true;
        AmazonConnector connector = connector(browser, new AmazonProbe(false, "unbenutzt"));

        assertThatThrownBy(() -> connector.synchronize(SyncRequest.withBookings(Map.of())))
                .isInstanceOf(UserCancelledException.class);
    }

    @Test
    void erkenntAnmeldungUndCaptcha() {
        assertThat(AmazonConnector.needsLogin(new AmazonPage(SIGN_IN, null, null, null))).isTrue();
        assertThat(AmazonConnector.needsLogin(new AmazonPage(
                URI.create("https://www.amazon.de/errors/validateCaptcha"), null, null, null))).isTrue();
        assertThat(AmazonConnector.needsLogin(new AmazonPage(AmazonConnector.TRANSACTIONS, null, null, null)))
                .isFalse();
    }

    @Test
    void strukturprobeOhneZiffernUndEmail(@TempDir Path dir) throws Exception {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;
        AmazonConnector connector = connector(browser, new AmazonProbe(true, dir.toString()));

        SyncResult result = connector.synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.warnings()).anyMatch(w -> w.startsWith("Strukturprobe geschrieben"));
        String probe = Files.readString(dir.resolve("transaktionen-1.txt"));
        assertThat(probe).contains("99. Dezember 9999", "Bestellnr. 999-9999999-9999999", "-99,99 €", "x@x",
                "span.a-size-base");
        assertThat(probe).doesNotContain("302-1234567", "erika@example.org", "23,45");
        assertThat(dir.resolve("bestellungen-2026.txt")).exists();
    }
}
