package de.bankdesk.bank.psd2;

// Minimaler PSD2-Client für Enable Banking (https://enablebanking.com/docs/api/reference/)
//
// Maven-Abhängigkeiten:
//   com.nimbusds:nimbus-jose-jwt:9.40      (JWT RS256 signieren)
//   com.fasterxml.jackson.core:jackson-databind:2.17.2
//
// Voraussetzungen:
//   1. Konto auf enablebanking.com anlegen, eine PRODUCTION-Application registrieren.
//      Dabei wird ein RSA-Schlüsselpaar erzeugt; die Datei <application-id>.pem herunterladen.
//   2. Im Control Panel "Link accounts" -> eigenes ING-Geschäftskonto verknüpfen
//      (aktiviert den kostenlosen "restricted mode" nur für eigene Konten).
//   3. Die Redirect-URL, die du hier verwendest, muss in der Application eingetragen sein.

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.IntStream;

public class EnableBankingClient {

    private static final String API = "https://api.enablebanking.com";


    private final String applicationId;
    private final RSAPrivateKey privateKey;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    public EnableBankingClient(String applicationId, Path pemFile) throws IOException, JOSEException {
        this.applicationId = applicationId;
        String pem = Files.readString(pemFile);
        this.privateKey = JWK.parseFromPEMEncodedObjects(pem).toRSAKey().toRSAPrivateKey();
    }

    /** JWT: alg=RS256, kid=Application-ID, iss=enablebanking.com, aud=api.enablebanking.com, max. 24h gültig. */
    private String jwt() throws JOSEException {
        Instant now = Instant.now();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(JOSEObjectType.JWT)
                .keyID(applicationId)
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("enablebanking.com")
                .audience("api.enablebanking.com")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(1, ChronoUnit.HOURS)))
                .build();
        SignedJWT signed = new SignedJWT(header, claims);
        signed.sign(new RSASSASigner(privateKey));
        return signed.serialize();
    }

    private JsonNode get(String path) throws JOSEException, IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(API + path))
                .header("Authorization", "Bearer " + jwt())
                .GET().build();
        return send(req);
    }

    private JsonNode post(String path, JsonNode body) throws JOSEException, IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(API + path))
                .header("Authorization", "Bearer " + jwt())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        return send(req);
    }

    private JsonNode send(HttpRequest req) throws IOException, InterruptedException {
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + resp.statusCode() + ": " + resp.body());
        }
        return json.readTree(resp.body());
    }

    // ---------------------------------------------------------------- API-Schritte

    /** Bankliste filtern, um den exakten ASPSP-Namen der ING zu finden. */
    public List<String> findAspsps(String country, String nameContains) throws JOSEException, IOException, InterruptedException {
        JsonNode r = get("/aspsps?country=" + country + "&psu_type=business");
        List<String> names = new ArrayList<>();
        for (JsonNode a : r.path("aspsps")) {
            String name = a.path("name").asText();
            if (name.toLowerCase().contains(nameContains.toLowerCase())) names.add(name);
        }
        return names;
    }

    /** Schritt 1: Autorisierung starten -> URL, die im Browser geöffnet werden muss. */
    public String startAuthorization(String aspspName, String redirectUrl, int validDays) throws JOSEException, IOException, InterruptedException {
        ObjectNode body = json.createObjectNode();
        body.putObject("access").put("valid_until",
                Instant.now().plus(validDays, ChronoUnit.DAYS).toString());
        body.putObject("aspsp").put("name", aspspName).put("country", "DE");
        body.put("state", UUID.randomUUID().toString());
        body.put("redirect_url", redirectUrl);
        body.put("psu_type", "business");
        return post("/auth", body).path("url").asText();
    }

    /** Schritt 2: Code aus dem Redirect gegen eine Session tauschen. Ergebnis (session_id, account uids) speichern! */
    public JsonNode createSession(String code) throws JOSEException, IOException, InterruptedException {
        ObjectNode body = json.createObjectNode().put("code", code);
        return post("/sessions", body);
    }

    /** Schritt 3: Umsätze abrufen, inkl. Paging über continuation_key. */
    public List<JsonNode> fetchTransactions(String accountUid, LocalDate from) throws JOSEException, IOException, InterruptedException {
        List<JsonNode> all = new ArrayList<>();
        String continuation = null;
        do {
            String path = "/accounts/" + accountUid + "/transactions?date_from=" + from;
            if (continuation != null) {
                path += "&continuation_key=" + URLEncoder.encode(continuation, StandardCharsets.UTF_8);
            }
            JsonNode r = get(path);
            r.path("transactions").forEach(all::add);
            JsonNode ck = r.path("continuation_key");
            continuation = (ck.isMissingNode() || ck.isNull() || ck.asText().isEmpty()) ? null : ck.asText();
        } while (continuation != null);
        return all;
    }

    public JsonNode fetchBalances(String accountUid) throws JOSEException, IOException, InterruptedException {
        return get("/accounts/" + accountUid + "/balances");
    }

    // ---------------------------------------------------------------- Demo

    public static void main() throws Exception {
        Properties props = new Properties();
        props.load(new FileInputStream(new File("./data/ing-diba-business.properties")));

        String appId = props.getProperty("application-id");
        String redirect = props.getProperty("redirect-url");        // in der Application registrierte Redirect-URL
        String pemFilePath = "./data/%s.pem".formatted(appId);      // ./data/<appId>.pem

        System.out.println("Application configuration: " + props);

        Path pem = Path.of(pemFilePath);

        EnableBankingClient c = new EnableBankingClient(appId, pem);

        var lst = c.findAspsps("DE", "ING");
        String aspsp = lst.get(0);   // ggf. manuell den richtigen wählen
        if (lst.size() > 1) {
            IntStream.range(0, lst.size())
                    .mapToObj(i -> "#" + i + ": " + lst.get(i))
                    .forEach(System.out::println);
            System.out.println("Bitte die Nummer des gewünschten ASPSP hier eingeben:");
            int idx = Integer.parseInt(IO.readln().trim());
            aspsp = lst.get(idx);
        }

        String url = c.startAuthorization(aspsp, redirect, 90);
        System.out.println("Im Browser öffnen und bei der ING freigeben:\n" + url);
        System.out.println("Danach die komplette URL aus der Adresszeile (mit ?code=...) hier einfügen:");

        String redirected = IO.readln().trim();
        String code = queryParam(URI.create(redirected).getRawQuery(), "code");

        JsonNode session = c.createSession(code);
        System.out.println("session_id = " + session.path("session_id").asText());

        for (JsonNode acc : session.path("accounts")) {
            String uid = acc.path("uid").asText();
            System.out.println("\nKonto " + acc.path("account_id").path("iban").asText() + " (uid " + uid + ")");
            System.out.println(c.fetchBalances(uid).toPrettyString());

            for (JsonNode t : c.fetchTransactions(uid, LocalDate.now().minusDays(30))) {
                String sign = "DBIT".equals(t.path("credit_debit_indicator").asText()) ? "-" : "+";
                String party = "DBIT".equals(t.path("credit_debit_indicator").asText())
                        ? t.path("creditor").path("name").asText()
                        : t.path("debtor").path("name").asText();
                System.out.printf("%s  %s%s %s  %s  %s%n",
                        t.path("booking_date").asText(),
                        sign, t.path("transaction_amount").path("amount").asText(),
                        t.path("transaction_amount").path("currency").asText(),
                        party,
                        String.join(" ", json(t.path("remittance_information"))));
            }
        }
    }

    private static List<String> json(JsonNode arr) {
        List<String> out = new ArrayList<>();
        arr.forEach(n -> out.add(n.asText()));
        return out;
    }

    private static String queryParam(String rawQuery, String key) {
        for (String p : rawQuery.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) {
                return URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
            }
        }
        throw new IllegalArgumentException("Parameter '" + key + "' nicht gefunden");
    }
}