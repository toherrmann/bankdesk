package de.bankdesk.bank.fints;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.TransferOrder;
import de.bankdesk.bank.TransferResult;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.BankInfo;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.passport.AbstractHBCIPassport;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Saldo;
import org.kapott.hbci.structures.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * FinTS-Anbindung auf Basis von hbci4j (com.github.hbci4j:hbci4j-core), aufgebaut nach dem
 * offiziellen Beispiel {@code org.kapott.hbci.examples.UmsatzAbrufPinTan}. Aktiv nur mit dem
 * Spring-Profil {@code fints}, sonst läuft die Mock-Bank.
 *
 * <p>Konten, Salden und Umsätze (MT940) sind gegen echte Banken geprüft (DKB, Deutsche Bank, Commerzbank, flatex,
 * 01.12.2026), ebenso die Freigabe per pushTAN, photoTAN und BestSign; Überweisungen und
 * Empfängerprüfung noch nicht. Mit "UNGEPRÜFT"
 * markierte Stellen beruhen weiter auf Annahmen, mit "GEPRÜFT" markierte sind bestätigt.
 * Die Produktregistrierung der Deutschen Kreditwirtschaft kommt aus
 * {@code bankdesk.fints.product-id} (lokal konfiguriert, nicht im Repository); fehlt sie, nutzt
 * hbci4j seine eigene Test-Registrierung und warnt beim Start.
 */
@Slf4j
@Service
@Profile("fints")
public class FinTsBankConnector implements BankConnector {

    private final BankInteraction interaction;
    private final String productId;
    private final String productVersion;
    private final Path passportDir;

    /**
     * @param productId      Registrierungsnummer bei der Deutschen Kreditwirtschaft (leer = Test-Registrierung von hbci4j)
     * @param productVersion Produktversion, die an die Bank gemeldet wird (FinTS: höchstens 5 Zeichen)
     * @param passportDir    Ordner der Passport-Dateien
     */
    public FinTsBankConnector(BankInteraction interaction,
                              @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.product-id:}") String productId,
                              @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.product-version:0.1}") String productVersion,
                              @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.passport-dir:data/passports}") String passportDir) {
        this.interaction = interaction;
        this.productId = productId == null ? "" : productId.trim();
        this.productVersion = productVersion == null ? "" : productVersion.trim();
        this.passportDir = Path.of(passportDir);
        if (this.productId.isEmpty()) {
            log.warn("Keine FinTS-Produktregistrierung konfiguriert (bankdesk.fints.product-id); "
                    + "hbci4j verwendet seine Test-Registrierung.");
        } else {
            log.info("FinTS-Produktregistrierung ist konfiguriert.");
        }
    }

    @Override
    public SyncResult synchronize(BankLogin login, BankEndpoint endpoint, SyncRequest request) {
        return inSession(login, endpoint, false, (handle, passport, callback) -> {
            List<String> warnings = new ArrayList<>();
            Map<Konto, HBCIJob<?>> balanceJobs = new LinkedHashMap<>();
            Map<Konto, HBCIJob<?>> bookingJobs = new LinkedHashMap<>();
            // Für das Log: wie die Umsätze angefordert wurden (Zeitraum, Startdatum)
            Map<Konto, String> bookingRequests = new LinkedHashMap<>();
            boolean fullHistory = false;

            List<Konto> accounts = new ArrayList<>();
            Konto[] known = passport.getAccounts();
            for (Konto konto : known == null ? new Konto[0] : known) {
                if (normalizeIban(konto.iban).isEmpty()) {
                    // z. B. Depots oder Kreditkarten ohne IBAN; werden (noch) nicht unterstützt
                    warnings.add("Konto " + konto.number + " ohne IBAN wurde übersprungen.");
                    continue;
                }
                accounts.add(konto);
                if (!completeBic(konto, FinTsBankConnector::bicFromBankList)) {
                    warnings.add("Für Konto " + normalizeIban(konto.iban) + " ist keine BIC bekannt; "
                            + "Saldo und Umsätze wurden nicht abgerufen.");
                    continue;
                }
                // GEPRÜFT (flatex, 01.12.2026): Nicht erlaubte Geschäftsvorfälle beantwortet die Bank
                // je Konto im Job-Ergebnis (z. B. Saldo6 mit 9380 "Benutzer hat keine Auftragsberechtigung"),
                // die Sitzung läuft weiter; das Konto wird ohne Saldo und mit Hinweis übernommen.
                if (request.balances()) {
                    HBCIJob<?> job = handle.newJob("SaldoReq");
                    job.setParam("my", konto);
                    job.addToQueue();
                    balanceJobs.put(konto, job);
                }
                if (request.bookings()) {
                    HBCIJob<?> job = handle.newJob("KUmsAll");
                    job.setParam("my", konto);
                    LocalDate since = request.sinceFor(normalizeIban(konto.iban));
                    String timerange = job.getJobRestrictions() == null ? null
                            : job.getJobRestrictions().getProperty("timerange");
                    boolean full = since == null;
                    fullHistory |= full;
                    if (full) {
                        since = earliestAvailable(job.getJobRestrictions(), LocalDate.now());
                    }
                    if (since != null) {
                        job.setParam("startdate", Date.valueOf(since));
                    }
                    job.addToQueue();
                    bookingJobs.put(konto, job);
                    bookingRequests.put(konto, (full ? "gesamte Historie" : "ab letztem Buchungstag")
                            + ", Speicherzeitraum laut BPD " + (timerange == null || timerange.isBlank()
                            ? "ohne Angabe" : timerange.trim() + " Tage")
                            + ", Startdatum " + (since == null ? "ohne" : since));
                }
            }

            if (!balanceJobs.isEmpty() || !bookingJobs.isEmpty()) {
                // Ältere Umsätze als 90 Tage geben Banken nach PSD2 nur mit TAN zum Abruf selbst heraus.
                // hbci4j schickt die TAN nur mit, wenn die BPD den Auftrag als TAN-pflichtig melden; bei der
                // gesamten Historie wird das für den Umsatzabruf vorübergehend erzwungen.
                // UNGEPRÜFT (gegen echte Bank): ob die Bank das annimmt und dann ältere Umsätze liefert.
                // Beobachtet (Commerzbank, 06.12.2026): ohne TAN zum Abruf nur 90 Tage, per MT940 wie
                // per CAMT, ohne Hinweis, obwohl die BPD 180 Tage angeben.
                Properties bpd = fullHistory ? passport.getBPD() : null;
                Map<String, String> forced = bpd == null ? Map.of() : forceTan(bpd, KUMS_SEGMENT);
                if (fullHistory) {
                    log.info("Umsatzabruf: TAN-Pflicht laut BPD {}; {}.", tanRequirement(bpd, KUMS_SEGMENT),
                            forced.isEmpty() ? "nichts geändert" : "für diesen Abruf erzwungen");
                }
                HBCIExecStatus status;
                try {
                    status = handle.execute();
                } finally {
                    if (!forced.isEmpty()) {
                        // hbci4j speichert die Passport-Datei schon bei der Dialog-Eröffnung; ohne
                        // Zurücksetzen bliebe der Umsatzabruf dauerhaft TAN-pflichtig. Hat die Bank
                        // dabei neue BPD geschickt, ersetzen sie das geänderte Objekt und gelten unverändert.
                        restore(bpd, forced);
                        passport.saveChanges();
                    }
                }
                boolean anyOk = balanceJobs.values().stream().anyMatch(j -> j.getJobResult().isOK())
                        || bookingJobs.values().stream().anyMatch(j -> j.getJobResult().isOK());
                if (!status.isOK() && !anyOk) {
                    throw new IllegalStateException("Abruf fehlgeschlagen: " + status.getErrorString());
                }
            }

            List<AccountData> result = new ArrayList<>();
            for (Konto konto : accounts) {
                String iban = normalizeIban(konto.iban);
                BalanceData balance = null;
                HBCIJob<?> balanceJob = balanceJobs.get(konto);
                if (balanceJob != null) {
                    balance = mapBalance(balanceJob.getJobResult(), iban, warnings);
                }
                List<BookingData> bookings = null;
                HBCIJob<?> bookingJob = bookingJobs.get(konto);
                if (bookingJob != null) {
                    bookings = mapBookings(bookingJob.getJobResult(), iban, warnings);
                    // Zur Diagnose unvollständiger Historien (z. B. nur 90 Tage): Anfrage, Antwort und
                    // Hinweise der Bank. Keine PIN, TAN oder Benutzerkennung; Rückmeldungen enthalten keine.
                    log.info("Umsatzabruf {}: {}; geliefert: {}; Hinweise der Bank: {}.", iban,
                            bookingRequests.get(konto), describePeriod(bookings),
                            bankNotes(warningsOf(bookingJob.getJobResult())));
                }
                result.add(new AccountData(iban, normalizeBlank(konto.bic), normalizeBlank(konto.type),
                        normalizeBlank(konto.acctype), normalizeBlank(konto.curr),
                        normalizeBlank(joinNotBlank(konto.name, konto.name2)), balance, bookings));
            }
            return new SyncResult(result, warnings, callback.chosenTanMethod());
        });
    }

    @Override
    public TransferResult transfer(BankLogin login, BankEndpoint endpoint, TransferOrder order) {
        return inSession(login, endpoint, true, (handle, passport, callback) -> {
            Konto source = findAccount(passport, order.sourceIban());

            Konto recipient = new Konto();
            recipient.iban = order.recipientIban();
            recipient.bic = order.recipientBic();
            recipient.name = order.recipientName();

            // UNGEPRÜFT (gegen echte Bank): Parameternamen src, dst, btg, usage, date. In den Quellen von
            // hbci4j 4.1.8 nachgelesen: GVUebSEPA (addConstraint "src.*", "dst.*", "btg.*", "usage")
            // und GVTermUebSEPA ("date") verwenden genau diese Namen.
            // Die Empfängerprüfung (VoP) fügt hbci4j selbst ein, das Ergebnis kommt über den Callback.
            HBCIJob<?> job = handle.newJob(order.executionDate() == null ? "UebSEPA" : "TermUebSEPA");
            job.setParam("src", source);
            job.setParam("dst", recipient);
            job.setParam("btg", new Value(order.amount(), order.currency()));
            if (order.purpose() != null && !order.purpose().isBlank()) {
                job.setParam("usage", order.purpose());
            }
            if (order.executionDate() != null) {
                job.setParam("date", Date.valueOf(order.executionDate()));
            }
            job.addToQueue();

            HBCIExecStatus status = handle.execute();
            HBCIJobResult result = job.getJobResult();
            if (!status.isOK() || !result.isOK()) {
                String detail = result.getJobStatus().getErrorString();
                throw new IllegalStateException("Überweisung abgelehnt: "
                        + (detail == null || detail.isBlank() ? status.getErrorString() : detail));
            }
            String message = java.util.Arrays.stream(result.getJobStatus().getRetVals())
                    .map(Object::toString).reduce((a, b) -> a + "; " + b).orElse("Auftrag angenommen.");
            return new TransferResult(message, callback.chosenTanMethod());
        });
    }

    @Override
    public void deleteLocalData(String bankCode, String userId) {
        try {
            Files.deleteIfExists(passportPath(bankCode, userId));
        } catch (IOException e) {
            throw new IllegalStateException("Passport-Datei konnte nicht gelöscht werden.", e);
        }
    }

    // ---- Sitzung --------------------------------------------------------------------------

    @FunctionalInterface
    private interface SessionWork<T> {
        T run(HBCIHandler handle, HBCIPassport passport, BankDeskHbciCallback callback) throws Exception;
    }

    /**
     * Baut eine Sitzung auf (Passport laden, Verbindung herstellen), führt {@code work} aus und
     * schließt die Sitzung wieder. PIN und TAN kommen über den Callback.
     */
    private <T> T inSession(BankLogin login, BankEndpoint endpoint, boolean transfer, SessionWork<T> work) {
        return inOwnThreadGroup(() -> {
            // hbci4j verwaltet seinen Zustand pro ThreadGroup (siehe inOwnThreadGroup).
            BankDeskHbciCallback callback = new BankDeskHbciCallback(login, interaction, transfer);
            HBCIUtils.init(kernelParameters(), callback);
            HBCIUtils.setParam("client.passport.default", "PinTan");
            HBCIUtils.setParam("client.passport.PinTan.init", "1");

            HBCIPassport passport = null;
            HBCIHandler handle = null;
            try {
                passport = loadPassport(login);
                passport.setCountry("DE");
                passport.setHost(hostAndPath(endpoint.fintsUrl()));
                passport.setPort(portOf(endpoint.fintsUrl()));
                passport.setFilterType("Base64");

                // Der Konstruktor baut die Verbindung auf.
                // Nur die BLZ, nicht die Benutzerkennung (Teil der Zugangsdaten).
                log.info("FinTS-Sitzung mit BLZ {} ({}).", login.bankCode(), transfer ? "Überweisung" : "Abruf");
                handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport);
                return work.run(handle, passport, callback);
            } catch (RuntimeException e) {
                // UNGEPRÜFT (gegen echte Bank): ob WRONG_PIN nur beim Dialogaufbau kommt (dann ist bei
                // einer Überweisung noch nichts ausgeführt) und die Sitzung danach mit einer Exception endet.
                if (callback.pinRejected() && !containsWrongPin(e)) {
                    throw new WrongPinException(PIN_REJECTED);
                }
                throw e;
            } finally {
                if (handle != null) {
                    handle.close(); // schließt auch den Passport
                } else if (passport != null) {
                    passport.close();
                }
            }
        });
    }

    /**
     * Kernel-Parameter für {@code HBCIUtils.init}. Die Produktregistrierung muss schon hier gesetzt
     * sein, weil hbci4j in {@code init} prüft, ob seine Test-Registrierung verwendet wird.
     */
    Properties kernelParameters() {
        Properties properties = new Properties();
        if (!productId.isEmpty()) {
            properties.setProperty("client.product.name", productId);
            if (!productVersion.isEmpty()) {
                properties.setProperty("client.product.version", productVersion);
            }
        }
        return properties;
    }

    /**
     * Lädt die Passport-Datei oder legt sie neu an. Sie ist mit der PIN verschlüsselt: Lässt sich
     * eine vorhandene Datei nicht öffnen, war fast immer die PIN falsch oder sie wurde mit einer
     * anderen PIN angelegt. Das fällt hier lokal auf, ohne dass ein Fehlversuch bei der Bank zählt.
     */
    private HBCIPassport loadPassport(BankLogin login) {
        File file = passportFile(login);
        boolean existed = file.isFile();
        try {
            return AbstractHBCIPassport.getInstance(file);
        } catch (RuntimeException e) {
            if (!existed || containsCancel(e)) {
                throw e;
            }
            // Nur der Typ, die Meldungen könnten Dateiinhalte enthalten.
            log.warn("Passport-Datei {} ließ sich nicht öffnen ({}).", file.getName(), e.getClass().getSimpleName());
            throw new WrongPinException(PASSPORT_UNREADABLE);
        }
    }

    /** Meldung, wenn sich die Passport-Datei nicht öffnen lässt (für die Oberfläche). */
    static final String PASSPORT_UNREADABLE = "Die lokalen Bankdaten dieses Zugangs ließen sich nicht öffnen. "
            + "Meist ist die PIN falsch. Bitte die PIN prüfen und es erneut versuchen; bei der Bank wurde "
            + "dabei noch nichts gesendet. Stimmt die PIN sicher (z. B. nach einer PIN-Änderung bei der Bank), "
            + "unter „Bank-Zugänge“ mit „Lokale Daten zurücksetzen“ neu anlegen lassen.";

    /** Meldung, wenn die Bank die PIN abgelehnt hat (für die Oberfläche). */
    static final String PIN_REJECTED = "Die Bank hat die PIN abgelehnt. Bitte die PIN prüfen; nach mehreren "
            + "Fehlversuchen sperrt die Bank den Zugang.";

    private static boolean containsWrongPin(Throwable error) {
        for (Throwable c = error; c != null; c = c.getCause()) {
            if (c instanceof WrongPinException) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsCancel(Throwable error) {
        for (Throwable c = error; c != null; c = c.getCause()) {
            if (c instanceof UserCancelledException) {
                return true;
            }
        }
        return false;
    }

    /**
     * hbci4j initialisiert sich pro ThreadGroup. Jede Sitzung läuft deshalb in einem eigenen
     * Thread mit eigener ThreadGroup, damit wiederholte Aufrufe sich nicht stören
     * (der Aufrufer wartet auf das Ergebnis).
     */
    private static <T> T inOwnThreadGroup(Callable<T> work) {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        ThreadGroup group = new ThreadGroup("hbci-session-" + System.nanoTime());
        Thread worker = new Thread(group, () -> {
            try {
                result.set(work.call());
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "hbci-worker");
        worker.setDaemon(true);
        worker.start();

        try {
            worker.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("FinTS-Verbindung wurde unterbrochen.", e);
        }

        if (failure.get() != null) {
            throw toFailure(failure.get());
        }
        return result.get();
    }

    private static RuntimeException toFailure(Throwable error) {
        for (Throwable c = error; c != null; c = c.getCause()) {
            if (c instanceof UserCancelledException cancelled) {
                return cancelled;
            }
            if (c instanceof WrongPinException wrongPin) {
                return wrongPin;
            }
        }
        if (error instanceof IllegalStateException state && error.getCause() == null) {
            return state; // eigene Meldung, z. B. "Überweisung abgelehnt: …"
        }
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
        if (root != error && root.getMessage() != null && !message.contains(root.getMessage())) {
            message += " (" + root.getMessage() + ")";
        }
        return new IllegalStateException("FinTS-Verbindung fehlgeschlagen: " + message, error);
    }

    // ---- Abbildung ------------------------------------------------------------------------

    private static BalanceData mapBalance(HBCIJobResult jobResult, String iban, List<String> warnings) {
        if (!(jobResult instanceof GVRSaldoReq result) || !result.isOK()) {
            warnings.add(withBankMessage("Saldo für " + iban + " konnte nicht abgerufen werden", errorsOf(jobResult)));
            return null;
        }
        GVRSaldoReq.Info[] entries = result.getEntries();
        if (entries == null || entries.length == 0 || entries[0].ready == null) {
            warnings.add("Die Bank hat für " + iban + " keinen Saldo geliefert.");
            return null;
        }
        Saldo saldo = entries[0].ready;
        if (saldo.value == null) {
            return null;
        }
        return new BalanceData(saldo.value.getBigDecimalValue(), normalizeBlank(saldo.value.getCurr()),
                toLocalDateTime(saldo.timestamp));
    }

    private static HBCIRetVal[] errorsOf(HBCIJobResult jobResult) {
        return jobResult == null || jobResult.getJobStatus() == null ? null : jobResult.getJobStatus().getErrors();
    }

    /** Segment des Umsatzabrufs (MT940, {@code KUmsAll}). */
    static final String KUMS_SEGMENT = "HKKAZ";

    /**
     * Schlüssel der BPD (Parameter der PIN/TAN-Geschäftsvorfälle, {@code HIPINS}), der für das Segment
     * angibt, ob eine TAN nötig ist ({@code needtan}: "J"/"N"); gesucht wie in
     * {@code AbstractPinTanPassport.getPinTanInfo}. Ohne Eintrag {@code null}.
     */
    static String needTanKey(Properties bpd, String segcode) {
        for (String key : bpd.stringPropertyNames()) {
            if (key.startsWith("Params") && key.substring(key.indexOf('.') + 1).startsWith("PinTanPar")
                    && key.contains(".ParPinTan.PinTanGV") && key.endsWith(".segcode")
                    && segcode.equals(bpd.getProperty(key))) {
                return key.substring(0, key.length() - "segcode".length()) + "needtan";
            }
        }
        return null;
    }

    /** TAN-Pflicht des Segments laut BPD ("J", "N") oder "ohne Angabe". */
    static String tanRequirement(Properties bpd, String segcode) {
        String key = bpd == null ? null : needTanKey(bpd, segcode);
        String value = key == null ? null : bpd.getProperty(key);
        return value == null || value.isBlank() ? "ohne Angabe" : value;
    }

    /**
     * Meldet das Segment in den BPD als TAN-pflichtig. Liefert die geänderten Schlüssel mit ihren alten
     * Werten (für {@link #restore}); leer, wenn es schon TAN-pflichtig ist oder keinen Eintrag hat.
     */
    static Map<String, String> forceTan(Properties bpd, String segcode) {
        String key = needTanKey(bpd, segcode);
        if (key == null || "J".equals(bpd.getProperty(key))) {
            return Map.of();
        }
        Map<String, String> original = Map.of(key, bpd.getProperty(key, ""));
        bpd.setProperty(key, "J");
        return original;
    }

    /** Setzt die von {@link #forceTan} geänderten Werte zurück. */
    static void restore(Properties bpd, Map<String, String> original) {
        if (bpd != null) {
            original.forEach(bpd::setProperty);
        }
    }

    /** Hinweise (3xxx) zu einem Auftrag und zur ganzen Nachricht. */
    private static HBCIRetVal[] warningsOf(HBCIJobResult jobResult) {
        List<HBCIRetVal> result = new ArrayList<>();
        if (jobResult != null && jobResult.getJobStatus() != null) {
            result.addAll(List.of(jobResult.getJobStatus().getWarnings()));
        }
        if (jobResult != null && jobResult.getGlobStatus() != null) {
            result.addAll(List.of(jobResult.getGlobStatus().getWarnings()));
        }
        return result.toArray(HBCIRetVal[]::new);
    }

    /** Hinweise der Bank ohne Doppelte, z. B. "3076 Keine starke Authentifizierung erforderlich."; sonst "keine". */
    static String bankNotes(HBCIRetVal[] notes) {
        List<String> messages = new ArrayList<>();
        if (notes != null) {
            for (HBCIRetVal note : notes) {
                String message = (note.code + " " + (note.text == null ? "" : note.text.trim())).trim();
                if (!messages.contains(message)) {
                    messages.add(message);
                }
            }
        }
        return messages.isEmpty() ? "keine" : String.join("; ", messages);
    }

    /** Anzahl und Zeitraum gelieferter Umsätze, z. B. "20 Umsätze vom 2026-09-07 bis 2026-12-05". */
    static String describePeriod(List<BookingData> bookings) {
        if (bookings == null) {
            return "nichts (Fehler)";
        }
        LocalDate first = null;
        LocalDate last = null;
        for (BookingData booking : bookings) {
            LocalDate date = booking.bookingDate();
            if (date != null) {
                first = first == null || date.isBefore(first) ? date : first;
                last = last == null || date.isAfter(last) ? date : last;
            }
        }
        String count = bookings.size() == 1 ? "1 Umsatz" : bookings.size() + " Umsätze";
        return first == null ? count : count + " vom " + first + " bis " + last;
    }

    /** Allgemeine Fehlermeldung "Teilweise fehlerhaft"; nur sinnvoll, wenn es keine genauere gibt. */
    private static final String PARTLY_FAILED = "9050";

    /**
     * Hängt die Fehlermeldungen der Bank (Codes 9xxx, ohne Doppelte) an einen Hinweis an, damit der
     * Grund in der Oberfläche sichtbar ist, z. B. "(Bank: 9380 Benutzer hat keine Auftragsberechtigung.)".
     */
    static String withBankMessage(String text, HBCIRetVal[] errors) {
        List<String> messages = new ArrayList<>();
        if (errors != null) {
            for (HBCIRetVal error : errors) {
                if (!error.isError()) {
                    continue;
                }
                String message = (error.code + " " + (error.text == null ? "" : error.text.trim())).trim();
                if (!messages.contains(message)) {
                    messages.add(message);
                }
            }
        }
        if (messages.size() > 1) {
            messages.removeIf(message -> message.startsWith(PARTLY_FAILED + " "));
        }
        return messages.isEmpty() ? text + "." : text + " (Bank: " + String.join("; ", messages) + ").";
    }

    /**
     * Frühester Tag, für den die Bank Umsätze vorhält: laut BPD ({@code ParKUmsZeit.timerange},
     * Speicherzeitraum in Tagen) heute minus Zeitraum, heute mitgezählt. Ohne Angabe {@code null};
     * dann bleibt das Startdatum leer, und die Bank liefert laut FinTS-Spezifikation alle
     * vorhandenen Umsätze.
     *
     * <p>GEPRÜFT (Commerzbank, 06.12.2026): BPD-Speicherzeitraum 180 Tage, das Startdatum am Rand
     * (heute minus 179 Tage) nimmt die Bank ohne Fehler oder Hinweis an, liefert ohne TAN zum Abruf aber
     * nur die letzten 90 Tage (MT940 wie CAMT), obwohl ältere Umsätze vorhanden sind.
     *
     * <p>UNGEPRÜFT (gegen echte Bank): ob Banken ohne Startdatum wirklich alles liefern.
     */
    static LocalDate earliestAvailable(Properties restrictions, LocalDate today) {
        String timerange = restrictions == null ? null : restrictions.getProperty("timerange");
        if (timerange == null || timerange.isBlank()) {
            return null;
        }
        try {
            int days = Integer.parseInt(timerange.trim());
            return days > 0 ? today.minusDays(days - 1L) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static List<BookingData> mapBookings(HBCIJobResult jobResult, String iban, List<String> warnings) {
        if (!(jobResult instanceof GVRKUms result) || !result.isOK()) {
            warnings.add(withBankMessage("Umsätze für " + iban + " konnten nicht abgerufen werden",
                    errorsOf(jobResult)));
            return null;
        }
        List<BookingData> bookings = new ArrayList<>();
        // Nur gebuchte Umsätze; vorgemerkte (getFlatDataUnbooked) ändern sich bis zur Buchung noch.
        for (GVRKUms.UmsLine line : result.getFlatData()) {
            bookings.add(mapBooking(line));
        }
        return bookings;
    }

    private static BookingData mapBooking(GVRKUms.UmsLine line) {
        String counterparty = null;
        String counterpartyIban = null;
        if (line.other != null) {
            String name = joinNotBlank(line.other.name, line.other.name2);
            counterpartyIban = normalizeBlank(line.other.iban);
            counterparty = name.isBlank() ? firstNotBlank(line.other.iban, line.other.number) : name;
        }

        String purpose = joinUsage(line.usage);
        if (purpose.isEmpty()) {
            purpose = firstNotBlank(line.text, line.additional);
        }

        Value value = line.value;
        // UNGEPRÜFT: line.id ist nur bei CAMT-Abrufen gesetzt; ob sie stabil ist, ist offen.
        return new BookingData(
                toLocalDate(line.bdate != null ? line.bdate : line.valuta),
                toLocalDate(line.valuta),
                value == null ? null : value.getBigDecimalValue(),
                value == null ? null : normalizeBlank(value.getCurr()),
                normalizeBlank(counterparty),
                counterpartyIban == null ? null : normalizeIban(counterpartyIban),
                normalizeBlank(purpose),
                normalizeBlank(line.id));
    }

    private static Konto findAccount(HBCIPassport passport, String iban) {
        Konto[] accounts = passport.getAccounts();
        String normalizedIban = normalizeIban(iban);
        if (accounts != null) {
            for (Konto account : accounts) {
                if (normalizeIban(account.iban).equals(normalizedIban)) {
                    if (!completeBic(account, FinTsBankConnector::bicFromBankList)) {
                        throw new IllegalStateException("Für das Auftraggeberkonto " + iban
                                + " ist keine BIC bekannt.");
                    }
                    return account;
                }
            }
        }
        throw new IllegalArgumentException("Konto mit IBAN " + iban + " wurde im FinTS-Zugang nicht gefunden.");
    }

    /**
     * Ergänzt eine fehlende BIC. SEPA-Geschäftsvorfälle ({@code SaldoReq} ab Version 7, {@code KUmsAll},
     * {@code UebSEPA}) verlangen {@code my.bic} bzw. {@code src.bic}; die Kontoliste aus den UPD enthält sie
     * aber nicht bei jeder Bank. GEPRÜFT (DKB, 01.12.2026): UPD ohne BIC, der Abruf brach mit
     * "Property my.bic wurde nicht gesetzt" ab. Die BLZ kommt bevorzugt aus der deutschen IBAN,
     * sonst aus dem Konto.
     *
     * @return {@code true}, wenn das Konto danach eine BIC hat
     */
    static boolean completeBic(Konto konto, Function<String, String> bicForBankCode) {
        if (normalizeBlank(konto.bic) != null) {
            return true;
        }
        String iban = normalizeIban(konto.iban);
        String bankCode = iban.startsWith("DE") && iban.length() == 22 ? iban.substring(4, 12) : normalizeBlank(konto.blz);
        if (bankCode == null) {
            return false;
        }
        String bic = normalizeBlank(bicForBankCode.apply(bankCode));
        if (bic == null) {
            return false;
        }
        konto.bic = bic;
        log.info("BIC für BLZ {} aus der Bankliste ergänzt.", bankCode);
        return true;
    }

    /** BIC aus der Bankliste von hbci4j; nur innerhalb einer Sitzung nutzbar (nach {@code HBCIUtils.init}). */
    private static String bicFromBankList(String bankCode) {
        BankInfo info = HBCIUtils.getBankInfo(bankCode);
        return info == null ? null : info.getBic();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    private static LocalDate toLocalDate(java.util.Date date) {
        if (date == null) {
            return null;
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static LocalDateTime toLocalDateTime(java.util.Date date) {
        if (date == null) {
            return null;
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

    private static String joinNotBlank(String first, String second) {
        String firstPart = normalizeBlank(first);
        String secondPart = normalizeBlank(second);
        if (firstPart == null) {
            return secondPart == null ? "" : secondPart;
        }
        if (secondPart == null) {
            return firstPart;
        }
        return firstPart + " " + secondPart;
    }

    private static String firstNotBlank(String first, String second) {
        String firstPart = normalizeBlank(first);
        if (firstPart != null) {
            return firstPart;
        }
        return normalizeBlank(second);
    }

    private static String joinUsage(List<String> usageLines) {
        if (usageLines == null || usageLines.isEmpty()) {
            return "";
        }
        StringBuilder purpose = new StringBuilder();
        for (String line : usageLines) {
            String normalized = normalizeBlank(line);
            if (normalized == null) {
                continue;
            }
            if (!purpose.isEmpty()) {
                purpose.append(' ');
            }
            purpose.append(normalized);
        }
        return purpose.toString();
    }

    private static String normalizeIban(String iban) {
        if (iban == null) {
            return "";
        }
        return iban.replace(" ", "").toUpperCase(Locale.ROOT);
    }

    private static String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Eine Passport-Datei je Bank und Benutzer, standardmäßig unter ./data/passports (steht in .gitignore). */
    private File passportFile(BankLogin login) {
        try {
            Files.createDirectories(passportDir);
        } catch (IOException e) {
            throw new IllegalStateException("Passport-Ordner konnte nicht angelegt werden: " + passportDir, e);
        }
        return passportPath(login.bankCode(), login.userId()).toFile();
    }

    Path passportPath(String bankCode, String userId) {
        String name = bankCode + "_" + userId.replaceAll("[^A-Za-z0-9._-]", "_") + ".dat";
        return passportDir.resolve(name);
    }

    /**
     * GEPRÜFT (DKB, Deutsche Bank, Commerzbank, flatex, 01.12.2026): {@code setHost} erwartet Host plus Pfad ohne
     * "https://". In den Quellen von hbci4j 4.1.8 nachgelesen: {@code CommPinTan} trennt den Wert am ersten "/"
     * in Host und Pfad und baut daraus mit {@code new URL("https", host, port, path)} die Adresse.
     */
    private static String hostAndPath(String fintsUrl) {
        URI uri = parse(fintsUrl);
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        String result = uri.getHost() + path;
        return result.endsWith("/") ? result.substring(0, result.length() - 1) : result;
    }

    private static int portOf(String fintsUrl) {
        int port = parse(fintsUrl).getPort();
        return port == -1 ? 443 : port;
    }

    private static URI parse(String fintsUrl) {
        try {
            URI uri = new URI(fintsUrl.trim());
            if (uri.getHost() == null) {
                throw new IllegalArgumentException("Ungültige FinTS-URL: " + fintsUrl);
            }
            return uri;
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Ungültige FinTS-URL: " + fintsUrl, e);
        }
    }
}
