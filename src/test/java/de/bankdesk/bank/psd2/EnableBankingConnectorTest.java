package de.bankdesk.bank.psd2;

import com.nimbusds.jwt.SignedJWT;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BookingData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.http.HttpRequest;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Enable Banking ohne Netz: ein Fake-{@link HttpSender} liefert erfundene Antworten je Pfad. */
class EnableBankingConnectorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    private static final String IBAN = "DE89370400440532013000";
    private static char[] pem;

    private final Map<String, HttpSender.Response> responses = new LinkedHashMap<>();
    private final List<HttpRequest> requests = new ArrayList<>();
    private final EnableBankingConnector connector = new EnableBankingConnector(request -> {
        requests.add(request);
        String key = request.method() + " " + request.uri().getRawPath()
                + (request.uri().getRawQuery() == null ? "" : "?" + request.uri().getRawQuery());
        return responses.entrySet().stream().filter(e -> key.startsWith(e.getKey())).map(Map.Entry::getValue)
                .findFirst().orElse(new HttpSender.Response(404, "{\"error\":\"NOT_FOUND\"}"));
    }, CLOCK);

    @BeforeAll
    static void generateKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes())
                .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        pem = ("-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n").toCharArray();
    }

    private static Psd2Credentials credentials() {
        return new Psd2Credentials("app-123", pem.clone());
    }

    private void respond(String methodAndPath, String body) {
        responses.put(methodAndPath, new HttpSender.Response(200, body));
    }

    private void authorizedSession() {
        respond("GET /sessions/sess-1", """
                {"status":"AUTHORIZED","accounts":["uid-1"],"access":{"valid_until":"2027-03-13T10:00:00+00:00"}}""");
        respond("GET /accounts/uid-1/details", """
                {"account_id":{"iban":"%s"},"name":"Erika Mustermann GmbH","details":"Geschäftskonto",
                 "product":"Business Giro","currency":"EUR"}""".formatted(IBAN));
        respond("GET /accounts/uid-1/balances", """
                {"balances":[
                  {"balance_type":"ITAV","balance_amount":{"amount":"999.00","currency":"EUR"}},
                  {"balance_type":"CLBD","balance_amount":{"amount":"1234.56","currency":"EUR"},
                   "reference_date":"2026-12-12"}]}""");
    }

    @Test
    void ruftKontoSaldoUndUmsaetzeAb() {
        authorizedSession();
        respond("GET /accounts/uid-1/transactions?date_from=2026-12-01&continuation_key=", "{}");
        respond("GET /accounts/uid-1/transactions?date_from=2026-12-01", """
                {"transactions":[
                  {"status":"BOOK","credit_debit_indicator":"DBIT","booking_date":"2026-12-02","value_date":"2026-12-02",
                   "transaction_amount":{"amount":"42.50","currency":"EUR"},
                   "creditor":{"name":"Stadtwerke","contact_details":{"email_address":"rechnung@stadtwerke.example"}},
                   "creditor_account":{"iban":"DE02120300000000202051"},
                   "debtor":{"name":"Erika Mustermann GmbH"},
                   "remittance_information":["Abschlag Dezember","Kunde 4711"],"entry_reference":"REF-1",
                   "balance_after_transaction":{"balance_amount":{"amount":"1191.94","currency":"EUR"}}},
                  {"status":"BOOK","credit_debit_indicator":"CRDT","booking_date":"2026-12-03","value_date":"2026-12-04",
                   "transaction_amount":{"amount":"1000.00","currency":"EUR"},
                   "debtor":{"name":"Kunde AG"},"debtor_account":{"iban":"DE40123456780000123456"},
                   "remittance_information":["Rechnung 17"]},
                  {"status":"PDNG","credit_debit_indicator":"DBIT","booking_date":"2026-12-13",
                   "transaction_amount":{"amount":"9.99","currency":"EUR"},"creditor":{"name":"Shop"}}]}""");

        SyncResult result = connector.synchronize(credentials(), "sess-1",
                SyncRequest.withBookings(Map.of(IBAN, LocalDate.of(2026, 12, 1))));

        assertThat(result.accounts()).hasSize(1);
        AccountData account = result.accounts().getFirst();
        assertThat(account.iban()).isEqualTo(IBAN);
        assertThat(account.name()).isEqualTo("Geschäftskonto");
        assertThat(account.accountType()).isEqualTo("Business Giro");
        assertThat(account.ownerName()).isEqualTo("Erika Mustermann GmbH");
        assertThat(account.allowedJobs()).isEmpty();
        // CLBD hat Vorrang vor ITAV
        assertThat(account.balance().amount()).isEqualByComparingTo("1234.56");
        assertThat(account.balance().timestamp()).isEqualTo(LocalDate.of(2026, 12, 12).atStartOfDay());

        assertThat(account.bookings()).hasSize(2);
        BookingData debit = account.bookings().get(0);
        assertThat(debit.amount()).isEqualByComparingTo("-42.50");
        assertThat(debit.counterpartyName()).isEqualTo("Stadtwerke");
        assertThat(debit.counterpartyIban()).isEqualTo("DE02120300000000202051");
        assertThat(debit.purpose()).isEqualTo("Abschlag Dezember Kunde 4711");
        assertThat(debit.purposeLines()).containsExactly("Abschlag Dezember", "Kunde 4711");
        assertThat(debit.bankReference()).isEqualTo("REF-1");
        assertThat(debit.balanceAfter()).isEqualByComparingTo("1191.94");
        assertThat(debit.counterpartyEmail()).isEqualTo("rechnung@stadtwerke.example");
        BookingData credit = account.bookings().get(1);
        assertThat(credit.amount()).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(credit.counterpartyName()).isEqualTo("Kunde AG");
        assertThat(credit.valueDate()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(credit.balanceAfter()).isNull();
        assertThat(credit.counterpartyEmail()).isNull();
        assertThat(account.pendingBookings()).singleElement()
                .satisfies(p -> assertThat(p.amount()).isEqualByComparingTo("-9.99"));
    }

    @Test
    void blaettertUeberContinuationKey() {
        authorizedSession();
        respond("GET /accounts/uid-1/transactions?date_from=2026-12-01&continuation_key=next", """
                {"transactions":[{"status":"BOOK","credit_debit_indicator":"CRDT","booking_date":"2026-12-05",
                  "transaction_amount":{"amount":"2.00","currency":"EUR"}}]}""");
        respond("GET /accounts/uid-1/transactions?date_from=2026-12-01", """
                {"transactions":[{"status":"BOOK","credit_debit_indicator":"CRDT","booking_date":"2026-12-04",
                  "transaction_amount":{"amount":"1.00","currency":"EUR"}}],"continuation_key":"next"}""");

        SyncResult result = connector.synchronize(credentials(), "sess-1",
                SyncRequest.withBookings(Map.of(IBAN, LocalDate.of(2026, 12, 1))));

        assertThat(result.accounts().getFirst().bookings()).extracting(BookingData::bookingDate)
                .containsExactly(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5));
    }

    @Test
    void ohneStartdatumWirdDieGanzeHistorieAngefragt() {
        authorizedSession();
        respond("GET /accounts/uid-1/transactions", "{\"transactions\":[]}");

        connector.synchronize(credentials(), "sess-1", SyncRequest.withBookings(Map.of()));

        assertThat(requests).extracting(r -> r.uri().getRawQuery())
                .contains("date_from=" + LocalDate.of(2026, 12, 13).minus(EnableBankingConnector.FULL_HISTORY));
    }

    @Test
    void abgelaufeneSessionVerlangtNeueFreigabe() {
        respond("GET /sessions/sess-1", "{\"status\":\"EXPIRED\",\"accounts\":[]}");

        assertThatThrownBy(() -> connector.synchronize(credentials(), "sess-1", SyncRequest.accountsAndBalances()))
                .isInstanceOf(ConsentRequiredException.class);
    }

    @Test
    void unbekannteSessionVerlangtNeueFreigabe() {
        assertThatThrownBy(() -> connector.synchronize(credentials(), "weg", SyncRequest.accountsAndBalances()))
                .isInstanceOf(ConsentRequiredException.class);
    }

    @Test
    void fehlerBeimSaldoWirdHinweisStattAbbruch() {
        authorizedSession();
        responses.put("GET /accounts/uid-1/balances", new HttpSender.Response(500,
                "{\"error\":\"ASPSP_ERROR\",\"message\":\"Kontodaten DE89 …\"}"));

        SyncResult result = connector.synchronize(credentials(), "sess-1", SyncRequest.accountsAndBalances());

        assertThat(result.accounts().getFirst().balance()).isNull();
        assertThat(result.warnings()).singleElement().asString()
                .contains("HTTP 500 ASPSP_ERROR")
                .doesNotContain("Kontodaten");
    }

    @Test
    void jwtTraegtApplicationIdAlsKeyId() throws Exception {
        SignedJWT jwt = SignedJWT.parse(connector.jwt(credentials()));

        assertThat(jwt.getHeader().getKeyID()).isEqualTo("app-123");
        assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("api.enablebanking.com");
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("enablebanking.com");
    }

    @Test
    void ungueltigerSchluesselOhneSchluesselInDerMeldung() {
        Psd2Credentials broken = new Psd2Credentials("app-123", "geheimer-kein-pem".toCharArray());

        assertThatThrownBy(() -> connector.jwt(broken))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("geheimer");
    }

    @Test
    void freigabeStartenUndSessionAnlegen() {
        respond("POST /auth", "{\"url\":\"https://bank.example/auth?x=1\"}");
        respond("POST /sessions", """
                {"session_id":"sess-9","accounts":[{"uid":"uid-1"}],"access":{"valid_until":"2027-03-13T10:00:00+00:00"}}""");

        Psd2Connector.Authorization authorization = connector.startAuthorization(credentials(),
                new Psd2Connector.Aspsp("PayPal", "DE", null), "https://localhost:8765/bankdesk/callback",
                Instant.parse("2027-03-13T10:00:00Z"), "personal");
        Psd2Connector.Session session = connector.createSession(credentials(), "code-1");

        assertThat(authorization.url().getHost()).isEqualTo("bank.example");
        assertThat(authorization.state()).isNotBlank();
        assertThat(authorization.toString()).doesNotContain(authorization.state());
        assertThat(session.sessionId()).isEqualTo("sess-9");
        assertThat(session.validUntil()).isNotNull();
        assertThat(session.toString()).doesNotContain("sess-9");
        String authBody = body(requests.stream().filter(r -> r.uri().getPath().endsWith("/auth")).findFirst()
                .orElseThrow());
        assertThat(authBody).contains("\"psu_type\":\"personal\"").contains("\"name\":\"PayPal\"");
    }

    @Test
    void bankenlisteMitHoechstdauer() {
        respond("GET /aspsps", """
                {"aspsps":[{"name":"ING","country":"DE","maximum_consent_validity":7776000,
                            "psu_types":["personal","business"]},
                           {"name":"Testbank","country":"DE"}]}""");

        List<Psd2Connector.Aspsp> aspsps = connector.aspsps(credentials(), "DE");

        assertThat(aspsps).extracting(Psd2Connector.Aspsp::name).containsExactly("ING", "Testbank");
        assertThat(aspsps.get(0).maxConsentValidity()).hasDays(90);
        assertThat(aspsps.get(1).maxConsentValidity()).isNull();
        assertThat(aspsps.get(0).psuTypes()).containsExactlyInAnyOrder("personal", "business");
        assertThat(aspsps.get(1).psuTypes()).isEmpty();
    }

    @Test
    void kontoOhneIbanUndOhneKennungWirdUebersprungen() {
        respond("GET /sessions/sess-1", "{\"status\":\"AUTHORIZED\",\"accounts\":[\"uid-0\",\"uid-1\"]}");
        respond("GET /accounts/uid-0/details", "{\"account_id\":{},\"currency\":\"EUR\"}");
        authorizedSession();
        respond("GET /sessions/sess-1", "{\"status\":\"AUTHORIZED\",\"accounts\":[\"uid-0\",\"uid-1\"]}");
        respond("GET /accounts/uid-1/transactions", "{\"transactions\":[]}");

        SyncResult result = connector.synchronize(credentials(), "sess-1", SyncRequest.withBookings(Map.of()));

        assertThat(result.accounts()).extracting(AccountData::iban).containsExactly(IBAN);
        assertThat(result.warnings()).anyMatch(w -> w.contains("ohne IBAN"));
    }

    @Test
    void kontoOhneIbanMitKennungWirdUebernommen() {
        respond("GET /sessions/sess-1", "{\"status\":\"AUTHORIZED\",\"accounts\":[\"uid-p\"]}");
        respond("GET /accounts/uid-p/details", """
                {"account_id":{"other":{"identification":"erika@example.org","scheme_name":"OTHER"}},
                 "identification_hash":"hash-1","product":"PayPal","currency":"EUR","name":"Erika Mustermann"}""");
        respond("GET /accounts/uid-p/balances", """
                {"balances":[{"balance_type":"CLBD","balance_amount":{"amount":"87.35","currency":"EUR"},
                  "reference_date":"2026-12-12"}]}""");
        respond("GET /accounts/uid-p/transactions?date_from=2026-12-01", """
                {"transactions":[{"status":"BOOK","credit_debit_indicator":"DBIT","booking_date":"2026-12-05",
                  "transaction_amount":{"amount":"24.90","currency":"EUR"},"creditor":{"name":"Musterversand"}}]}""");

        SyncResult result = connector.synchronize(credentials(), "sess-1",
                SyncRequest.withBookings(Map.of("erika@example.org", LocalDate.of(2026, 12, 1))));

        AccountData account = result.accounts().getFirst();
        assertThat(account.iban()).isNull();
        assertThat(account.accountNumber()).isEqualTo("erika@example.org");
        assertThat(account.key()).isEqualTo("erika@example.org");
        assertThat(account.name()).isEqualTo("PayPal");
        assertThat(account.balance().amount()).isEqualByComparingTo("87.35");
        assertThat(account.bookings()).singleElement()
                .satisfies(b -> assertThat(b.amount()).isEqualByComparingTo("-24.90"));
        assertThat(requests).anyMatch(r -> "date_from=2026-12-01".equals(r.uri().getRawQuery()));
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void ohneKontokennungZaehltDerIdentificationHash() {
        respond("GET /sessions/sess-1", "{\"status\":\"AUTHORIZED\",\"accounts\":[\"uid-p\"]}");
        respond("GET /accounts/uid-p/details", "{\"account_id\":{},\"identification_hash\":\"hash-1\"}");
        respond("GET /accounts/uid-p/transactions", "{\"transactions\":[]}");

        SyncResult result = connector.synchronize(credentials(), "sess-1", SyncRequest.withBookings(Map.of()));

        assertThat(result.accounts()).singleElement()
                .satisfies(a -> assertThat(a.accountNumber()).isEqualTo("hash-1"));
    }

    @Test
    void hinweiseNennenKennungOhneIbanNurGekuerzt() {
        respond("GET /sessions/sess-1", "{\"status\":\"AUTHORIZED\",\"accounts\":[\"uid-p\"]}");
        respond("GET /accounts/uid-p/details",
                "{\"account_id\":{\"other\":{\"identification\":\"erika@example.org\"}}}");
        responses.put("GET /accounts/uid-p/balances", new HttpSender.Response(500, "{\"error\":\"ASPSP_ERROR\"}"));
        respond("GET /accounts/uid-p/transactions", "{\"transactions\":[]}");

        SyncResult result = connector.synchronize(credentials(), "sess-1", SyncRequest.withBookings(Map.of()));

        assertThat(result.warnings()).isNotEmpty()
                .allSatisfy(w -> assertThat(w).doesNotContain("erika@").contains("….org"));
    }

    /** Inhalt einer Anfrage (POST), wie er gesendet würde. */
    private static String body(HttpRequest request) {
        var publisher = request.bodyPublisher().orElseThrow();
        var out = new java.io.ByteArrayOutputStream();
        var done = new java.util.concurrent.CompletableFuture<Void>();
        publisher.subscribe(new java.util.concurrent.Flow.Subscriber<>() {
            @Override
            public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(java.nio.ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                out.writeBytes(bytes);
            }

            @Override
            public void onError(Throwable throwable) {
                done.completeExceptionally(throwable);
            }

            @Override
            public void onComplete() {
                done.complete(null);
            }
        });
        done.join();
        return out.toString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void ohneSollHabenBleibtDasVorzeichenUndVormerkungOhneBuchungstag() {
        authorizedSession();
        respond("GET /accounts/uid-1/transactions", """
                {"transactions":[
                  {"status":"BOOK","booking_date":"2026-12-02","transaction_amount":{"amount":"-50.00","currency":"EUR"},
                   "creditor":{"name":"Laden"}},
                  {"status":"PDNG","credit_debit_indicator":"DBIT","transaction_date":"2026-12-12",
                   "value_date":"2026-12-14","transaction_amount":{"amount":"5.00","currency":"EUR"}}]}""");

        AccountData account = connector.synchronize(credentials(), "sess-1",
                SyncRequest.withBookings(Map.of(IBAN, LocalDate.of(2026, 12, 1)))).accounts().getFirst();

        assertThat(account.bookings()).singleElement().satisfies(b -> {
            assertThat(b.amount()).isEqualByComparingTo("-50.00");
            assertThat(b.counterpartyName()).isEqualTo("Laden");
        });
        assertThat(account.pendingBookings()).singleElement()
                .satisfies(p -> assertThat(p.bookingDate()).isEqualTo(LocalDate.of(2026, 12, 12)));
    }

    @Test
    void unlesbarerUmsatzWirdUebersprungen() {
        authorizedSession();
        respond("GET /accounts/uid-1/transactions", """
                {"transactions":[
                  {"status":"BOOK","credit_debit_indicator":"CRDT","booking_date":"2026-12-02",
                   "transaction_amount":{"currency":"EUR"}},
                  {"status":"BOOK","credit_debit_indicator":"CRDT","booking_date":"2026-12-03T00:00:00",
                   "transaction_amount":{"amount":"3.00","currency":"EUR"}}]}""");

        SyncResult result = connector.synchronize(credentials(), "sess-1",
                SyncRequest.withBookings(Map.of(IBAN, LocalDate.of(2026, 12, 1))));

        assertThat(result.accounts().getFirst().bookings()).singleElement()
                .satisfies(b -> assertThat(b.bookingDate()).isEqualTo(LocalDate.of(2026, 12, 3)));
        assertThat(result.warnings()).anyMatch(w -> w.contains("1 Umsätze"));
    }

    @Test
    void abgelehntesJwtVerwirftDieFreigabeNicht() {
        responses.put("GET /sessions/sess-1", new HttpSender.Response(401, "{\"error\":\"UNAUTHORIZED\"}"));

        assertThatThrownBy(() -> connector.synchronize(credentials(), "sess-1", SyncRequest.accountsAndBalances()))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(ConsentRequiredException.class)
                .hasMessageContaining("Schlüssel");
    }

    @Test
    void sitzungsfehlerBeimKontoVerlangtNeueFreigabe() {
        authorizedSession();
        responses.put("GET /accounts/uid-1/details",
                new HttpSender.Response(401, "{\"error\":\"EXPIRED_SESSION\"}"));

        assertThatThrownBy(() -> connector.synchronize(credentials(), "sess-1", SyncRequest.accountsAndBalances()))
                .isInstanceOf(ConsentRequiredException.class);
    }

    @Test
    void abgelehnterVollerZeitraumWirdMitKuerzeremWiederholt() {
        authorizedSession();
        responses.put("GET /accounts/uid-1/transactions?date_from=2024-12-13",
                new HttpSender.Response(422, "{\"error\":\"WRONG_TRANSACTIONS_PERIOD\"}"));
        respond("GET /accounts/uid-1/transactions?date_from=2026-09-14", """
                {"transactions":[{"status":"BOOK","credit_debit_indicator":"CRDT","booking_date":"2026-10-01",
                  "transaction_amount":{"amount":"1.00","currency":"EUR"}}]}""");

        SyncResult result = connector.synchronize(credentials(), "sess-1", SyncRequest.withBookings(Map.of()));

        assertThat(result.accounts().getFirst().bookings()).hasSize(1);
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void mehrwaehrungskontoNimmtDieWaehrungDesSaldos() {
        var balance = new de.bankdesk.bank.SyncResult.BalanceData(new java.math.BigDecimal("87.35"), "EUR", null);
        assertThat(EnableBankingConnector.currency("XXX", balance)).isEqualTo("EUR");
        assertThat(EnableBankingConnector.currency(null, balance)).isEqualTo("EUR");
        assertThat(EnableBankingConnector.currency("XXX", null)).isNull();
        assertThat(EnableBankingConnector.currency("USD", balance)).isEqualTo("USD");
    }

    @Test
    void diagnoseNenntNurFeldnamenUndAnzahl() {
        var mapper = new tools.jackson.databind.ObjectMapper();
        var first = mapper.readTree("""
                {"transaction_amount": {"amount": "24.90", "currency": "EUR"},
                 "creditor": {"name": "Musterversand"}, "remittance_information": ["Bestellung 4711"],
                 "note": "Geheime Notiz", "debtor": null, "entry_reference": ""}""");
        var second = mapper.readTree("""
                {"transaction_amount": {"amount": "12.50", "currency": "USD"},
                 "debtor": {"name": "Erika Beispiel"}, "remittance_information": []}""");

        Map<String, Integer> counts = EnableBankingConnector.fieldCounts(List.of(first, second));

        assertThat(counts).containsExactly(
                Map.entry("creditor.name", 1), Map.entry("debtor.name", 1), Map.entry("note", 1),
                Map.entry("remittance_information[]", 1), Map.entry("transaction_amount.amount", 2),
                Map.entry("transaction_amount.currency", 2));
        assertThat(counts.toString()).doesNotContain("Musterversand", "Geheime", "4711", "24.90", "Erika");
    }
}
