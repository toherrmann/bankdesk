package de.bankdesk.bank.psd2;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@link Psd2Connector} für Enable Banking (REST, JWT mit RS256, signiert mit dem privaten Schlüssel der
 * Application). Hervorgegangen aus dem Prototyp {@code EnableBankingClient}.
 *
 * <p>Nie geloggt werden Schlüssel, JWT, Session-ID, Code, {@code state} und Antwortinhalte (Kontodaten), nur
 * Statuscodes und Fehlercodes der API.
 */
@Slf4j
@Component
@Profile("fints")
public class EnableBankingConnector implements Psd2Connector {

    static final String API = "https://api.enablebanking.com";

    /**
     * Saldoarten in der Reihenfolge, in der sie als Kontostand genommen werden: gebuchter Tagesendsaldo, gebuchter
     * Saldo untertags, erwarteter, verfügbarer. UNGEPRÜFT: welche Arten die ING liefert.
     */
    static final List<String> BALANCE_TYPES = List.of("CLBD", "ITBD", "XPCD", "ITAV");

    /**
     * Startdatum, wenn alle Umsätze geholt werden sollen. UNGEPRÜFT: wie weit die ING per PSD2 zurück liefert;
     * PSD2 schreibt ohne starke Authentifizierung nur 90 Tage vor, viele Banken liefern mehr.
     */
    static final Period FULL_HISTORY = Period.ofYears(2);

    private final HttpSender http;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    public EnableBankingConnector(Clock clock) {
        this(HttpSender.of(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build()), clock);
    }

    EnableBankingConnector(HttpSender http, Clock clock) {
        this.http = http;
        this.clock = clock;
    }

    // ---- Psd2Connector ---------------------------------------------------------------------------

    @Override
    public List<Aspsp> aspsps(Psd2Credentials credentials, String country) {
        JsonNode response = get(credentials, "/aspsps?country=" + encode(country));
        List<Aspsp> result = new ArrayList<>();
        for (JsonNode aspsp : response.path("aspsps")) {
            JsonNode validity = aspsp.path("maximum_consent_validity");
            result.add(new Aspsp(aspsp.path("name").asString(), aspsp.path("country").asString(),
                    validity.isNumber() ? Duration.ofSeconds(validity.asLong()) : null));
        }
        return result;
    }

    @Override
    public Authorization startAuthorization(Psd2Credentials credentials, Aspsp aspsp, String redirectUrl,
                                            Instant validUntil) {
        String state = UUID.randomUUID().toString();
        ObjectNode body = json.createObjectNode();
        body.putObject("access").put("valid_until", validUntil.truncatedTo(ChronoUnit.SECONDS).toString());
        body.putObject("aspsp").put("name", aspsp.name()).put("country", aspsp.country());
        body.put("state", state);
        body.put("redirect_url", redirectUrl);
        // UNGEPRÜFT: "business" für das ING-Geschäftskonto (so im Prototyp getestet); Privatkonten bräuchten "personal".
        body.put("psu_type", "business");
        JsonNode response = post(credentials, "/auth", body);
        return new Authorization(URI.create(response.path("url").asString()), state);
    }

    @Override
    public Session createSession(Psd2Credentials credentials, String code) {
        JsonNode response = post(credentials, "/sessions", json.createObjectNode().put("code", code));
        log.info("PSD2-Freigabe erteilt ({} Konten).", response.path("accounts").size());
        return new Session(response.path("session_id").asString(),
                timestamp(response.path("access").path("valid_until")));
    }

    @Override
    public SyncResult synchronize(Psd2Credentials credentials, String sessionId, SyncRequest request) {
        JsonNode session = getSession(credentials, sessionId);
        List<AccountData> accounts = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (JsonNode uidNode : session.path("accounts")) {
            String uid = uidNode.asString();
            accounts.add(account(credentials, uid, request, warnings));
        }
        return new SyncResult(accounts, warnings, null);
    }

    @Override
    public void deleteSession(Psd2Credentials credentials, String sessionId) {
        try {
            send(request(credentials, "/sessions/" + encode(sessionId)).DELETE().build());
        } catch (RuntimeException e) {
            log.warn("PSD2-Session ließ sich nicht beenden ({}).", e.getMessage());
        }
    }

    // ---- Abruf -----------------------------------------------------------------------------------

    /** UNGEPRÜFT: Status-Werte der Session laut API-Doku ("AUTHORIZED" = nutzbar). */
    private JsonNode getSession(Psd2Credentials credentials, String sessionId) {
        JsonNode session;
        try {
            session = get(credentials, "/sessions/" + encode(sessionId));
        } catch (ApiException e) {
            if (e.status == 401 || e.status == 403 || e.status == 404 || e.isSessionError()) {
                throw new ConsentRequiredException("Die Freigabe für die Bank ist abgelaufen oder ungültig.");
            }
            throw e;
        }
        String status = session.path("status").asString();
        if (!"AUTHORIZED".equals(status)) {
            log.info("PSD2-Session nicht nutzbar (Status {}).", status);
            throw new ConsentRequiredException("Die Freigabe für die Bank ist abgelaufen oder ungültig.");
        }
        return session;
    }

    private AccountData account(Psd2Credentials credentials, String uid, SyncRequest request, List<String> warnings) {
        String path = "/accounts/" + encode(uid);
        JsonNode details = get(credentials, path + "/details");
        String iban = details.path("account_id").path("iban").asString(null);
        String currency = details.path("currency").asString(null);
        // UNGEPRÜFT: "name" ist laut API der Kontoinhaber, "details" die Kontobezeichnung, "product" das Produkt.
        String product = details.path("product").asString(null);
        String name = details.path("details").asString(product);
        String owner = details.path("name").asString(null);
        String label = iban == null ? "Konto" : iban;

        BalanceData balance = null;
        if (request.balances()) {
            try {
                balance = balance(get(credentials, path + "/balances"));
            } catch (ApiException e) {
                warnings.add("Saldo für " + label + " konnte nicht abgerufen werden (" + e.getMessage() + ").");
            }
        }
        List<BookingData> booked = null;
        List<BookingData> pending = null;
        if (request.bookings()) {
            try {
                List<JsonNode> transactions = transactions(credentials, path, request.sinceFor(iban));
                booked = new ArrayList<>();
                pending = new ArrayList<>();
                for (JsonNode transaction : transactions) {
                    String status = transaction.path("status").asString("BOOK");
                    if ("BOOK".equals(status)) {
                        booked.add(booking(transaction));
                    } else if ("PDNG".equals(status)) {
                        pending.add(booking(transaction));
                    }
                }
            } catch (ApiException e) {
                warnings.add("Umsätze für " + label + " konnten nicht abgerufen werden (" + e.getMessage() + ").");
            }
        }
        // Per PSD2 (Enable Banking, nur Abruf) ist kein Auftrag freigeschaltet; Überweisen wird ausgeblendet.
        return new AccountData(iban, null, name, product, currency, owner, balance, booked, pending, Set.of());
    }

    private List<JsonNode> transactions(Psd2Credentials credentials, String accountPath, LocalDate since) {
        LocalDate from = since != null ? since : LocalDate.now(clock).minus(FULL_HISTORY);
        List<JsonNode> all = new ArrayList<>();
        String continuation = null;
        do {
            String path = accountPath + "/transactions?date_from=" + from;
            if (continuation != null) {
                path += "&continuation_key=" + encode(continuation);
            }
            JsonNode response = get(credentials, path);
            response.path("transactions").forEach(all::add);
            String key = response.path("continuation_key").asString(null);
            continuation = key == null || key.isEmpty() ? null : key;
        } while (continuation != null);
        return all;
    }

    static BalanceData balance(JsonNode response) {
        Map<String, JsonNode> byType = new java.util.HashMap<>();
        for (JsonNode balance : response.path("balances")) {
            byType.putIfAbsent(balance.path("balance_type").asString(), balance);
        }
        JsonNode chosen = BALANCE_TYPES.stream().map(byType::get).filter(java.util.Objects::nonNull).findFirst()
                .orElse(response.path("balances").isEmpty() ? null : response.path("balances").get(0));
        if (chosen == null) {
            return null;
        }
        JsonNode amount = chosen.path("balance_amount");
        LocalDateTime timestamp = timestamp(chosen.path("last_change_date_time"));
        if (timestamp == null && chosen.path("reference_date").isString()) {
            timestamp = LocalDate.parse(chosen.path("reference_date").asString()).atStartOfDay();
        }
        return new BalanceData(new BigDecimal(amount.path("amount").asString()), amount.path("currency").asString(null),
                timestamp);
    }

    /**
     * Ein Umsatz. UNGEPRÜFT gegen die ING: Vorzeichen über {@code credit_debit_indicator} (Beträge kommen ohne
     * Vorzeichen), Gegenpartei bei Ausgängen der Empfänger ({@code creditor}), sonst der Auftraggeber
     * ({@code debtor}); {@code entry_reference} als Bankreferenz.
     */
    static BookingData booking(JsonNode transaction) {
        boolean debit = "DBIT".equals(transaction.path("credit_debit_indicator").asString());
        JsonNode amountNode = transaction.path("transaction_amount");
        BigDecimal amount = new BigDecimal(amountNode.path("amount").asString()).abs();
        JsonNode party = transaction.path(debit ? "creditor" : "debtor");
        JsonNode partyAccount = transaction.path(debit ? "creditor_account" : "debtor_account");
        List<String> lines = new ArrayList<>();
        transaction.path("remittance_information").forEach(line -> lines.add(line.asString()));
        return new BookingData(
                date(transaction.path("booking_date")),
                date(transaction.path("value_date")),
                debit ? amount.negate() : amount,
                amountNode.path("currency").asString(null),
                party.path("name").asString(null),
                partyAccount.path("iban").asString(null),
                lines.isEmpty() ? null : String.join(" ", lines),
                transaction.path("entry_reference").asString(null),
                lines.isEmpty() ? null : lines);
    }

    private static LocalDate date(JsonNode node) {
        return node.isString() && !node.asString().isEmpty() ? LocalDate.parse(node.asString()) : null;
    }

    private static LocalDateTime timestamp(JsonNode node) {
        if (!node.isString() || node.asString().isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(node.asString()).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (DateTimeParseException e) {
            return LocalDateTime.parse(node.asString());
        }
    }

    // ---- HTTP und JWT ----------------------------------------------------------------------------

    private JsonNode get(Psd2Credentials credentials, String path) {
        return send(request(credentials, path).GET().build());
    }

    private JsonNode post(Psd2Credentials credentials, String path, JsonNode body) {
        return send(request(credentials, path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build());
    }

    private HttpRequest.Builder request(Psd2Credentials credentials, String path) {
        return HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + jwt(credentials));
    }

    private JsonNode send(HttpRequest request) {
        HttpSender.Response response;
        try {
            response = http.send(request);
        } catch (IOException e) {
            throw new IllegalStateException("Enable Banking ist nicht erreichbar (" + e.getClass().getSimpleName()
                    + ").", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf unterbrochen.", e);
        }
        if (response.status() >= 300) {
            String error = errorCode(response.body());
            log.warn("Enable Banking: HTTP {} {} ({}).", response.status(), error, request.uri().getPath()
                    .replaceAll("/(sessions|accounts)/[^/]+", "/$1/…"));
            throw new ApiException(response.status(), error);
        }
        return response.body() == null || response.body().isBlank()
                ? json.createObjectNode() : json.readTree(response.body());
    }

    /** Fehlercode der API (z. B. "EXPIRED_SESSION"), ohne die Meldung, die Kontodaten enthalten könnte. */
    private String errorCode(String body) {
        try {
            return json.readTree(body).path("error").asString("");
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** JWT: RS256, kid = Application-ID, iss = enablebanking.com, aud = api.enablebanking.com, 1 Stunde gültig. */
    String jwt(Psd2Credentials credentials) {
        try {
            // nimbus nimmt das PEM nur als String; der lässt sich danach nicht überschreiben.
            RSAPrivateKey key = JWK.parseFromPEMEncodedObjects(new String(credentials.privateKeyPem()))
                    .toRSAKey().toRSAPrivateKey();
            Instant now = clock.instant();
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .type(JOSEObjectType.JWT)
                    .keyID(credentials.applicationId())
                    .build();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("enablebanking.com")
                    .audience("api.enablebanking.com")
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(1, ChronoUnit.HOURS)))
                    .build();
            SignedJWT signed = new SignedJWT(header, claims);
            signed.sign(new RSASSASigner(key));
            return signed.serialize();
        } catch (JOSEException | RuntimeException e) {
            // Nur der Typ: die Meldung könnte Teile des Schlüssels enthalten.
            throw new IllegalStateException("Der private Schlüssel für Enable Banking ist ungültig ("
                    + e.getClass().getSimpleName() + ").");
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Fehlerantwort der API; die Meldung enthält nur Statuscode und Fehlercode. */
    static final class ApiException extends IllegalStateException {

        private final int status;
        private final String error;

        ApiException(int status, String error) {
            super("Enable Banking: HTTP " + status + (error.isEmpty() ? "" : " " + error));
            this.status = status;
            this.error = error;
        }

        /** UNGEPRÜFT: Fehlercodes rund um die Session (abgelaufen, widerrufen, geschlossen). */
        boolean isSessionError() {
            return error.contains("SESSION");
        }
    }
}
