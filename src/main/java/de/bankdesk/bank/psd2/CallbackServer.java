package de.bankdesk.bank.psd2;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * Kurzlebiger HTTPS-Server nur auf Loopback ({@code 127.0.0.1} und {@code ::1}), der die Rückleitung der Bank nach der Freigabe abfängt. Port und
 * Pfad kommen aus der Redirect-URL (z. B. {@code https://localhost:8765/bankdesk/callback}). Das Zertifikat ist
 * selbstsigniert, wird bei jedem Start neu erzeugt und liegt nur im Speicher; der Browser warnt deshalb einmal.
 *
 * <p>Antworten mit falschem {@code state} werden mit 400 abgewiesen, der Server wartet weiter. Nach der ersten
 * passenden Rückleitung ist {@link AuthorizationWait#code()} erfüllt; geschlossen wird über {@link #close()}.
 */
@Slf4j
public final class CallbackServer implements AutoCloseable {

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1");
    private static final String PAGE = """
            <!DOCTYPE html><html lang="de"><head><meta charset="utf-8"><title>BankDesk</title></head>
            <body style="font-family:sans-serif;margin:3em"><h1>%s</h1><p>%s</p></body></html>""";

    private final List<HttpsServer> servers;
    private final X509Certificate certificate;

    private CallbackServer(List<HttpsServer> servers, X509Certificate certificate) {
        this.servers = servers;
        this.certificate = certificate;
    }

    /**
     * Kleinster Port für den Rückleitungs-Server. Darunter braucht das Binden unter Linux Administratorrechte, und
     * dort laufen oft andere Dienste (z. B. 443 ohne Port in der URL).
     */
    public static final int MIN_PORT = 1024;
    public static final int MAX_PORT = 65535;

    /** Hat die Redirect-URL einen ausdrücklichen Port, den der Rückleitungs-Server nutzen darf? */
    public static boolean usablePort(URI redirectUrl) {
        return redirectUrl.getPort() >= MIN_PORT && redirectUrl.getPort() <= MAX_PORT;
    }

    /** Lässt sich für diese Redirect-URL ein lokaler Server starten (https, localhost)? */
    public static boolean supports(URI redirectUrl) {
        return "https".equalsIgnoreCase(redirectUrl.getScheme()) && redirectUrl.getHost() != null
                && LOOPBACK_HOSTS.contains(redirectUrl.getHost().toLowerCase());
    }

    /**
     * Startet den Server.
     *
     * @throws PortInUseException wenn ein anderes Programm den Port auf 127.0.0.1 oder (falls vorhanden) ::1 hält
     * @throws IOException          bei anderen Fehlern
     */
    public static CallbackServer start(URI redirectUrl, AuthorizationWait wait) throws IOException {
        if (!supports(redirectUrl)) {
            throw new IllegalArgumentException("Die Redirect-URL muss mit https://localhost beginnen.");
        }
        int port = redirectUrl.getPort();
        if (!usablePort(redirectUrl)) {
            throw new IllegalArgumentException("Die Redirect-URL braucht einen Port von " + MIN_PORT + " bis "
                    + MAX_PORT + ".");
        }
        String path = redirectUrl.getPath() == null || redirectUrl.getPath().isEmpty() ? "/" : redirectUrl.getPath();
        KeyPair keyPair = keyPair();
        X509Certificate certificate = selfSigned(keyPair);

        HttpsConfigurator tls = new HttpsConfigurator(sslContext(keyPair, certificate));
        List<HttpsServer> servers = new ArrayList<>();
        // "localhost" kann im Browser auf 127.0.0.1 oder ::1 zeigen; IPv4 ist Pflicht, IPv6 wenn das System es hat.
        // Beide müssen frei sein, sonst bekäme ein anderes Programm die Rückleitung mit dem Code.
        try {
            servers.add(listen(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port, path, tls, wait));
        } catch (BindException e) {
            throw new PortInUseException(port, "127.0.0.1", e);
        }
        InetAddress ipv6 = InetAddress.getByName("::1");
        try {
            servers.add(listen(ipv6, port, path, tls, wait));
        } catch (BindException e) {
            if (canBind(ipv6)) {
                // ::1 ist nutzbar, nur dieser Port nicht: belegt (gebunden, mit oder ohne listen()) oder gesperrt
                servers.forEach(server -> server.stop(0));
                throw new PortInUseException(port, "::1", e);
            }
            log.debug("Rückleitungs-Server ohne IPv6 (::1 nicht nutzbar).");
        } catch (IOException e) {
            log.debug("Rückleitungs-Server ohne IPv6 ({}).", e.getClass().getSimpleName());
        }
        log.info("Rückleitungs-Server für die PSD2-Freigabe gestartet (Port {}).", port);
        return new CallbackServer(servers, certificate);
    }

    /**
     * Lässt sich auf dieser Adresse überhaupt ein Port binden (irgendein freier)? Unterscheidet „Port belegt“ von
     * „Adresse nicht nutzbar“, ohne Fehlertexte auszuwerten und ohne Verbindung zu einem anderen Programm.
     */
    static boolean canBind(InetAddress address) {
        try (ServerSocket probe = new ServerSocket(0, 1, address)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static HttpsServer listen(InetAddress address, int port, String path, HttpsConfigurator tls,
                                      AuthorizationWait wait) throws IOException {
        HttpsServer server = HttpsServer.create(new InetSocketAddress(address, port), 0);
        server.setHttpsConfigurator(tls);
        server.createContext(path, exchange -> handle(exchange, path, wait));
        server.start();
        return server;
    }

    /**
     * Beantwortet die Rückleitung. Die Freigabe wird erst nach dem Senden der Seite abgeschlossen: danach beendet
     * der wartende Thread den Server, und die Antwort wäre sonst womöglich abgeschnitten.
     */
    private static void handle(HttpExchange exchange, String path, AuthorizationWait wait) throws IOException {
        try (exchange) {
            if (!"GET".equals(exchange.getRequestMethod()) || !path.equals(exchange.getRequestURI().getPath())) {
                respond(exchange, 404, "Nicht gefunden", "");
                return;
            }
            if (wait.code().isDone()) {
                // z. B. Seite neu geladen
                respond(exchange, 200, "Bereits übernommen", "Bitte zu BankDesk zurückkehren.");
                return;
            }
            AuthorizationWait.Outcome outcome = wait.check(exchange.getRequestURI().getRawQuery());
            try {
                switch (outcome) {
                    case AuthorizationWait.Outcome.NoMatch n -> {
                        log.info("Rückleitung ohne passende Freigabe abgewiesen.");
                        respond(exchange, 400, "Unbekannte Freigabe",
                                "Diese Rückleitung gehört nicht zur laufenden Freigabe in BankDesk.");
                    }
                    case AuthorizationWait.Outcome.Rejected r ->
                            respond(exchange, 200, "Freigabe nicht erteilt", "Bitte zu BankDesk zurückkehren.");
                    case AuthorizationWait.Outcome.Code c -> respond(exchange, 200, "Rückleitung erhalten",
                            "BankDesk schließt die Freigabe jetzt ab. Dieses Fenster kann geschlossen werden.");
                }
            } finally {
                // Auch wenn der Browser die Verbindung vorher schließt: ein erhaltener Code geht nicht verloren.
                wait.complete(outcome);
            }
        } catch (RuntimeException e) {
            log.warn("Rückleitung nicht verarbeitet ({}).", e.getClass().getSimpleName());
        }
    }

    private static void respond(HttpExchange exchange, int status, String title, String text) throws IOException {
        byte[] body = PAGE.formatted(title, text).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /** Für Tests: dem Zertifikat vertrauen. */
    X509Certificate certificate() {
        return certificate;
    }

    @Override
    public void close() {
        // Eine Sekunde für Antworten, die noch gesendet werden.
        servers.forEach(server -> server.stop(1));
        log.info("Rückleitungs-Server beendet.");
    }

    // ---- Zertifikat ------------------------------------------------------------------------------

    private static KeyPair keyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("Schlüssel für den Rückleitungs-Server ließ sich nicht erzeugen.", e);
        }
    }

    private static X509Certificate selfSigned(KeyPair keyPair) {
        try {
            Instant now = Instant.now();
            X500Name subject = new X500Name("CN=localhost, O=BankDesk");
            JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(subject,
                    new BigInteger(64, new SecureRandom()), Date.from(now.minus(Duration.ofMinutes(5))),
                    Date.from(now.plus(Duration.ofDays(1))), subject, keyPair.getPublic());
            builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[]{
                    new GeneralName(GeneralName.dNSName, "localhost"),
                    new GeneralName(GeneralName.iPAddress, "127.0.0.1")}));
            return new JcaX509CertificateConverter().getCertificate(
                    builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate())));
        } catch (Exception e) {
            throw new IllegalStateException("Zertifikat für den Rückleitungs-Server ließ sich nicht erzeugen.", e);
        }
    }

    private static SSLContext sslContext(KeyPair keyPair, X509Certificate certificate) {
        try {
            char[] password = new char[0];
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(null, null);
            keyStore.setKeyEntry("localhost", keyPair.getPrivate(), password, new X509Certificate[]{certificate});
            KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagers.init(keyStore, password);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keyManagers.getKeyManagers(), null, null);
            return context;
        } catch (Exception e) {
            throw new IllegalStateException("TLS für den Rückleitungs-Server ließ sich nicht einrichten.", e);
        }
    }
}
