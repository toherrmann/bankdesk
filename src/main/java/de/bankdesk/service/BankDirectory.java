package de.bankdesk.service;

import de.bankdesk.domain.Ibans;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * Bankliste zum Vorschlagen von Bankname und FinTS-URL anhand der BLZ, wie in Hibiscus. Quelle ist
 * die Datei {@code blz.properties} aus dem hbci4j-Jar. Sie wird direkt gelesen und nicht über
 * {@code HBCIUtils.getBankInfo}, weil das {@code HBCIUtils.init} und den globalen Zustand von
 * hbci4j voraussetzt; so funktioniert die Liste auch mit der Mock-Bank.
 *
 * <p>Die URLs stammen aus dem Stand der hbci4j-Version und sind nicht garantiert aktuell; sie
 * werden deshalb nur vorgeschlagen.
 */
@Slf4j
@Service
public class BankDirectory {

    private static final String RESOURCE = "/blz.properties";

    private final Reader source;
    private Map<String, BankDirectoryEntry> entries;

    /** Bankliste aus dem hbci4j-Jar; wird beim ersten Zugriff geladen. */
    public BankDirectory() {
        this(null);
    }

    private BankDirectory(Reader source) {
        this.source = source;
    }

    /** Bankliste aus beliebigen Daten im Format von {@code blz.properties} (für Tests). */
    static BankDirectory of(Reader source) {
        return new BankDirectory(source);
    }

    /** Sucht die Bank zu einer BLZ; Leerzeichen sind erlaubt. Leer, wenn unbekannt oder keine 8 Ziffern. */
    public Optional<BankDirectoryEntry> findByBankCode(String text) {
        String bankCode = text == null ? "" : text.replaceAll("\\s", "");
        if (!bankCode.matches("\\d{8}")) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries().get(bankCode));
    }

    /** BLZ aus einer gültigen deutschen IBAN (Stellen 5–12); leer bei anderem Text. */
    public static Optional<String> bankCodeFromIban(String text) {
        String iban = Ibans.normalize(text);
        if (!iban.startsWith("DE") || !Ibans.isValid(iban)) {
            return Optional.empty();
        }
        return Optional.of(iban.substring(4, 12));
    }

    int size() {
        return entries().size();
    }

    private synchronized Map<String, BankDirectoryEntry> entries() {
        if (entries == null) {
            entries = source != null ? parse(source) : loadFromClasspath();
        }
        return entries;
    }

    private static Map<String, BankDirectoryEntry> loadFromClasspath() {
        try (InputStream in = BankDirectory.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                log.warn("Bankliste {} nicht gefunden; FinTS-URLs werden nicht vorgeschlagen.", RESOURCE);
                return Map.of();
            }
            Map<String, BankDirectoryEntry> result = parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            log.info("Bankliste geladen: {} Banken.", result.size());
            return result;
        } catch (IOException e) {
            log.warn("Bankliste {} konnte nicht gelesen werden; FinTS-URLs werden nicht vorgeschlagen.", RESOURCE, e);
            return Map.of();
        }
    }

    /** Format je Eintrag: {@code BLZ=Name|Ort|BIC|Prüfziffer|RDH-Host|PIN/TAN-URL|RDH-Version|PIN/TAN-Version}. */
    private static Map<String, BankDirectoryEntry> parse(Reader reader) {
        Properties properties = new Properties();
        try (reader) {
            properties.load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException("Bankliste konnte nicht gelesen werden.", e);
        }
        Map<String, BankDirectoryEntry> result = new HashMap<>();
        for (String bankCode : properties.stringPropertyNames()) {
            String[] columns = properties.getProperty(bankCode).split("\\|", -1);
            result.put(bankCode, new BankDirectoryEntry(bankCode, column(columns, 0), column(columns, 1),
                    column(columns, 2), column(columns, 5)));
        }
        return Map.copyOf(result);
    }

    private static String column(String[] columns, int index) {
        if (index >= columns.length) {
            return null;
        }
        String value = columns[index].trim();
        return value.isEmpty() ? null : value;
    }
}
