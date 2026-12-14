package de.bankdesk.bank.psd2;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyStore;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Echte HTTPS-Anfragen an den Rückleitungs-Server auf einem freien Port (nur Loopback). */
class CallbackServerTest {

    private CallbackServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private HttpResponse<String> get(URI uri) throws Exception {
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry("localhost", server.certificate());
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        try (HttpClient client = HttpClient.newBuilder().sslContext(context).build()) {
            return client.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    void passendeRueckleitungLiefertDenCode() throws Exception {
        URI redirect = URI.create("https://localhost:" + freePort() + "/bankdesk/callback");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);

        HttpResponse<String> response = get(URI.create(redirect + "?code=c%2B1&state=st-1"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("Rückleitung erhalten").doesNotContain("c+1");
        assertThat(wait.code()).isCompletedWithValue("c+1");
    }

    @Test
    void falscherStateWirdAbgewiesenUndDerServerWartetWeiter() throws Exception {
        URI redirect = URI.create("https://localhost:" + freePort() + "/bankdesk/callback");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);

        assertThat(get(URI.create(redirect + "?code=fremd&state=anders")).statusCode()).isEqualTo(400);
        assertThat(wait.code()).isNotDone();

        assertThat(get(URI.create(redirect + "?code=c1&state=st-1")).statusCode()).isEqualTo(200);
        assertThat(wait.code()).isCompletedWithValue("c1");
    }

    @Test
    void anderePfadeGibtEsNicht() throws Exception {
        URI redirect = URI.create("https://localhost:" + freePort() + "/bankdesk/callback");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);

        URI other = URI.create("https://localhost:" + redirect.getPort() + "/bankdesk/callbackx?code=c&state=st-1");
        assertThat(get(other).statusCode()).isEqualTo(404);
        assertThat(wait.code()).isNotDone();
    }

    @Test
    void ablehnungDerBankBeendetDieFreigabeMitFehler() throws Exception {
        URI redirect = URI.create("https://localhost:" + freePort() + "/bankdesk/callback");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);

        get(URI.create(redirect + "?error=access_denied&error_description=Kunde%20sagt%20nein&state=st-1"));

        assertThatThrownBy(() -> wait.code().join()).isInstanceOf(CompletionException.class)
                .cause().hasMessageContaining("access_denied").hasMessageNotContaining("Kunde");
    }

    @Test
    void belegterPortWirdGemeldet() throws Exception {
        try (ServerSocket busy = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            URI redirect = URI.create("https://localhost:" + busy.getLocalPort() + "/cb");

            assertThatThrownBy(() -> CallbackServer.start(redirect, new AuthorizationWait("s")))
                    .isInstanceOf(PortInUseException.class)
                    .hasMessageContaining("127.0.0.1");
        }
    }

    @Test
    void nurHttpsAufLocalhost() {
        assertThat(CallbackServer.supports(URI.create("https://localhost:8765/bankdesk/callback"))).isTrue();
        assertThat(CallbackServer.supports(URI.create("https://127.0.0.1:8765/cb"))).isTrue();
        assertThat(CallbackServer.supports(URI.create("http://localhost:8765/cb"))).isFalse();
        assertThat(CallbackServer.supports(URI.create("https://example.com/cb"))).isFalse();
    }

    @Test
    void eingefuegteAdresseMussZurFreigabePassen() {
        AuthorizationWait wait = new AuthorizationWait("st-1");

        assertThat(wait.acceptPastedUrl("kein link")).isFalse();
        assertThat(wait.acceptPastedUrl("https://localhost:8765/cb?code=x&state=anders")).isFalse();
        assertThat(wait.acceptPastedUrl("https://localhost:8765/cb?state=st-1")).isFalse();
        assertThat(wait.code()).isNotDone();

        assertThat(wait.acceptPastedUrl("  https://localhost:8765/cb?code=x&state=st-1 ")).isTrue();
        assertThat(wait.code()).isCompletedWithValue("x");
        assertThat(wait.toString()).doesNotContain("st-1").doesNotContain("x]");
    }

    @Test
    void neuLadenNachDerFreigabeIstKeinFehler() throws Exception {
        URI redirect = URI.create("https://localhost:" + freePort() + "/bankdesk/callback");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);
        URI callback = URI.create(redirect + "?code=c1&state=st-1");
        get(callback);

        HttpResponse<String> reload = get(callback);

        assertThat(reload.statusCode()).isEqualTo(200);
        assertThat(reload.body()).contains("Bereits übernommen");
    }

    @Test
    void kaputteKodierungWirdAbgewiesen() throws Exception {
        URI redirect = URI.create("https://localhost:" + freePort() + "/bankdesk/callback");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);

        assertThat(get(URI.create(redirect + "?code=x&state=%25zz")).statusCode()).isEqualTo(400);
        assertThat(wait.check("code=x&state=%zz")).isInstanceOf(AuthorizationWait.Outcome.NoMatch.class);
        assertThat(wait.code()).isNotDone();
    }

    @Test
    void pluszeichenImCodeBleibtErhalten() {
        AuthorizationWait wait = new AuthorizationWait("st-1");

        assertThat(wait.accept("code=ab+c&state=st-1")).isTrue();
        assertThat(wait.code()).isCompletedWithValue("ab+c");
    }

    @Test
    void erreichbarUeberIpv4() throws Exception {
        int port = freePort();
        URI redirect = URI.create("https://localhost:" + port + "/cb");
        AuthorizationWait wait = new AuthorizationWait("st-1");
        server = CallbackServer.start(redirect, wait);

        assertThat(get(URI.create("https://127.0.0.1:" + port + "/cb?code=c&state=st-1")).statusCode())
                .isEqualTo(200);
    }

    /** Ein Port, der auf 127.0.0.1 und ::1 frei ist; belegt ihn auf ::1. {@code null} ohne IPv6-Loopback. */
    private static ServerSocket busyOnlyOnIpv6() throws IOException {
        java.net.InetAddress ipv6 = java.net.InetAddress.getByName("::1");
        if (!CallbackServer.hasLoopback(ipv6)) {
            return null;
        }
        for (int attempt = 0; attempt < 20; attempt++) {
            int port = freePort();
            ServerSocket busy;
            try {
                busy = new ServerSocket(port, 1, ipv6);
            } catch (IOException e) {
                continue;
            }
            try (ServerSocket ipv4 = new ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
                return busy; // auch auf IPv4 frei
            } catch (IOException e) {
                busy.close();
            }
        }
        throw new IOException("Kein Port gefunden, der auf beiden Adressen frei ist.");
    }

    @Test
    void belegterIpv6PortVerhindertDenStart() throws Exception {
        ServerSocket busy = busyOnlyOnIpv6();
        org.junit.jupiter.api.Assumptions.assumeTrue(busy != null, "Kein IPv6-Loopback auf diesem System.");
        try (busy) {
            int port = busy.getLocalPort();
            URI redirect = URI.create("https://localhost:" + port + "/cb");

            assertThatThrownBy(() -> CallbackServer.start(redirect, new AuthorizationWait("s")))
                    .isInstanceOf(PortInUseException.class)
                    .hasMessageContaining("::1");
            // Der IPv4-Server ist wieder freigegeben
            new ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1")).close();
        }
    }

    @Test
    void nurGebundenerIpv6PortGiltAuchAlsBelegt() throws Exception {
        java.net.InetAddress ipv6 = java.net.InetAddress.getByName("::1");
        org.junit.jupiter.api.Assumptions.assumeTrue(CallbackServer.hasLoopback(ipv6),
                "Kein IPv6-Loopback auf diesem System.");
        ServerSocket listening = busyOnlyOnIpv6();
        int port = listening.getLocalPort();
        listening.close();
        // gebunden, aber ohne listen(): ein Verbindungsversuch würde abgewiesen
        try (java.net.Socket bound = new java.net.Socket()) {
            bound.bind(new java.net.InetSocketAddress(ipv6, port));
            URI redirect = URI.create("https://localhost:" + port + "/cb");

            assertThatThrownBy(() -> CallbackServer.start(redirect, new AuthorizationWait("s")))
                    .isInstanceOf(PortInUseException.class);
        }
    }
}
