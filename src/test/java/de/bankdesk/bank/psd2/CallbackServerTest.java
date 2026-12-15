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

    private static final java.net.InetAddress IPV4 = loopback("127.0.0.1");
    private static final java.net.InetAddress IPV6 = loopback("::1");

    private static java.net.InetAddress loopback(String address) {
        try {
            return java.net.InetAddress.getByName(address);
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean freeOnIpv4(int port) {
        try (ServerSocket probe = new ServerSocket(port, 1, IPV4)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Ein Socket auf ::1 (Port vom System gewählt), dessen Port auf 127.0.0.1 frei ist. {@code listening}: mit
     * listen(), sonst nur gebunden. Gebunden wird direkt, ohne den Port vorher freizugeben.
     */
    private static java.io.Closeable holdOnIpv6(boolean listening) throws IOException {
        for (int attempt = 0; attempt < 20; attempt++) {
            java.io.Closeable socket;
            int port;
            if (listening) {
                ServerSocket server = new ServerSocket(0, 1, IPV6);
                socket = server;
                port = server.getLocalPort();
            } else {
                java.net.Socket bound = new java.net.Socket();
                bound.bind(new java.net.InetSocketAddress(IPV6, 0));
                socket = bound;
                port = bound.getLocalPort();
            }
            if (freeOnIpv4(port)) {
                return socket;
            }
            socket.close();
        }
        throw new IOException("Kein Port gefunden, der auf 127.0.0.1 frei ist.");
    }

    private static int portOf(java.io.Closeable socket) {
        return socket instanceof ServerSocket server ? server.getLocalPort()
                : ((java.net.Socket) socket).getLocalPort();
    }

    @Test
    void belegterIpv6PortVerhindertDenStart() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(CallbackServer.canBind(IPV6), "Kein IPv6-Loopback.");
        try (java.io.Closeable busy = holdOnIpv6(true)) {
            int port = portOf(busy);
            URI redirect = URI.create("https://localhost:" + port + "/cb");

            assertThatThrownBy(() -> CallbackServer.start(redirect, new AuthorizationWait("s")))
                    .isInstanceOf(PortInUseException.class)
                    .hasMessageContaining("::1");
            assertThat(freeOnIpv4(port)).as("IPv4-Server wieder freigegeben").isTrue();
        }
    }

    @Test
    void nurGebundenerIpv6PortGiltAuchAlsBelegt() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(CallbackServer.canBind(IPV6), "Kein IPv6-Loopback.");
        try (java.io.Closeable bound = holdOnIpv6(false)) {
            URI redirect = URI.create("https://localhost:" + portOf(bound) + "/cb");

            assertThatThrownBy(() -> CallbackServer.start(redirect, new AuthorizationWait("s")))
                    .isInstanceOf(PortInUseException.class);
        }
    }

    @Test
    void portUnter1024WirdNichtGebunden() {
        URI redirect = URI.create("https://localhost/cb"); // ohne Port: 443

        assertThatThrownBy(() -> CallbackServer.start(redirect, new AuthorizationWait("s")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1024");
        assertThat(CallbackServer.usablePort(URI.create("https://localhost:99999/cb"))).isFalse();
        assertThat(CallbackServer.usablePort(URI.create("https://localhost:8765/cb"))).isTrue();
    }

    @Test
    void ohneStateGehoertKeineRueckleitungZurFreigabe() {
        AuthorizationWait wait = new AuthorizationWait();
        assertThat(wait.check("code=c&state=s")).isInstanceOf(AuthorizationWait.Outcome.NoMatch.class);

        wait.expect("s");
        assertThat(wait.check("code=c&state=s")).isInstanceOf(AuthorizationWait.Outcome.Code.class);
    }
}
