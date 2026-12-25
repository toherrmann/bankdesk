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
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@link Psd2Connector} für Enable Banking (REST, JWT mit RS256, signiert mit dem privaten Schlüssel der
 * Application).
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
     * Startdatum, wenn alle Umsätze geholt werden sollen. PSD2 schreibt ohne starke Authentifizierung nur 90 Tage
     * vor, viele Banken liefern mehr. GEPRÜFT (ING, 15.12.2026): Die Anfrage über zwei Jahre nimmt die ING an, der
     * Ersatz-Zeitraum war nicht nötig. UNGEPRÜFT: wie weit die gelieferten Umsätze tatsächlich zurückreichen.
     */
    static final Period FULL_HISTORY = Period.ofYears(2);

    /**
     * Ersatz-Zeitraum, wenn die Bank {@link #FULL_HISTORY} ablehnt. UNGEPRÜFT: mit welchem Statuscode Banken einen zu
     * langen Zeitraum ablehnen; versucht wird es bei jedem Fehler außer Sitzungsfehlern.
     */
    static final Period FALLBACK_HISTORY = Period.ofDays(90);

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
            Set<String> psuTypes = new LinkedHashSet<>();
            for (JsonNode psuType : aspsp.path("psu_types")) {
                psuTypes.add(psuType.asString());
            }
            result.add(new Aspsp(aspsp.path("name").asString(), aspsp.path("country").asString(),
                    validity.isNumber() ? Duration.ofSeconds(validity.asLong()) : null, psuTypes));
        }
        return result;
    }

    @Override
    public Authorization startAuthorization(Psd2Credentials credentials, Aspsp aspsp, String redirectUrl,
                                            Instant validUntil, String psuType) {
        String state = UUID.randomUUID().toString();
        ObjectNode body = json.createObjectNode();
        body.putObject("access").put("valid_until", validUntil.truncatedTo(ChronoUnit.SECONDS).toString());
        body.putObject("aspsp").put("name", aspsp.name()).put("country", aspsp.country());
        body.put("state", state);
        body.put("redirect_url", redirectUrl);
        // GEPRÜFT (ING, 15.12.2026): Freigabe für das Geschäftskonto mit "business" erteilt.
        // UNGEPRÜFT: "personal" für Privatkonten (PayPal).
        body.put("psu_type", psuType);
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
            AccountData account = account(credentials, uid, request, warnings);
            if (account != null) {
                accounts.add(account);
            }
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

    /**
     * Status-Werte der Session laut API-Doku ("AUTHORIZED" = nutzbar). GEPRÜFT (ING, 15.12.2026): nach der Freigabe
     * nutzbar, mehrere Abrufe mit derselben Session.
     */
    private JsonNode getSession(Psd2Credentials credentials, String sessionId) {
        JsonNode session;
        try {
            session = get(credentials, "/sessions/" + encode(sessionId));
        } catch (ApiException e) {
            if (e.status == 404 || e.isSessionError()) {
                throw new ConsentRequiredException("Die Freigabe für die Bank ist abgelaufen oder ungültig.");
            }
            throw unauthorized(e);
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
        JsonNode details = accountGet(credentials, path + "/details");
        String iban = blankToNull(details.path("account_id").path("iban").asString(null));
        String accountNumber = iban == null ? accountNumber(details) : null;
        if (iban == null && accountNumber == null) {
            // Konten werden über IBAN oder Kennung wiedererkannt; ohne beides lässt sich nichts speichern.
            warnings.add("Ein Konto ohne IBAN und ohne Kennung wurde übersprungen.");
            return null;
        }
        String key = iban != null ? iban : accountNumber;
        // UNGEPRÜFT: "name" ist laut API der Kontoinhaber, "details" die Kontobezeichnung, "product" das Produkt.
        String product = details.path("product").asString(null);
        String name = details.path("details").asString(product);
        String owner = details.path("name").asString(null);
        // Ohne IBAN kann die Kennung eine E-Mail-Adresse sein (PayPal): in Hinweisen und Logs nur gekürzt.
        String label = iban != null ? iban : masked(accountNumber);

        BalanceData balance = null;
        if (request.balances()) {
            try {
                balance = balance(accountGet(credentials, path + "/balances"));
            } catch (ApiException e) {
                warnings.add("Saldo für " + label + " konnte nicht abgerufen werden (" + e.getMessage() + ").");
            } catch (ConsentRequiredException | Unauthorized e) {
                throw e;
            } catch (RuntimeException e) {
                warnings.add("Saldo für " + label + " war unlesbar (" + e.getClass().getSimpleName() + ").");
            }
        }
        List<BookingData> booked = null;
        List<BookingData> pending = null;
        if (request.bookings()) {
            try {
                List<JsonNode> transactions = transactions(credentials, path, request.sinceFor(key));
                if (!transactions.isEmpty()) {
                    // Diagnose: welche Felder die Bank befüllt (nur Feldnamen und Anzahl, nie Inhalte).
                    log.info("PSD2-Felder der Umsätze ({}, {} Umsätze): {}", masked(key), transactions.size(),
                            fieldCounts(transactions));
                }
                booked = new ArrayList<>();
                pending = new ArrayList<>();
                int unreadable = 0;
                for (JsonNode transaction : transactions) {
                    String status = transaction.path("status").asString("BOOK");
                    try {
                        if ("BOOK".equals(status)) {
                            booked.add(booking(transaction));
                        } else if ("PDNG".equals(status)) {
                            pending.add(booking(transaction));
                        }
                    } catch (RuntimeException e) {
                        unreadable++;
                    }
                }
                if (unreadable > 0) {
                    warnings.add(unreadable + " Umsätze für " + label + " waren unlesbar und wurden übersprungen.");
                }
            } catch (ApiException e) {
                warnings.add("Umsätze für " + label + " konnten nicht abgerufen werden (" + e.getMessage() + ").");
            }
        }
        String currency = currency(details.path("currency").asString(null), balance);
        // Per PSD2 (Enable Banking, nur Abruf) ist kein Auftrag freigeschaltet; Überweisen wird ausgeblendet.
        return new AccountData(iban, null, name, product, currency, owner, balance, booked, pending, Set.of(),
                accountNumber);
    }

    /**
     * Währung des Kontos. Mehrwährungskonten melden "XXX" (ISO 4217: keine Währung; beobachtet bei PayPal,
     * 24.12.2026); dann gilt die Währung des Saldos, ohne Saldo keine ({@code null}, die Umsätze behalten ihre eigene).
     */
    static String currency(String accountCurrency, BalanceData balance) {
        if (accountCurrency != null && !accountCurrency.isBlank() && !"XXX".equalsIgnoreCase(accountCurrency)) {
            return accountCurrency;
        }
        return balance == null || "XXX".equalsIgnoreCase(balance.currency()) ? null : balance.currency();
    }

    /**
     * Kennung eines Kontos ohne IBAN: die Kontokennung der Bank ({@code account_id.other.identification}), sonst der
     * {@code identification_hash} von Enable Banking. UNGEPRÜFT (PayPal): welche Kennung PayPal liefert (vermutlich die
     * E-Mail-Adresse oder eine Konto-ID) und ob der {@code identification_hash} über neue Freigaben hinweg gleich bleibt;
     * ändert sich die Kennung, legt der nächste Abruf ein neues Konto an. Ebenso UNGEPRÜFT: ob Guthaben in anderen
     * Währungen als eigene Konten kommen.
     */
    static String accountNumber(JsonNode details) {
        String other = blankToNull(details.path("account_id").path("other").path("identification").asString(null));
        if (other != null) {
            return other;
        }
        return blankToNull(details.path("identification_hash").asString(null));
    }

    /** Kennung ohne IBAN für Hinweise und Logs: nur die letzten vier Zeichen. */
    static String masked(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return "(ohne Kennung)";
        }
        String trimmed = identifier.trim();
        return trimmed.length() <= 4 ? "Konto " + trimmed : "Konto …" + trimmed.substring(trimmed.length() - 4);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private List<JsonNode> transactions(Psd2Credentials credentials, String accountPath, LocalDate since) {
        if (since != null) {
            return transactionsFrom(credentials, accountPath, since);
        }
        LocalDate today = LocalDate.now(clock);
        try {
            return transactionsFrom(credentials, accountPath, today.minus(FULL_HISTORY));
        } catch (ApiException e) {
            log.info("Enable Banking: voller Zeitraum abgelehnt (HTTP {}), versuche {} Tage.", e.status,
                    FALLBACK_HISTORY.getDays());
            return transactionsFrom(credentials, accountPath, today.minus(FALLBACK_HISTORY));
        }
    }

    private List<JsonNode> transactionsFrom(Psd2Credentials credentials, String accountPath, LocalDate from) {
        List<JsonNode> all = new ArrayList<>();
        String continuation = null;
        do {
            String path = accountPath + "/transactions?date_from=" + from;
            if (continuation != null) {
                path += "&continuation_key=" + encode(continuation);
            }
            JsonNode response = accountGet(credentials, path);
            response.path("transactions").forEach(all::add);
            String key = response.path("continuation_key").asString(null);
            continuation = key == null || key.isEmpty() ? null : key;
        } while (continuation != null);
        return all;
    }

    BalanceData balance(JsonNode response) {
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
        if (timestamp == null) {
            timestamp = timestamp(chosen.path("reference_date"));
        }
        return new BalanceData(new BigDecimal(amount.path("amount").asString()), amount.path("currency").asString(null),
                timestamp);
    }

    /**
     * Ein Umsatz: Vorzeichen über {@code credit_debit_indicator} (Beträge kommen ohne Vorzeichen; fehlt die Angabe,
     * bleibt das Vorzeichen der Bank), Gegenpartei bei Ausgängen der Empfänger ({@code creditor}), sonst der
     * Auftraggeber ({@code debtor}); {@code entry_reference} als Bankreferenz. GEPRÜFT (ING, 15.12.2026): 95 Umsätze
     * stimmen mit dem Online-Banking überein, ein erneuter Abruf speichert keine Duplikate.
     * UNGEPRÜFT: Buchungstag ersatzweise aus {@code transaction_date} bzw. {@code value_date} (Vormerkungen haben oft
     * keinen).
     */
    static BookingData booking(JsonNode transaction) {
        String indicator = transaction.path("credit_debit_indicator").asString("");
        JsonNode amountNode = transaction.path("transaction_amount");
        BigDecimal signed = new BigDecimal(amountNode.path("amount").asString());
        BigDecimal amount = switch (indicator) {
            case "DBIT" -> signed.abs().negate();
            case "CRDT" -> signed.abs();
            default -> signed;
        };
        boolean debit = amount.signum() < 0;
        JsonNode party = transaction.path(debit ? "creditor" : "debtor");
        JsonNode partyAccount = transaction.path(debit ? "creditor_account" : "debtor_account");
        List<String> lines = new ArrayList<>();
        transaction.path("remittance_information").forEach(line -> lines.add(line.asString()));
        LocalDate bookingDate = date(transaction.path("booking_date"));
        if (bookingDate == null) {
            bookingDate = date(transaction.path("transaction_date"));
        }
        if (bookingDate == null) {
            bookingDate = date(transaction.path("value_date"));
        }
        return new BookingData(
                bookingDate,
                date(transaction.path("value_date")),
                amount,
                amountNode.path("currency").asString(null),
                party.path("name").asString(null),
                partyAccount.path("iban").asString(null),
                lines.isEmpty() ? null : String.join(" ", lines),
                transaction.path("entry_reference").asString(null),
                lines.isEmpty() ? null : lines,
                balanceAfter(transaction),
                // GEPRÜFT (PayPal, 24.12.2026): bei 101 von 105 Umsätzen befüllt, Verwendungszweck nie.
                blankToNull(party.path("contact_details").path("email_address").asString(null)));
    }

    /**
     * Diagnose: Pfade aller befüllten Felder mit der Zahl der Umsätze, die sie enthalten, z. B.
     * {@code {creditor.name=12, remittance_information[]=12, note=3}}. Nur Feldnamen aus dem Aufbau der API, nie
     * Werte; Arrays als {@code []}, leere Texte und {@code null} zählen nicht. Damit lässt sich ohne Kontodaten im
     * Log sehen, welche Angaben eine Bank (z. B. PayPal) außer den übernommenen noch liefert.
     */
    static Map<String, Integer> fieldCounts(List<JsonNode> transactions) {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (JsonNode transaction : transactions) {
            Set<String> paths = new java.util.TreeSet<>();
            collectPaths(transaction, "", paths);
            paths.forEach(fieldPath -> counts.merge(fieldPath, 1, Integer::sum));
        }
        return counts;
    }

    private static void collectPaths(JsonNode node, String prefix, Set<String> paths) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                collectPaths(field.getValue(), prefix.isEmpty() ? field.getKey() : prefix + "." + field.getKey(),
                        paths);
            }
        } else if (node.isArray()) {
            node.forEach(element -> collectPaths(element, prefix + "[]", paths));
        } else if (!node.isNull() && !node.isMissingNode() && !node.asString("").isBlank()) {
            paths.add(prefix);
        }
    }

    /**
     * Saldo nach der Buchung ({@code balance_after_transaction.balance_amount.amount}), falls die Bank ihn liefert.
     * UNGEPRÜFT (ING): ob er geliefert wird und ob das Vorzeichen stimmt.
     */
    static BigDecimal balanceAfter(JsonNode transaction) {
        String amount = transaction.path("balance_after_transaction").path("balance_amount").path("amount")
                .asString(null);
        return amount == null || amount.isBlank() ? null : new BigDecimal(amount);
    }

    /** Datum; ein angehängter Zeitanteil ("2026-12-12T00:00:00") wird ignoriert. */
    private static LocalDate date(JsonNode node) {
        if (!node.isString() || node.asString().length() < 10) {
            return null;
        }
        return LocalDate.parse(node.asString().substring(0, 10));
    }

    /** Zeitpunkt mit oder ohne Zone, oder nur ein Datum; umgerechnet in die Zone der {@link Clock}. */
    private LocalDateTime timestamp(JsonNode node) {
        if (!node.isString() || node.asString().isEmpty()) {
            return null;
        }
        String value = node.asString();
        try {
            return OffsetDateTime.parse(value).atZoneSameInstant(clock.getZone()).toLocalDateTime();
        } catch (DateTimeParseException e) {
            if (value.length() == 10) {
                return LocalDate.parse(value).atStartOfDay();
            }
            return LocalDateTime.parse(value);
        }
    }

    /** GET auf ein Konto: Sitzungsfehler (Freigabe mitten im Abruf abgelaufen) verlangen eine neue Freigabe. */
    private JsonNode accountGet(Psd2Credentials credentials, String path) {
        try {
            return get(credentials, path);
        } catch (ApiException e) {
            if (e.isSessionError()) {
                throw new ConsentRequiredException("Die Freigabe für die Bank ist abgelaufen oder ungültig.");
            }
            throw unauthorized(e);
        }
    }

    /**
     * 401 ohne Sitzungsfehler: Enable Banking lehnt das JWT ab (falsche Application-ID oder falscher Schlüssel,
     * Systemuhr falsch). Die Freigabe bleibt gültig, die Session wird deshalb nicht verworfen.
     */
    private static RuntimeException unauthorized(ApiException e) {
        if (e.status != 401) {
            return e;
        }
        return new Unauthorized(e);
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

    /** Enable Banking lehnt das JWT ab; bricht den ganzen Abruf ab, die Session bleibt. */
    static final class Unauthorized extends IllegalStateException {

        Unauthorized(ApiException cause) {
            super("Enable Banking lehnt die Anmeldung ab. Bitte Application-ID, Schlüssel und Systemuhr prüfen ("
                    + cause.getMessage() + ").", cause);
        }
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
