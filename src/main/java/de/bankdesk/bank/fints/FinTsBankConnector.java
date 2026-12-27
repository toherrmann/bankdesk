package de.bankdesk.bank.fints;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.AccountOrders;
import de.bankdesk.bank.AccountStatements;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.StatementRequest;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.OrderResult;
import de.bankdesk.bank.OrdersResult;
import de.bankdesk.bank.ScheduledTransferData;
import de.bankdesk.bank.StandingOrderData;
import de.bankdesk.bank.StandingOrderOrder;
import de.bankdesk.bank.StatementData;
import de.bankdesk.bank.StatementsResult;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.TransferOrder;
import de.bankdesk.bank.TransferResult;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import org.kapott.hbci.GV.GVKontoauszugKette;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV_Result.GVRDauerEdit;
import org.kapott.hbci.GV_Result.GVRDauerList;
import org.kapott.hbci.GV_Result.GVRDauerNew;
import org.kapott.hbci.GV_Result.GVRInstUebSEPA;
import org.kapott.hbci.GV_Result.GVRKontoauszug;
import org.kapott.hbci.GV_Result.GVRTermUebList;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.status.HBCIMsgStatus;
import org.kapott.hbci.exceptions.ProcessException;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.GV_Result.GVRWPDepotList;
import org.kapott.hbci.GV_Result.GVRWPDepotUms;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.BankInfo;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.passport.AbstractHBCIPassport;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.passport.HBCIPassportInternal;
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
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.TreeSet;
import java.util.Set;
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
    private boolean segmentProbe;

    /** Ordner der erweiterten hbci4j-Syntax im Classpath (Gradle-Aufgabe kartenSyntax). */
    static final String CARD_SYNTAX_PATH = "bankdesk/hbci/";

    /** hbci4j-Job für Kreditkartenumsätze nach G112 ({@code org.kapott.hbci.GV.GVKartenUmsatz}). */
    static final String CARD_BOOKINGS_JOB = "KartenUmsatz";

    /**
     * @param productId      Registrierungsnummer bei der Deutschen Kreditwirtschaft (leer = Test-Registrierung von hbci4j)
     * @param productVersion Produktversion, die an die Bank gemeldet wird (FinTS: höchstens 5 Zeichen)
     * @param passportDir    Ordner der Passport-Dateien
     */
    public FinTsBankConnector(BankInteraction interaction,
                              @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.product-id:}") String productId,
                              @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.product-version:0.1}") String productVersion,
                              @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.passport-dir:${bankdesk.home:.}/data/passports}") String passportDir) {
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

            List<Konto> accounts = new ArrayList<>();
            List<Konto> cards = new ArrayList<>();
            Map<Konto, HBCIJob<?>> cardJobs = new LinkedHashMap<>();
            List<Konto> depots = new ArrayList<>();
            Map<Konto, HBCIJob<?>> depotListJobs = new LinkedHashMap<>();
            Map<Konto, HBCIJob<?>> depotTransactionJobs = new LinkedHashMap<>();
            Konto[] known = passport.getAccounts();
            Set<String> sharedIbans = sharedIbans(known);
            for (Konto konto : known == null ? new Konto[0] : known) {
                if (isDepot(konto)) {
                    depots.add(konto);
                    queueDepotJobs(handle, konto, depotIban(konto, sharedIbans), request, depotListJobs,
                            depotTransactionJobs, warnings);
                    continue;
                }
                if (normalizeIban(konto.iban).isEmpty()) {
                    if (isCardWithStatements(konto)) {
                        cards.add(konto);
                        if (request.bookings()) {
                            cardJobs.put(konto, cardBookingsJob(handle, konto, request));
                        }
                    } else {
                        skipWithoutIban(konto, warnings);
                    }
                    continue;
                }
                // GEPRÜFT (flatex, 06.12.2026): Für das Depot (mit IBAN) meldet die Bank in den UPD nur
                // Depot-Geschäftsvorfälle (u. a. HKWPD, HKWDU), weder HKSAL noch HKKAZ; vorher kam für
                // beide 9380. Ohne Liste der Bank (allowedGVs null) wird wie bisher alles versucht.
                boolean balanceAllowed = allows(konto, BALANCE_SEGMENT);
                boolean bookingsAllowed = allows(konto, BOOKINGS_SEGMENT);
                if (!balanceAllowed || !bookingsAllowed) {
                    log.info("Konto {}: laut UPD erlaubt sind {}.", normalizeIban(konto.iban), konto.allowedGVs);
                }
                if (!balanceAllowed && !bookingsAllowed) {
                    // Konten, deren Saldo und Umsätze die Bank nicht herausgibt, werden nicht übernommen.
                    log.info("Konto {} übersprungen: weder Saldo- noch Umsatzabruf erlaubt.",
                            normalizeIban(konto.iban));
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
                // die Sitzung läuft weiter; ohne passende UPD-Angabe wird das Konto ohne Saldo und mit
                // Hinweis übernommen.
                if (request.balances() && balanceAllowed) {
                    HBCIJob<?> job = handle.newJob("SaldoReq");
                    job.setParam("my", konto);
                    job.addToQueue();
                    balanceJobs.put(konto, job);
                }
                if (request.bookings() && bookingsAllowed) {
                    HBCIJob<?> job = handle.newJob("KUmsAll");
                    job.setParam("my", konto);
                    LocalDate since = request.sinceFor(normalizeIban(konto.iban));
                    String timerange = job.getJobRestrictions() == null ? null
                            : job.getJobRestrictions().getProperty("timerange");
                    boolean full = since == null;
                    if (full) {
                        since = earliestAvailable(job.getJobRestrictions(), LocalDate.now());
                    }
                    if (since != null) {
                        job.setParam("startdate", Date.valueOf(since));
                    }
                    // eingereiht wird erst unten, je in einer eigenen Nachricht (queueSeparately)
                    bookingJobs.put(konto, job);
                    bookingRequests.put(konto, (full ? "gesamte Historie" : "ab letztem Buchungstag")
                            + ", Speicherzeitraum laut BPD " + (timerange == null || timerange.isBlank()
                            ? "ohne Angabe" : timerange.trim() + " Tage")
                            + ", Startdatum " + (since == null ? "ohne" : since));
                }
            }

            List<HBCIJob<?>> tanJobs = new ArrayList<>(bookingJobs.values());
            tanJobs.addAll(cardJobs.values());
            queueSeparately(handle, tanJobs,
                    !balanceJobs.isEmpty() || !depotListJobs.isEmpty() || !depotTransactionJobs.isEmpty());

            List<HBCIJob<?>> allJobs = new ArrayList<>();
            allJobs.addAll(balanceJobs.values());
            allJobs.addAll(bookingJobs.values());
            allJobs.addAll(cardJobs.values());
            allJobs.addAll(depotListJobs.values());
            allJobs.addAll(depotTransactionJobs.values());
            if (!allJobs.isEmpty()) {
                HBCIExecStatus status = handle.execute();
                boolean anyOk = allJobs.stream().anyMatch(j -> j.getJobResult().isOK());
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
                List<BookingData> pending = null;
                HBCIJob<?> bookingJob = bookingJobs.get(konto);
                if (bookingJob != null) {
                    bookings = mapBookings(bookingJob.getJobResult(), iban, warnings);
                    pending = bookings == null ? null : mapPendingBookings(bookingJob.getJobResult(), LocalDate.now());
                    // Zur Diagnose unvollständiger Historien (z. B. nur 90 Tage): Anfrage, Antwort und
                    // Hinweise der Bank. Keine PIN, TAN oder Benutzerkennung; Rückmeldungen enthalten keine.
                    log.info("Umsatzabruf {}: {}; geliefert: {}; vorgemerkt: {}; Hinweise der Bank: {}", iban,
                            bookingRequests.get(konto), describePeriod(bookings), describePeriod(pending),
                            bankNotes(warningsOf(bookingJob.getJobResult())));
                }
                result.add(new AccountData(iban, normalizeBlank(konto.bic), normalizeBlank(konto.type),
                        normalizeBlank(konto.acctype), normalizeBlank(konto.curr),
                        normalizeBlank(joinNotBlank(konto.name, konto.name2)), balance, bookings, pending,
                        allowedJobs(konto)));
            }
            for (Konto card : cards) {
                result.add(mapCard(card, cardJobs.get(card), warnings));
            }
            for (Konto depot : depots) {
                result.add(mapDepot(depot, depotIban(depot, sharedIbans), depotListJobs.get(depot),
                        depotTransactionJobs.get(depot), warnings));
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
            // Echtzeit: InstUebSEPA erbt von GVUebSEPA (gleiche Parameter, Segment HKIPZ); in den Quellen von
            // hbci4j 4.1.8 nachgelesen. UNGEPRÜFT (gegen echte Bank). Mit Termin gibt es keine Echtzeit.
            HBCIJob<?> job = handle.newJob(order.instant() ? "InstUebSEPA"
                    : order.executionDate() == null ? "UebSEPA" : "TermUebSEPA");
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
            if (result instanceof GVRInstUebSEPA instant) {
                message = instantMessage(instant.getOrderStatus(), instant.getCancellationCode(), message);
            }
            return new TransferResult(message, callback.chosenTanMethod());
        });
    }

    /**
     * Bestand an Daueraufträgen (HKCDB) und Terminüberweisungen (HKCSB) mehrerer Konten in <b>einem</b> Dialog, je nur,
     * wenn die UPD ihn erlauben. hbci4j verteilt die Aufträge nach den BPD-Grenzen selbst auf Nachrichten
     * ({@code HBCIDialog.addTask}). UNGEPRÜFT (gegen echte Bank): Jobnamen {@code DauerSEPAList}/{@code TermUebSEPAList},
     * Parameter {@code src} wie bei {@code UebSEPA}; hbci4j blättert selbst (3040, {@code redoAllowed}). Laut BPD
     * verlangt die DKB für den Bestand eine TAN, die hbci4j über den Callback abfragt; UNGEPRÜFT, ob je Auftrag (dann
     * eine je Konto) oder einmal.
     */
    @Override
    public List<AccountOrders> fetchOrders(BankLogin login, BankEndpoint endpoint, List<String> ibans) {
        return inSession(login, endpoint, false, (handle, passport, callback) -> {
            Map<String, AccountOrders> failures = new LinkedHashMap<>();
            Map<String, HBCIJob<?>> standingJobs = new LinkedHashMap<>();
            Map<String, HBCIJob<?>> scheduledJobs = new LinkedHashMap<>();
            for (String iban : ibans) {
                try {
                    Konto source = findAccount(passport, iban);
                    boolean standing = allows(source, BankJobs.STANDING_ORDERS);
                    boolean scheduled = allows(source, BankJobs.SCHEDULED_TRANSFERS);
                    if (!standing && !scheduled) {
                        failures.put(iban, AccountOrders.failed(iban, "Die Bank erlaubt für dieses Konto keinen "
                                + "Abruf von Daueraufträgen oder Terminüberweisungen per FinTS."));
                        continue;
                    }
                    if (standing) {
                        HBCIJob<?> job = handle.newJob("DauerSEPAList");
                        job.setParam("src", source);
                        standingJobs.put(iban, job);
                    }
                    if (scheduled) {
                        HBCIJob<?> job = handle.newJob("TermUebSEPAList");
                        job.setParam("src", source);
                        scheduledJobs.put(iban, job);
                    }
                } catch (IllegalStateException | IllegalArgumentException e) {
                    failures.put(iban, AccountOrders.failed(iban, e.getMessage()));
                }
            }
            if (standingJobs.isEmpty() && scheduledJobs.isEmpty()) {
                throw new IllegalStateException(failures.values().iterator().next().error());
            }
            // Die DKB verlangt für den Bestand eine TAN: je Auftrag eine eigene Nachricht (queueSeparately).
            List<HBCIJob<?>> orderJobs = new ArrayList<>(standingJobs.values());
            orderJobs.addAll(scheduledJobs.values());
            queueSeparately(handle, orderJobs, false);
            handle.execute();

            List<AccountOrders> results = new ArrayList<>();
            for (String iban : ibans) {
                AccountOrders failure = failures.get(iban);
                if (failure != null) {
                    results.add(failure);
                    continue;
                }
                try {
                    results.add(AccountOrders.ok(iban, ordersOf(login, standingJobs.get(iban),
                            scheduledJobs.get(iban), callback.chosenTanMethod())));
                } catch (IllegalStateException e) {
                    results.add(AccountOrders.failed(iban, e.getMessage()));
                }
            }
            if (results.stream().allMatch(r -> r.error() != null)) {
                throw new IllegalStateException(results.getFirst().error());
            }
            return results;
        });
    }

    /** Auswertung der Bestandsabfrage eines Kontos; {@code null}-Jobs hat die Bank laut UPD nicht erlaubt. */
    private static OrdersResult ordersOf(BankLogin login, HBCIJob<?> standingJob, HBCIJob<?> scheduledJob,
                                         String tanMethod) {
        List<String> warnings = new ArrayList<>();
        List<StandingOrderData> standing = null;
        if (standingJob != null) {
            HBCIJobResult result = standingJob.getJobResult();
            requireOk(result, "Daueraufträge konnten nicht abgerufen werden");
            standing = new ArrayList<>();
            for (GVRDauerList.Dauer entry : ((GVRDauerList) result).getEntries()) {
                standing.add(StandingOrderMapper.standingOrder(entry));
            }
            addNotes(warnings, "Daueraufträge", result);
        }
        List<ScheduledTransferData> scheduled = null;
        if (scheduledJob != null) {
            HBCIJobResult result = scheduledJob.getJobResult();
            requireOk(result, "Terminüberweisungen konnten nicht abgerufen werden");
            scheduled = new ArrayList<>();
            for (GVRTermUebList.Entry entry : ((GVRTermUebList) result).getEntries()) {
                scheduled.add(StandingOrderMapper.scheduledTransfer(entry));
            }
            addNotes(warnings, "Terminüberweisungen", result);
        }
        // Ohne Empfänger, IBAN und Beträge
        log.info("Aufträge abgerufen (BLZ {}): {} Daueraufträge, {} Terminüberweisungen.", login.bankCode(),
                standing == null ? "–" : standing.size(), scheduled == null ? "–" : scheduled.size());
        return new OrdersResult(standing, scheduled, warnings, tanMethod);
    }

    /**
     * Neue elektronische Kontoauszüge als PDF für mehrere Konten eines Zugangs: HKEKP ({@code KontoauszugPdf}, DKB),
     * sonst HKEKA ({@code Kontoauszug} mit Format 3 = PDF, Commerzbank). Ein Dialog für alle Konten: Offene Quittungen
     * (HKQTG, {@code Receipt}) und die Abrufe ohne Kette (kein HKQTG) stehen vorab in der Queue; die Konten mit HKQTG
     * holen nacheinander als Kette ({@link StatementChainSequence}, {@link StatementChain}) alle offenen Auszüge und
     * quittieren sie gleich (HKEKA: erneut abrufen bis nichts Neues kommt; HKEKP: nur quittieren), eine TAN für alles. {@link StatementRounds} baut je Konto nur dann einen weiteren Dialog auf, wenn seine Kette mit
     * einem nicht quittierten Auszug endet.
     * GEPRÜFT (Commerzbank, 16. und 22.12.2026): Format 3 wird angeboten, ohne {@code idx}/{@code year} kommt der älteste
     * nicht quittierte Auszug, eine Quittung aus einem früheren Dialog wird angenommen, der Abruf selbst verlangt keine
     * TAN über die des Dialogaufbaus hinaus. GEPRÜFT (DKB, 16.12.2026): HKEKP liefert mehrere Auszüge auf einmal.
     * hbci4j blättert selbst (3040, {@code redoAllowed}). GEPRÜFT (Commerzbank, 22.12.2026): Ist kein Auszug mehr
     * offen, antwortet die Bank ohne Fehler und ohne Auszug. UNGEPRÜFT: mehrere Konten in einem Dialog; Ursache von zwei
     * früheren Abbrüchen „ohne Angabe der Bank“ (22.12.2026, mit getrennten Dialogen); seitdem nennt {@link #diagnosis}
     * die Rückmeldecodes.
     */
    @Override
    public List<AccountStatements> fetchStatements(BankLogin login, BankEndpoint endpoint,
                                                   List<StatementRequest> requests) {
        return inSession(login, endpoint, false, (handle, passport, callback) -> {
            Map<String, AccountStatements> failures = new LinkedHashMap<>();
            List<StatementPlan> plans = new ArrayList<>();
            for (StatementRequest request : requests) {
                try {
                    plans.add(statementPlan(login, findAccount(passport, request.iban()), request));
                } catch (IllegalStateException | IllegalArgumentException e) {
                    failures.put(request.iban(), AccountStatements.failed(request.iban(), e.getMessage()));
                }
            }
            if (plans.isEmpty()) {
                throw new IllegalStateException(failures.values().iterator().next().error());
            }
            Map<StatementPlan, List<byte[]>> initialReceipts = new LinkedHashMap<>();
            plans.forEach(plan -> initialReceipts.put(plan, plan.initialReceipts));
            Map<StatementPlan, RoundOutcome> first = statementDialog(handle, plans, initialReceipts);

            Map<String, AccountStatements> fetched = new LinkedHashMap<>();
            for (StatementPlan plan : plans) {
                fetched.put(plan.iban, fetchAllRounds(handle, plan, first.get(plan), callback.chosenTanMethod()));
            }
            List<AccountStatements> results = new ArrayList<>();
            for (StatementRequest request : requests) {
                AccountStatements result = fetched.get(request.iban());
                results.add(result != null ? result : failures.get(request.iban()));
            }
            if (results.stream().allMatch(r -> r.error() != null)) {
                throw new IllegalStateException(results.getFirst().error());
            }
            return results;
        });
    }

    /** Ein Konto im Kontoauszugsabruf: wie es abgerufen wird und welche Quittungen mitgehen. */
    private static final class StatementPlan {
        final String iban;
        final Konto account;
        final boolean pdfJob;
        final boolean canReceipt;
        final List<byte[]> initialReceipts;
        final List<byte[]> discarded;

        StatementPlan(String iban, Konto account, boolean pdfJob, boolean canReceipt, List<byte[]> initialReceipts,
                      List<byte[]> discarded) {
            this.iban = iban;
            this.account = account;
            this.pdfJob = pdfJob;
            this.canReceipt = canReceipt;
            this.initialReceipts = initialReceipts;
            this.discarded = discarded;
        }

        /**
         * Mit HKQTG als Kette im Dialog: HKEKA ruft nach jeder Quittung erneut ab, HKEKP quittiert nur die gelieferten
         * Auszüge (sonst bräuchte es dafür einen weiteren Dialog, siehe {@link StatementChainSequence}).
         */
        boolean chained() {
            return canReceipt;
        }
    }

    private static StatementPlan statementPlan(BankLogin login, Konto account, StatementRequest request) {
        boolean pdfJob = allows(account, BankJobs.STATEMENT_PDF);
        if (!pdfJob && !allows(account, BankJobs.STATEMENT)) {
            throw new IllegalStateException("Die Bank erlaubt für dieses Konto keinen Abruf elektronischer "
                    + "Kontoauszüge per FinTS.");
        }
        boolean canReceipt = allows(account, BankJobs.RECEIPT);
        List<byte[]> pending = request.pendingReceipts();
        if (!pending.isEmpty() && !canReceipt) {
            // Ohne HKQTG in den UPD lässt sich nicht quittieren; nicht bei jedem Abruf erneut versuchen.
            log.warn("Kontoauszüge (BLZ {}): {} offene Quittungen verworfen, die Bank erlaubt kein HKQTG.",
                    login.bankCode(), pending.size());
            return new StatementPlan(normalizeIban(request.iban()), account, pdfJob, false, List.of(), pending);
        }
        return new StatementPlan(normalizeIban(request.iban()), account, pdfJob, canReceipt, pending, List.of());
    }

    /**
     * Alle Durchgänge eines Kontos: der erste ist {@code first} (gemeinsamer Dialog aller Konten), weitere (je ein
     * eigener Dialog) nur über {@link StatementRounds}, wenn die Kette mit einem nicht quittierten Auszug endet.
     */
    private static AccountStatements fetchAllRounds(HBCIHandler handle, StatementPlan plan, RoundOutcome first,
                                                    String tanMethod) throws Exception {
        boolean[] firstUsed = {false};
        StatementRounds.Round round = receipts -> {
            if (!firstUsed[0]) {
                firstUsed[0] = true;
                return first.require();
            }
            return statementDialog(handle, List.of(plan), Map.of(plan, receipts)).get(plan).require();
        };
        StatementRounds.Outcome outcome;
        try {
            // Ohne HKQTG gibt es nichts zu quittieren und damit keinen Grund für weitere Durchgänge.
            outcome = plan.canReceipt ? StatementRounds.fetchAll(plan.initialReceipts, round)
                    : StatementRounds.single(round);
        } catch (IllegalStateException e) {
            return AccountStatements.failed(plan.iban, e.getMessage());
        }
        List<byte[]> confirmed = new ArrayList<>(plan.discarded);
        confirmed.addAll(outcome.confirmed());
        // Ohne Inhalt; nur Anzahl
        log.info("Kontoauszüge abgerufen ({}, {}): {} PDF in {} Durchgängen, {} Quittungen angenommen.",
                plan.iban, plan.pdfJob ? "HKEKP" : "HKEKA", outcome.statements().size(), outcome.rounds(),
                outcome.confirmed().size());
        return AccountStatements.ok(plan.iban, new StatementsResult(outcome.statements(), confirmed,
                outcome.warnings(), tanMethod));
    }

    /** Ergebnis eines Kontos in einem Dialog: Durchgang oder Fehler dieses Kontos. */
    private record RoundOutcome(StatementRounds.RoundResult result, IllegalStateException error) {
        StatementRounds.RoundResult require() {
            if (error != null) {
                throw error;
            }
            return result;
        }
    }

    /**
     * Ein Dialog des Kontoauszugsabrufs für mehrere Konten: Quittungen und Abrufe ohne Kette in einer Queue, die Konten
     * mit HKQTG als Kette nacheinander ({@link StatementChainSequence}): Nach jedem Auszug gehen Quittung und (bei HKEKA)
     * nächster Abruf, danach das nächste Konto als weitere Nachrichten im selben Dialog an die Bank. Ein Fehler eines
     * Kontos betrifft nur dessen Ergebnis.
     */
    private static Map<StatementPlan, RoundOutcome> statementDialog(HBCIHandler handle, List<StatementPlan> plans,
                                                                     Map<StatementPlan, List<byte[]>> receipts) {
        Map<StatementPlan, Map<HBCIJob<?>, byte[]>> receiptJobs = new LinkedHashMap<>();
        Map<StatementPlan, HBCIJob<?>> plainJobs = new LinkedHashMap<>();
        for (StatementPlan plan : plans) {
            Map<HBCIJob<?>, byte[]> jobs = new LinkedHashMap<>();
            if (plan.canReceipt) {
                for (byte[] receipt : receipts.getOrDefault(plan, List.of())) {
                    HBCIJob<?> job = handle.newJob("Receipt");
                    // hbci4j liefert die Quittung als Bytes in Comm.ENCODING (ISO-8859-1) und erwartet sie so
                    job.setParam("receipt", new String(receipt, StandardCharsets.ISO_8859_1));
                    job.addToQueue();
                    jobs.put(job, receipt);
                }
            }
            receiptJobs.put(plan, jobs);
        }
        for (StatementPlan plan : plans) {
            if (!plan.chained()) {
                HBCIJob<?> job = handle.newJob(plan.pdfJob ? "KontoauszugPdf" : "Kontoauszug");
                job.setParam("my", plan.account);
                if (!plan.pdfJob) {
                    job.setParam("format", "3");
                }
                job.addToQueue();
                plainJobs.put(plan, job);
            }
        }
        List<StatementPlan> chained = plans.stream().filter(StatementPlan::chained).toList();
        StatementChainSequence sequence = chained.isEmpty() ? null : new StatementChainSequence(chained.stream()
                .map(plan -> new StatementChainSequence.Member(plan.account, plan.pdfJob)).toList());
        if (sequence != null) {
            GVKontoauszugKette.fetch(handle, sequence).addToQueue();
        }
        HBCIExecStatus status = handle.execute();

        Map<StatementPlan, RoundOutcome> outcomes = new LinkedHashMap<>();
        for (StatementPlan plan : plans) {
            List<String> warnings = new ArrayList<>();
            List<byte[]> confirmed = new ArrayList<>();
            for (Map.Entry<HBCIJob<?>, byte[]> receiptJob : receiptJobs.get(plan).entrySet()) {
                HBCIJobResult result = receiptJob.getKey().getJobResult();
                if (result != null && result.isOK()) {
                    confirmed.add(receiptJob.getValue());
                } else {
                    warnings.add("Empfangsquittung nicht angenommen, sie wird beim nächsten Abruf erneut gesendet"
                            + (result == null || result.getJobStatus() == null ? "."
                            : ": " + result.getJobStatus().getErrorString()));
                }
            }
            try {
                List<StatementData> statements = plan.chained()
                        ? chainedStatements(plan, sequence.links().get(chained.indexOf(plan)), status, confirmed,
                        warnings)
                        : plainStatements(plan, plainJobs.get(plan).getJobResult(), status, warnings);
                outcomes.put(plan, new RoundOutcome(new StatementRounds.RoundResult(statements, confirmed, warnings),
                        null));
            } catch (IllegalStateException e) {
                outcomes.put(plan, new RoundOutcome(null, e));
            }
        }
        return outcomes;
    }

    /** Auszüge aus der Kette eines Kontos; Fehler des ersten Abrufs als Exception. */
    private static List<StatementData> chainedStatements(StatementPlan plan, StatementChainSequence.Link link,
                                                         HBCIExecStatus status, List<byte[]> confirmed,
                                                         List<String> warnings) {
        HBCIJobResult first = link.firstResult();
        requireStatementResult(plan, first, status);
        StatementChain chain = link.chain();
        List<StatementData> statements = new ArrayList<>(chain.statements());
        confirmed.addAll(chain.confirmed());
        warnings.addAll(chain.warnings());
        if (!chain.stopped()) {
            String diagnosis = diagnosis(null, status);
            log.warn("Kontoauszüge {}: Dialog nach {} Abrufen beendet ({}).", plan.iban, chain.fetches(), diagnosis);
            warnings.add("Kontoauszüge: Abruf nach " + statements.size() + " Auszügen unterbrochen (" + diagnosis
                    + ").");
        }
        log.info("Kontoauszüge {}: {} Abrufe und {} Quittungen im Dialog.", plan.iban, chain.fetches(),
                chain.confirmed().size());
        addNotes(warnings, "Kontoauszüge", first);
        return statements;
    }

    private static List<StatementData> plainStatements(StatementPlan plan, HBCIJobResult result, HBCIExecStatus status,
                                                       List<String> warnings) {
        requireStatementResult(plan, result, status);
        List<StatementData> statements = new ArrayList<>();
        for (GVRKontoauszug.GVRKontoauszugEntry entry : ((GVRKontoauszug) result).getEntries()) {
            StatementData statement = StatementMapper.statement(entry);
            if (statement == null) {
                warnings.add(StatementMapper.describe(entry) + " übersprungen: kein PDF.");
            } else {
                statements.add(statement);
            }
        }
        addNotes(warnings, "Kontoauszüge", result);
        return statements;
    }

    /** Nicht angenommen oder nie zurückgekommen: Meldung mit Text der Bank, sonst mit Rückmeldecodes. */
    private static void requireStatementResult(StatementPlan plan, HBCIJobResult result, HBCIExecStatus status) {
        if (result == null || !result.isOK()) {
            String diagnosis = diagnosis(result, status);
            log.warn("Kontoauszüge {}: Abruf nicht angenommen ({}).", plan.iban, diagnosis);
            requireOk(result, "Kontoauszüge konnten nicht abgerufen werden", diagnosis);
        }
    }

    /**
     * Dauerauftrag anlegen ({@code DauerSEPANew}, HKCDE) oder ändern ({@code DauerSEPAEdit}, HKCDN). UNGEPRÜFT (gegen
     * echte Bank): Parameter {@code firstdate}, {@code timeunit}, {@code turnus}, {@code execday}, {@code lastdate},
     * {@code orderid} aus den Quellen von hbci4j 4.1.18; ob die Bank beim Ändern eine neue Auftragsnummer vergibt.
     * Die Empfängerprüfung fügt hbci4j ein, wenn die BPD sie für das Segment vorsehen.
     */
    @Override
    public OrderResult submitStandingOrder(BankLogin login, BankEndpoint endpoint, StandingOrderOrder order) {
        boolean edit = order.data().orderId() != null;
        return inSession(login, endpoint, true, (handle, passport, callback) -> {
            HBCIJob<?> job = standingOrderJob(handle, passport, edit ? "DauerSEPAEdit" : "DauerSEPANew", order);
            job.addToQueue();
            handle.execute();
            HBCIJobResult result = job.getJobResult();
            requireOk(result, edit ? "Dauerauftrag nicht geändert" : "Dauerauftrag nicht angelegt");
            String orderId = result instanceof GVRDauerNew created ? created.getOrderId()
                    : result instanceof GVRDauerEdit changed ? changed.getOrderId() : null;
            if (normalizeBlank(orderId) == null) {
                orderId = order.data().orderId();
            }
            log.info("Dauerauftrag {} (BLZ {}).", edit ? "geändert" : "angelegt", login.bankCode());
            return new OrderResult(messageOf(result), normalizeBlank(orderId), callback.chosenTanMethod());
        });
    }

    /** Dauerauftrag löschen ({@code DauerSEPADel}, HKCDL); hbci4j verlangt alle Felder. UNGEPRÜFT (gegen echte Bank). */
    @Override
    public OrderResult deleteStandingOrder(BankLogin login, BankEndpoint endpoint, StandingOrderOrder order) {
        return inSession(login, endpoint, true, (handle, passport, callback) -> {
            HBCIJob<?> job = standingOrderJob(handle, passport, "DauerSEPADel", order);
            job.addToQueue();
            handle.execute();
            HBCIJobResult result = job.getJobResult();
            requireOk(result, "Dauerauftrag nicht gelöscht");
            log.info("Dauerauftrag gelöscht (BLZ {}).", login.bankCode());
            return new OrderResult(messageOf(result), null, callback.chosenTanMethod());
        });
    }

    /**
     * Terminüberweisung löschen ({@code TermUebSEPADel}, HKCSL); hbci4j verlangt alle Felder samt {@code date}.
     * UNGEPRÜFT (gegen echte Bank).
     */
    @Override
    public OrderResult deleteScheduledTransfer(BankLogin login, BankEndpoint endpoint, String sourceIban,
                                               String sourceOwnerName, ScheduledTransferData transfer) {
        return inSession(login, endpoint, true, (handle, passport, callback) -> {
            Konto source = findAccount(passport, sourceIban);
            HBCIJob<?> job = handle.newJob("TermUebSEPADel");
            job.setParam("src", source);
            job.setParam("dst", recipient(transfer.recipientName(), transfer.recipientIban(), transfer.recipientBic()));
            job.setParam("btg", new Value(transfer.amount(), transfer.currency()));
            if (transfer.purpose() != null && !transfer.purpose().isBlank()) {
                job.setParam("usage", transfer.purpose());
            }
            job.setParam("date", Date.valueOf(transfer.executionDate()));
            job.setParam("orderid", transfer.orderId());
            job.addToQueue();
            handle.execute();
            HBCIJobResult result = job.getJobResult();
            requireOk(result, "Terminüberweisung nicht gelöscht");
            log.info("Terminüberweisung gelöscht (BLZ {}).", login.bankCode());
            return new OrderResult(messageOf(result), null, callback.chosenTanMethod());
        });
    }

    /** Job mit allen Feldern eines Dauerauftrags; prüft vorher den Turnus gegen die BPD des Jobs. */
    private static HBCIJob<?> standingOrderJob(HBCIHandler handle, HBCIPassport passport, String jobName,
                                               StandingOrderOrder order) {
        StandingOrderData data = order.data();
        Konto source = findAccount(passport, order.sourceIban());
        HBCIJob<?> job = handle.newJob(jobName);
        if (!"DauerSEPADel".equals(jobName)) {
            String error = StandingOrderMapper.restrictionError(job.getJobRestrictions(), data.schedule());
            if (error != null) {
                throw new IllegalStateException(error);
            }
        }
        job.setParam("src", source);
        job.setParam("dst", recipient(data.recipientName(), data.recipientIban(), data.recipientBic()));
        job.setParam("btg", new Value(data.amount(), data.currency()));
        if (data.purpose() != null && !data.purpose().isBlank()) {
            job.setParam("usage", data.purpose());
        }
        if (data.orderId() != null) {
            job.setParam("orderid", data.orderId());
        }
        job.setParam("firstdate", Date.valueOf(data.firstDate()));
        // Zeiteinheit zuerst: hbci4j prüft Turnus und Ausführungstag gegen sie.
        job.setParam("timeunit", data.schedule().unit().code());
        job.setParam("turnus", Integer.toString(data.schedule().interval()));
        job.setParam("execday", Integer.toString(data.schedule().executionDay()));
        if (data.lastDate() != null) {
            job.setParam("lastdate", Date.valueOf(data.lastDate()));
        }
        return job;
    }

    private static Konto recipient(String name, String iban, String bic) {
        Konto recipient = new Konto();
        recipient.iban = iban;
        recipient.bic = bic;
        recipient.name = name;
        return recipient;
    }

    private static void requireOk(HBCIJobResult result, String what) {
        requireOk(result, what, "ohne Angabe der Bank");
    }

    /** @param fallback Grund, wenn die Bank keinen Fehlertext liefert */
    private static void requireOk(HBCIJobResult result, String what, String fallback) {
        if (result == null || !result.isOK()) {
            String detail = result == null || result.getJobStatus() == null ? null
                    : result.getJobStatus().getErrorString();
            String global = result == null || result.getGlobStatus() == null ? null
                    : result.getGlobStatus().getErrorString();
            String reason = normalizeBlank(detail) != null ? detail.trim()
                    : normalizeBlank(global) != null ? global.trim() : fallback;
            throw new IllegalStateException(what + ": " + reason);
        }
    }

    /**
     * Diagnose, wenn ein Auftrag ohne Fehlertext der Bank scheitert: Rückmeldecodes von Auftrag und Nachricht und die
     * Klassen von Exceptions beim Senden oder Auswerten. Nur Codes und Klassennamen, keine Texte oder Inhalte (Antworten
     * können Kontodaten enthalten). Anlass: Commerzbank, HKEKA, 22.12.2026 „ohne Angabe der Bank“.
     */
    static String diagnosis(HBCIJobResult result, HBCIExecStatus status) {
        java.util.Set<String> codes = new java.util.LinkedHashSet<>();
        java.util.Set<String> exceptions = new java.util.LinkedHashSet<>();
        if (result != null) {
            for (org.kapott.hbci.status.HBCIStatus part : new org.kapott.hbci.status.HBCIStatus[]{
                    result.getGlobStatus(), result.getJobStatus()}) {
                if (part != null) {
                    for (HBCIRetVal retVal : part.getRetVals()) {
                        codes.add(retVal.code);
                    }
                    for (Exception e : part.getExceptions()) {
                        exceptions.add(rootClass(e));
                    }
                }
            }
        }
        java.util.Set<String> messageCodes = new java.util.LinkedHashSet<>();
        if (status != null) {
            for (String customerId : status.getCustomerIds()) {
                List<Exception> list = status.getExceptions(customerId);
                if (list != null) {
                    list.forEach(e -> exceptions.add(rootClass(e)));
                }
                org.kapott.hbci.status.HBCIDialogStatus dialog = status.getDialogStatus(customerId);
                if (dialog != null && dialog.msgStatus != null) {
                    for (HBCIMsgStatus message : dialog.msgStatus) {
                        for (Exception e : message.getExceptions()) {
                            exceptions.add(rootClass(e));
                        }
                        for (org.kapott.hbci.status.HBCIStatus part : new org.kapott.hbci.status.HBCIStatus[]{
                                message.globStatus, message.segStatus}) {
                            if (part != null) {
                                for (HBCIRetVal retVal : part.getErrors()) {
                                    messageCodes.add(retVal.code);
                                }
                            }
                        }
                    }
                }
            }
        }
        String text = codes.isEmpty() ? "keine Rückmeldung der Bank zum Auftrag"
                : "Rückmeldungen " + String.join(", ", codes);
        if (!messageCodes.isEmpty()) {
            text += ", Fehler in der Nachricht " + String.join(", ", messageCodes);
        }
        return exceptions.isEmpty() ? text : text + ", Fehler beim Verarbeiten: " + String.join(", ", exceptions);
    }

    private static String rootClass(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root == error ? error.getClass().getSimpleName()
                : error.getClass().getSimpleName() + "/" + root.getClass().getSimpleName();
    }

    private static String messageOf(HBCIJobResult result) {
        return java.util.Arrays.stream(result.getJobStatus().getRetVals())
                .map(Object::toString).reduce((a, b) -> a + "; " + b).orElse("Auftrag angenommen.");
    }

    private static void addNotes(List<String> warnings, String what, HBCIJobResult result) {
        HBCIRetVal[] notes = warningsOf(result);
        if (notes.length > 0) {
            warnings.add(what + ": " + bankNotes(notes));
        }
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
            boolean newWithoutSystemId = false;
            boolean discardPassport = false;
            boolean failed = false;
            try {
                passport = loadPassport(login);
                // Vor dem Verbindungsaufbau: hbci4j setzt die System-ID beim erneuten Ermitteln (z. B. nach 9391)
                // im Speicher auf „0“, auch wenn die Datei eine gültige hat.
                newWithoutSystemId = withoutSystemId(passport);
                passport.setCountry("DE");
                passport.setHost(hostAndPath(endpoint.fintsUrl()));
                passport.setPort(portOf(endpoint.fintsUrl()));
                passport.setFilterType("Base64");
                if (missesCardParameters(passport)) {
                    // Die BPD wurden mit der Syntax ohne HKKKU gespeichert, die Kartenparameter fehlen darin; die
                    // Bank schickt sie erst bei abgelaufenen BPD neu (siehe kernelParameters, Probe).
                    log.info("BPD für BLZ {} werden neu abgerufen (Parameter der Kreditkartenumsätze fehlen).",
                            login.bankCode());
                    HBCIUtils.setParam("bpd.maxage.days", "-1");
                }

                // Der Konstruktor baut die Verbindung auf.
                // Nur die BLZ, nicht die Benutzerkennung (Teil der Zugangsdaten).
                log.info("FinTS-Sitzung mit BLZ {} ({}).", login.bankCode(), transfer ? "Überweisung" : "Abruf");
                handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport);
                return work.run(handle, passport, callback);
            } catch (RuntimeException e) {
                failed = true;
                discardPassport = discardAfterFailure(newWithoutSystemId, withoutSystemId(passport),
                        callback.pinRejected(), e);
                // UNGEPRÜFT (gegen echte Bank): ob WRONG_PIN nur beim Dialogaufbau kommt (dann ist bei
                // einer Überweisung noch nichts ausgeführt) und die Sitzung danach mit einer Exception endet.
                if (callback.pinRejected() || containsWrongPin(e)) {
                    // Diagnose (Commerzbank lehnte am 22.12.2026 die richtige PIN kurz nach einem Abruf ab): nur die
                    // Rückmeldecodes der Bank, keine Texte, PIN oder Benutzerkennung.
                    log.warn("FinTS-Sitzung mit BLZ {}: Bank hat die PIN abgelehnt (Rückmeldungen: {}).",
                            login.bankCode(), errorCodes(e));
                }
                if (callback.pinRejected() && !containsWrongPin(e)) {
                    throw new WrongPinException(PIN_REJECTED);
                }
                if (loginRejected(e) && !containsWrongPin(e)) {
                    log.warn("FinTS-Sitzung mit BLZ {}: Bank hat die Anmeldung abgelehnt (9910); gespeicherte PIN "
                            + "wird nicht erneut gesendet.", login.bankCode());
                    throw new WrongPinException(LOGIN_REJECTED);
                }
                throw e;
            } catch (Exception e) {
                // Geprüfte Exceptions aus work.run: Verwerfen wie oben, sonst unverändert weiter
                failed = true;
                discardPassport = discardAfterFailure(newWithoutSystemId, withoutSystemId(passport),
                        callback.pinRejected(), e);
                throw e;
            } finally {
                if (callback.tanRequests() > 0) {
                    log.info("FinTS-Sitzung mit BLZ {} beendet: {} TAN-Abfrage(n).", login.bankCode(),
                            callback.tanRequests());
                }
                closeSession(login, handle, passport, discardPassport, failed);
            }
        });
    }

    /**
     * Soll die Passport-Datei nach einer gescheiterten Sitzung gelöscht werden? Nur wenn sie beim Laden keine
     * System-ID hatte, auch in der Sitzung keine bekommen hat, und die Bank die Anmeldung abgelehnt hat – egal,
     * auf welchem Weg das gemeldet wird: Callback {@code WRONG_PIN}, 9910 beim Anmelden oder die
     * {@link WrongPinException} aus {@code BankDeskHbciCallback.pin()}, wenn hbci4j nach {@code WRONG_PIN} die
     * PIN erneut abfragt. Hat die Sitzung eine System-ID geholt, hat hbci4j sie mit der angenommenen PIN
     * gespeichert; die Datei bleibt, sonst bräuchte jeder Versuch eine neue System-ID.
     *
     * @param newWithoutSystemId   {@link #withoutSystemId} direkt nach dem Laden (die Datei hatte keine)
     * @param stillWithoutSystemId {@link #withoutSystemId} am Ende der Sitzung (keine neue geholt)
     */
    static boolean discardAfterFailure(boolean newWithoutSystemId, boolean stillWithoutSystemId,
                                       boolean pinRejected, Throwable error) {
        return newWithoutSystemId && stillWithoutSystemId
                && (pinRejected || loginRejected(error) || containsWrongPin(error));
    }

    /**
     * Schließt Sitzung bzw. Passport und löscht danach – auch wenn das Schließen scheitert – die Passport-Datei,
     * falls verlangt. Scheitert das Schließen einer gescheiterten Sitzung, wird der Fehler nur geloggt, damit er
     * die eigentliche Ursache (z. B. die abgelehnte PIN, die den PIN-Dialog auslöst) nicht überdeckt; nach einer
     * erfolgreichen Sitzung wird er weitergegeben.
     *
     * @param failed die Sitzung endet ohnehin mit einer Exception
     */
    void closeSession(BankLogin login, HBCIHandler handle, HBCIPassport passport, boolean discard, boolean failed) {
        try {
            if (handle != null) {
                try {
                    handle.close(); // schließt auch den Passport
                } catch (RuntimeException e) {
                    if (passport != null) {
                        closeQuietly(login, passport);
                    }
                    throw e;
                }
            } else if (passport != null) {
                passport.close();
            }
        } catch (RuntimeException e) {
            // Exceptions enthalten nie PIN oder TAN (security.md), der Stacktrace darf ins Log.
            log.warn("FinTS-Sitzung mit BLZ {} ließ sich nicht sauber schließen.", login.bankCode(), e);
            if (!failed) {
                throw e;
            }
        } finally {
            if (discard) {
                discardPassport(login);
            }
        }
    }

    /** Schließt den Passport, wenn das Schließen der Sitzung gescheitert ist (sonst bliebe er offen). */
    private static void closeQuietly(BankLogin login, HBCIPassport passport) {
        try {
            passport.close();
        } catch (RuntimeException e) {
            log.debug("Passport für BLZ {} ließ sich nach gescheitertem Sitzungsende nicht schließen.",
                    login.bankCode(), e);
        }
    }

    /**
     * Hat der Passport noch keine System-ID, ist die Synchronisierung mit der Bank nie gelungen (z. B. neu
     * angelegt oder nach „Lokale Daten zurücksetzen“)? hbci4j setzt beim Ermitteln „0“ und speichert die
     * neue System-ID erst nach Erfolg ({@code HBCIUser.fetchSysId}). Nur direkt nach dem Laden aussagekräftig:
     * während der Sitzung kann hbci4j die ID im Speicher auf „0“ setzen (erneutes Ermitteln nach 9391).
     * UNGEPRÜFT (gegen echte Bank): dass eine neu angelegte Datei „0“ oder keine System-ID meldet.
     */
    static boolean withoutSystemId(HBCIPassport passport) {
        if (!(passport instanceof HBCIPassportInternal internal)) {
            return false;
        }
        String sysId = internal.getSysId();
        return sysId == null || sysId.isBlank() || "0".equals(sysId.trim());
    }

    /**
     * Löscht die Passport-Datei nach einer abgelehnten Anmeldung, wenn sie noch keine System-ID hat. Sie ist
     * mit der abgelehnten PIN verschlüsselt; eine neu eingegebene (richtige) PIN könnte sie nie öffnen, und
     * ohne System-ID enthält sie nichts, was nicht beim nächsten Abruf neu geholt wird. GEPRÜFT (DKB,
     * 08.12.2026): Nach 9910 beim Ermitteln der System-ID blieb die Datei mit der abgelehnten PIN zurück;
     * mit der neu eingegebenen PIN ließ sie sich nicht öffnen, erst „Lokale Daten zurücksetzen“ half.
     * UNGEPRÜFT (gegen echte Bank): dass der nächste Versuch mit neuer Datei und neuer PIN die System-ID erhält.
     */
    private void discardPassport(BankLogin login) {
        try {
            Files.deleteIfExists(passportPath(login.bankCode(), login.userId()));
            log.info("Passport-Datei für BLZ {} ohne System-ID nach abgelehnter Anmeldung gelöscht.", login.bankCode());
        } catch (IOException e) {
            log.warn("Passport-Datei für BLZ {} ließ sich nicht löschen.", login.bankCode(), e);
        }
    }

    /** Diagnose der Kreditkarten-Segmente einschalten ({@link SegmentProbe}); Vorgabe aus. */
    @org.springframework.beans.factory.annotation.Value("${bankdesk.fints.segment-probe:false}")
    void setSegmentProbe(boolean segmentProbe) {
        this.segmentProbe = segmentProbe;
        if (segmentProbe) {
            log.info("Diagnose der Kreditkarten-Segmente ist eingeschaltet.");
        }
    }

    /**
     * Kernel-Parameter für {@code HBCIUtils.init}. Die Produktregistrierung muss schon hier gesetzt
     * sein, weil hbci4j in {@code init} prüft, ob seine Test-Registrierung verwendet wird.
     */
    Properties kernelParameters() {
        Properties properties = new Properties();
        // Syntax von hbci4j mit den Kreditkartenumsätzen (HKKKU), siehe GVKartenUmsatz und src/main/hbci
        properties.setProperty("kernel.kernel.xmlpath", CARD_SYNTAX_PATH);
        if (segmentProbe) {
            // Rewriter von hbci4j behalten, Diagnose der Kartensegmente anhängen (siehe SegmentProbe)
            String rewriters = new org.hbci4java.HBCI4JavaConfig().getString("kernel.rewriter", "");
            properties.setProperty("kernel.rewriter", rewriters.isBlank()
                    ? org.kapott.hbci.rewrite.RBankDeskSegmentProbe.NAME
                    : rewriters + "," + org.kapott.hbci.rewrite.RBankDeskSegmentProbe.NAME);
            // Die Bank schickt die BPD nur bei abweichender Version. Mit negativem Höchstalter gelten die
            // gespeicherten BPD als abgelaufen (HBCIInstitute.isBPDExpired) und hbci4j holt sie neu; so sieht die
            // Diagnose die Kartenparameter (HIKKUS/HIKKSS).
            // GEPRÜFT (Deutsche Bank u. a., 15.12.2026): passport.clearBPD() taugt dafür nicht, hbci4j bricht beim
            // Anmelden mit NullPointerException ab (bpd null in HBCIDialogTanMedia).
            // GEPRÜFT (Deutsche Bank, 15.12.2026): Die BPD kommen neu, die Sitzung läuft normal weiter. Gesehen:
            // HIKKSS v1 „990+1+0+J“ und HIKKUS v1 „990+0+0+805:N:J:J“ (Zeitraum 805 Tage, maxentries nicht erlaubt).
            properties.setProperty("bpd.maxage.days", "-1");
        }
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
            // Nur BLZ und Typ: der Dateiname enthält die Benutzerkennung, die Meldungen könnten Dateiinhalte enthalten.
            log.warn("Passport-Datei für BLZ {} ließ sich nicht öffnen ({}).", login.bankCode(),
                    e.getClass().getSimpleName());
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

    static final String LOGIN_REJECTED = "Die Bank hat die Anmeldung abgelehnt (9910). Bitte PIN und "
            + "Benutzerkennung prüfen; nach mehreren Fehlversuchen sperrt die Bank den Zugang.";

    /**
     * Hat die Bank die Anmeldung abgelehnt? hbci4j meldet {@code WRONG_PIN} nur für 9340/9930/9931/9942
     * ({@code KnownReturncode.LIST_AUTH_FAIL}). GEPRÜFT (DKB, 06.12. und 08.12.2026): Die DKB antwortet beim
     * Ermitteln der System-ID mit „9910 Anmeldung fehlgeschlagen. Bitte Anmeldenamen und Passwort überprüfen
     * oder selbst zurücksetzen.“, ohne {@code WRONG_PIN}; die gespeicherte PIN blieb und wurde beim nächsten
     * Abruf erneut gesendet. Geprüft wird nur eine {@link ProcessException}: die wirft hbci4j, wenn ein
     * Dialog zur Anmeldung (Synchronisierung, Dialogaufbau, UPD) scheitert, nicht bei abgelehnten Aufträgen.
     */
    static boolean loginRejected(Throwable error) {
        for (Throwable c = error; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof ProcessException process && process.getMsgStatus() != null) {
                HBCIMsgStatus status = process.getMsgStatus();
                if (hasCode(status.globStatus.getErrors(), "9910") || hasCode(status.segStatus.getErrors(), "9910")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Fehlercodes der Bank aus der Ursachenkette, z. B. „9800, 9942“; ohne Texte (könnten Kundendaten enthalten). */
    static String errorCodes(Throwable error) {
        java.util.Set<String> codes = new java.util.LinkedHashSet<>();
        for (Throwable c = error; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof ProcessException process && process.getMsgStatus() != null) {
                HBCIMsgStatus status = process.getMsgStatus();
                for (HBCIRetVal[] retVals : new HBCIRetVal[][]{status.globStatus.getErrors(),
                        status.segStatus.getErrors()}) {
                    if (retVals != null) {
                        for (HBCIRetVal retVal : retVals) {
                            codes.add(retVal.code);
                        }
                    }
                }
            }
        }
        return codes.isEmpty() ? "keine" : String.join(", ", codes);
    }

    private static boolean hasCode(HBCIRetVal[] retVals, String code) {
        if (retVals != null) {
            for (HBCIRetVal retVal : retVals) {
                if (code.equals(retVal.code)) {
                    return true;
                }
            }
        }
        return false;
    }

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

    /** Segment des Saldoabrufs ({@code SaldoReq}). */
    static final String BALANCE_SEGMENT = BankJobs.BALANCE;
    /** Segment des Umsatzabrufs ({@code KUmsAll}, MT940). */
    static final String BOOKINGS_SEGMENT = BankJobs.BOOKINGS;

    /**
     * Erlaubt die Bank den Geschäftsvorfall für das Konto? Laut UPD ({@code Konto.allowedGVs},
     * Segmentcodes wie "HKSAL"); ohne Liste der Bank gilt alles als erlaubt.
     */
    /**
     * Meldung zu einer Echtzeitüberweisung mit dem Auftragsstatus der Bank (HIIPZ). Ein Ablehnungsgrund
     * ({@code cancellationCode}) heißt: nicht ausgeführt. UNGEPRÜFT (gegen echte Bank): welche Statuswerte die
     * Banken liefern und ob eine Ablehnung auch ohne Fehlercode im Rückmeldungssegment kommt.
     *
     * @throws IllegalStateException wenn die Bank einen Ablehnungsgrund meldet
     */
    static String instantMessage(String orderStatus, String cancellationCode, String bankMessage) {
        if (cancellationCode != null && !cancellationCode.isBlank()) {
            throw new IllegalStateException("Echtzeitüberweisung abgelehnt (Grund " + cancellationCode.strip()
                    + "): " + bankMessage);
        }
        return orderStatus == null || orderStatus.isBlank() ? bankMessage
                : bankMessage + " (Auftragsstatus " + orderStatus.strip() + ")";
    }

    /**
     * Freigeschaltete Geschäftsvorfälle laut UPD (Segmentcodes); {@code null}, wenn die Bank keine Liste liefert.
     * GEPRÜFT (DKB, Deutsche Bank, Commerzbank, flatex, 09.12.2026, offline aus den Passports): alle melden
     * {@code UPA.usage=0}, nur die aufgeführten Geschäftsvorfälle sind erlaubt.
     */
    static Set<String> allowedJobs(Konto konto) {
        List<?> allowed = konto.allowedGVs;
        return allowed == null ? null
                : allowed.stream().map(String::valueOf).collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Kreditkarte, deren Umsätze die Bank per HKKKU herausgibt (laut UPD; ohne Liste der Bank nicht, weil sonst jedes
     * Konto ohne IBAN als Karte gälte).
     */
    static boolean isCardWithStatements(Konto konto) {
        return konto.allowedGVs != null && konto.allowedGVs.contains(BankJobs.CARD_BOOKINGS)
                && konto.number != null && !konto.number.isBlank();
    }

    /**
     * Fehlen in den gespeicherten BPD die Parameter von HKKKU, obwohl ein Konto die Kartenumsätze erlaubt? Dann
     * kennt hbci4j den Job nicht, bis die BPD mit der erweiterten Syntax neu gelesen sind.
     */
    static boolean missesCardParameters(HBCIPassport passport) {
        Konto[] known = passport.getAccounts();
        boolean anyCard = known != null && java.util.Arrays.stream(known).anyMatch(FinTsBankConnector::isCardWithStatements);
        Properties bpd = passport.getBPD();
        return anyCard && bpd != null && bpd.stringPropertyNames().stream().noneMatch(k -> k.contains("KartenUmsatzPar"));
    }

    /**
     * Reiht Aufträge, die eine TAN brauchen können, je in eine <b>eigene</b> Nachricht ein (Bug 9). Beim TAN-Prozess 2
     * hängt hbci4j an jeden TAN-pflichtigen Auftrag ein HKTAN in <em>derselben</em> Nachricht
     * ({@code AbstractPinTanPassport.patchMessagesFor2StepMethods}) und fragt die Freigaben danach einzeln ab. Die
     * Deutsche Bank (BestSign) führt aber nur eine offene Freigabe: Jedes weitere HKTAN entwertet die vorige
     * („3060 Die bereits reservierte TAN wurde entwertet“), aufs Handy kam eine Push-Nachricht, BankDesk fragte
     * dreimal, und alle Aufträge endeten mit 9210 „Auftragsfreigabe auf Kundenwunsch abgebrochen“ (beobachtet
     * 27.12.2026: Umsatzhistorie mit Konto und zwei Kreditkarten). In eigenen Nachrichten läuft eine Freigabe nach
     * der anderen; auch Wiederholungen nach 9075 ({@code redo()}) teilen sich dann keine Nachricht. Mehr TAN-Abfragen
     * entstehen nicht, hbci4j fragt ohnehin je Auftrag. GEPRÜFT (Deutsche Bank BestSign, 27.12.2026): Umsatzhistorie
     * mit Konto und zwei Kreditkarten, je Auftrag eine Push-Nachricht nacheinander, alle Aufträge erfolgreich.
     *
     * @param queueInUse stehen schon Aufträge in der aktuellen Nachricht? Sonst bleibt sie für den ersten Auftrag,
     *                   eine leere Nachricht würde hbci4j mit Warnung überspringen
     */
    static void queueSeparately(HBCIHandler handle, List<HBCIJob<?>> jobs, boolean queueInUse) {
        boolean newMessage = queueInUse;
        for (HBCIJob<?> job : jobs) {
            if (newMessage) {
                handle.newMsg();
            }
            job.addToQueue();
            newMessage = true;
        }
    }

    /** Job für die Kartenumsätze ab dem letzten bekannten Buchungstag bzw. so weit zurück, wie die Bank sie hält. */
    private static HBCIJob<?> cardBookingsJob(HBCIHandler handle, Konto card, SyncRequest request) {
        HBCIJob<?> job = handle.newJob(CARD_BOOKINGS_JOB);
        job.setParam("my", card);
        job.setParam("cardnumber", card.number.strip());
        LocalDate since = request.sinceFor(card.number.strip());
        if (since == null) {
            // GEPRÜFT (Deutsche Bank, 15.12.2026): HIKKUS nennt 805 Tage Speicherzeitraum.
            since = earliestAvailable(job.getJobRestrictions(), LocalDate.now());
        }
        if (since != null) {
            job.setParam("startdate", Date.valueOf(since));
        }
        // eingereiht wird vom Aufrufer, in einer eigenen Nachricht (queueSeparately)
        log.info("Kartenumsätze {}: Startdatum {}.", masked(card.number), since == null ? "ohne" : since);
        return job;
    }

    /**
     * Kreditkarte als Konto ohne IBAN, erkannt über die Kartennummer. Ohne Umsatzabruf (nur Konten und Salden) kommt
     * kein Saldo: Den liefert die Bank nur mit den Umsätzen (HIKKU); HKKKS ist nicht nachgerüstet.
     */
    private static AccountData mapCard(Konto card, HBCIJob<?> job, List<String> warnings) {
        String number = card.number.strip();
        BalanceData balance = null;
        List<BookingData> booked = null;
        List<BookingData> pending = null;
        if (job != null) {
            HBCIJobResult jobResult = job.getJobResult();
            if (jobResult instanceof CardStatementResult result && result.isOK()) {
                CardStatements.Statement statement = CardStatements.read(result.segments(), normalizeBlank(card.curr));
                balance = statement.balance();
                booked = statement.booked();
                pending = statement.pending();
                if (statement.skipped() > 0) {
                    warnings.add(statement.skipped() + " Kartenumsätze ohne Datum oder Betrag auf Karte "
                            + masked(number) + " wurden übersprungen.");
                }
                log.info("Kartenumsätze {}: {} gebucht, {} vorgemerkt, {} Antwortsegmente; Hinweise der Bank: {}",
                        masked(number), booked.size(), pending.size(), result.segments().size(),
                        bankNotes(warningsOf(jobResult)));
            } else {
                HBCIRetVal[] errors = errorsOf(jobResult);
                boolean bankError = errors != null && java.util.Arrays.stream(errors).anyMatch(HBCIRetVal::isError);
                // Ohne Fehlermeldung der Bank passte meist die Antwort nicht zur Syntax (src/main/hbci).
                warnings.add(withBankMessage("Umsätze der Karte " + masked(number) + " konnten nicht "
                        + (bankError ? "abgerufen" : "gelesen") + " werden", errors));
            }
        }
        return new AccountData(null, null, normalizeBlank(card.type), normalizeBlank(card.acctype),
                normalizeBlank(card.curr), normalizeBlank(joinNotBlank(card.name, card.name2)), balance, booked,
                pending, allowedJobs(card), number);
    }

    /**
     * Depot laut UPD: Bestandsabruf (HKWPD) erlaubt, Umsatzabruf (HKKAZ) nicht, mit Depotnummer. Ohne Liste der Bank
     * kein Depot. GEPRÜFT (Deutsche Bank, 15.12.2026; flatex, 06.12.2026): Beide Depots melden HKWPD und HKWDU, das
     * flatex-Depot mit, das der Deutschen Bank ohne IBAN.
     */
    static boolean isDepot(Konto konto) {
        return BankJobs.isDepot(allowedJobs(konto)) && konto.number != null && !konto.number.isBlank();
    }

    /**
     * Legt für ein Depot den Bestandsabruf (mit Salden) und den Umsatzabruf (mit Umsätzen) in die Warteschlange, je
     * nur, wenn die UPD ihn erlauben. Kennt hbci4j einen Job nicht (fehlende Parameter in den BPD), gibt es einen
     * Hinweis und das Depot wird ohne diesen Teil übernommen.
     *
     * <p>GEPRÜFT (flatex, 15.12.2026): Parameter „my“ (Depot über die Kontonummer) und Startdatum werden angenommen,
     * ohne TAN; der erste Abruf lieferte 5 Positionen und 4 Umsätze ab 19.06.2026 (Speicherzeitraum laut BPD), der
     * zweite ab dem letzten Handelstag 2 Umsätze, die schon gespeichert waren. GEPRÜFT (Deutsche Bank, 15.12.2026):
     * leeres Depot, Bestand mit 3010 „Es liegen keine Einträge vor“.
     */
    private static void queueDepotJobs(HBCIHandler handle, Konto depot, String iban, SyncRequest request,
                                       Map<Konto, HBCIJob<?>> listJobs, Map<Konto, HBCIJob<?>> transactionJobs,
                                       List<String> warnings) {
        String label = depotLabel(depot, iban);
        if (request.balances() && allows(depot, BankJobs.DEPOT_LIST)) {
            try {
                HBCIJob<?> job = handle.newJob("WPDepotList");
                job.setParam("my", depot);
                job.addToQueue();
                listJobs.put(depot, job);
            } catch (RuntimeException e) {
                log.warn("Depotbestand {} nicht angefordert: {}", label, e.getMessage());
                warnings.add("Der Bestand des Depots " + label + " konnte nicht angefordert werden.");
            }
        }
        if (request.bookings() && allows(depot, BankJobs.DEPOT_TRANSACTIONS)) {
            try {
                HBCIJob<?> job = handle.newJob("WPDepotUms");
                job.setParam("my", depot);
                LocalDate since = request.sinceFor(depotKey(depot, iban));
                if (since == null) {
                    since = earliestAvailable(job.getJobRestrictions(), LocalDate.now());
                }
                if (since != null) {
                    job.setParam("startdate", Date.valueOf(since));
                }
                job.addToQueue();
                transactionJobs.put(depot, job);
                log.info("Depotumsätze {}: Startdatum {}.", label, since == null ? "ohne" : since);
            } catch (RuntimeException e) {
                log.warn("Depotumsätze {} nicht angefordert: {}", label, e.getMessage());
                warnings.add("Die Umsätze des Depots " + label + " konnten nicht angefordert werden.");
            }
        }
    }

    /** IBANs, die mehr als ein Konto der UPD trägt (normalisiert). */
    static Set<String> sharedIbans(Konto[] accounts) {
        Set<String> seen = new HashSet<>();
        Set<String> shared = new HashSet<>();
        for (Konto konto : accounts == null ? new Konto[0] : accounts) {
            String iban = normalizeIban(konto.iban);
            if (!iban.isEmpty() && !seen.add(iban)) {
                shared.add(iban);
            }
        }
        return shared;
    }

    /**
     * IBAN des Depots, leer, wenn es keine eigene hat. Trägt noch ein anderes Konto dieselbe IBAN, gehört sie nicht
     * dem Depot: Das Depot wird dann wie eins ohne IBAN über die Depotnummer geführt, sonst ordnet der Abgleich
     * Depot und Konto demselben Eintrag zu, und das Depot überschreibt das Konto.
     *
     * <p>GEPRÜFT (comdirect, 19.12.2026): Depot und Verrechnungskonto haben dieselbe Kontonummer. hbci4j trägt die
     * IBAN aus HISPA in alle UPD-Konten mit dieser Nummer ein ({@code GVSEPAInfo} vergleicht ohne Unterkontonummer),
     * ab der zweiten Sitzung hatte das Depot die IBAN des Verrechnungskontos. GEPRÜFT (comdirect, 19.12.2026): Mit
     * dieser Regel bleiben Depot und Verrechnungskonto auch im zweiten Abruf getrennt, das Depot über die Depotnummer.
     */
    static String depotIban(Konto depot, Set<String> sharedIbans) {
        String iban = normalizeIban(depot.iban);
        return sharedIbans.contains(iban) ? "" : iban;
    }

    /** Schlüssel in {@link SyncRequest#sinceFor}: IBAN, sonst Depotnummer (wie {@code AccountData.key()}). */
    private static String depotKey(Konto depot, String iban) {
        return iban.isEmpty() ? depot.number.strip() : iban;
    }

    /** Für Logs und Hinweise: IBAN, sonst gekürzte Depotnummer. */
    private static String depotLabel(Konto depot, String iban) {
        return iban.isEmpty() ? masked(depot.number) : iban;
    }

    /** Depot mit Bestand (Depotwert als Saldo) und Wertpapierumsätzen, soweit abgerufen und lesbar. */
    private static AccountData mapDepot(Konto depot, String iban, HBCIJob<?> listJob, HBCIJob<?> transactionJob,
                                        List<String> warnings) {
        String label = depotLabel(depot, iban);
        BalanceData balance = null;
        LocalDate snapshot = null;
        List<de.bankdesk.bank.SyncResult.PositionData> positions = null;
        List<de.bankdesk.bank.SyncResult.DepotTransactionData> transactions = null;
        if (listJob != null) {
            HBCIJobResult jobResult = listJob.getJobResult();
            if (jobResult instanceof GVRWPDepotList result && result.isOK()) {
                DepotMapper.Holdings holdings = DepotMapper.holdings(result);
                positions = holdings.positions();
                snapshot = holdings.snapshotDate();
                if (holdings.total() != null) {
                    balance = new BalanceData(holdings.total(),
                            holdings.currency() != null ? holdings.currency() : normalizeBlank(depot.curr), null);
                }
                if (holdings.skipped() > 0) {
                    warnings.add(holdings.skipped() + " Positionen ohne ISIN und WKN im Depot " + label
                            + " wurden übersprungen.");
                }
                log.info("Depotbestand {}: {} Positionen, Stichtag {}, Depotwert {}; Hinweise der Bank: {}", label,
                        positions.size(), snapshot == null ? "ohne" : snapshot,
                        balance == null ? "ohne" : "geliefert", bankNotes(warningsOf(jobResult)));
            } else {
                warnings.add(withBankMessage("Bestand des Depots " + label + " konnte nicht abgerufen werden",
                        errorsOf(jobResult)));
            }
        }
        if (transactionJob != null) {
            HBCIJobResult jobResult = transactionJob.getJobResult();
            if (jobResult instanceof GVRWPDepotUms result && result.isOK()) {
                transactions = DepotMapper.transactions(result);
                log.info("Depotumsätze {}: {} geliefert; Hinweise der Bank: {}", label, transactions.size(),
                        bankNotes(warningsOf(jobResult)));
            } else {
                warnings.add(withBankMessage("Umsätze des Depots " + label + " konnten nicht abgerufen werden",
                        errorsOf(jobResult)));
            }
        }
        de.bankdesk.bank.SyncResult.DepotData data = positions == null && transactions == null ? null
                : new de.bankdesk.bank.SyncResult.DepotData(snapshot, positions, transactions);
        return new AccountData(iban.isEmpty() ? null : iban, normalizeBlank(depot.bic), normalizeBlank(depot.type),
                normalizeBlank(depot.acctype), normalizeBlank(depot.curr),
                normalizeBlank(joinNotBlank(depot.name, depot.name2)), balance, null, null, allowedJobs(depot),
                iban.isEmpty() ? depot.number.strip() : null, data);
    }

    /**
     * Andere Konten ohne IBAN (Darlehen, Kreditkarten ohne HKKKU, Depots ohne Depotnummer …) werden nicht unterstützt. Kennt die UPD die Kontoart,
     * wird das Konto still übersprungen (nur Log); sonst gibt es einen Hinweis. Die Kontonummer erscheint nur
     * gekürzt: bei Kreditkarten ist sie die Kartennummer.
     *
     * <p>GEPRÜFT (Deutsche Bank, 15.12.2026): Die UPD geben die Kontoart an, 50 für die beiden BusinessCards und 30
     * für das Depot; der Abruf meldet keine Hinweise mehr.
     */
    static void skipWithoutIban(Konto konto, List<String> warnings) {
        String kind = accountKind(konto.acctype);
        if (kind != null) {
            log.info("{} {} ohne IBAN übersprungen (Kontoart {}), wird noch nicht unterstützt.", kind,
                    masked(konto.number), konto.acctype);
        } else {
            log.info("Konto {} ohne IBAN übersprungen (Kontoart {}).", masked(konto.number), konto.acctype);
            warnings.add("Konto " + masked(konto.number) + " ohne IBAN wurde übersprungen.");
        }
    }

    /** Kontoart laut FinTS (UPD, Feld „Kontoart“): Bereich der Zahl, z. B. 50–59 Kreditkarte. {@code null} = unbekannt. */
    static String accountKind(String acctype) {
        int code;
        try {
            code = Integer.parseInt(acctype == null ? "" : acctype.trim());
        } catch (NumberFormatException e) {
            return null;
        }
        return switch (code / 10) {
            case 3 -> "Depot";
            case 4 -> "Darlehen";
            case 5 -> "Kreditkarte";
            case 6 -> "Fondsdepot";
            case 7 -> "Bausparvertrag";
            case 8 -> "Versicherung";
            default -> null;
        };
    }

    /** Kontonummer gekürzt auf die letzten vier Stellen, z. B. „…0139“. */
    static String masked(String number) {
        if (number == null || number.isBlank()) {
            return "(ohne Nummer)";
        }
        String trimmed = number.trim();
        return trimmed.length() <= 4 ? trimmed : "…" + trimmed.substring(trimmed.length() - 4);
    }

    static boolean allows(Konto konto, String segment) {
        List<?> allowed = konto.allowedGVs;
        return allowed == null || allowed.contains(segment);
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
     * (heute minus 179 Tage) nimmt die Bank ohne Fehler oder Hinweis an, liefert aber nur die letzten
     * 90 Tage, obwohl ältere Umsätze vorhanden sind; per CAMT ({@code KUmsAllCamt}) ebenso. Mit TAN
     * zum Umsatzabruf (HKTAN zu HKKAZ, laut BPD nicht TAN-pflichtig) lehnt sie den Auftrag ab
     * (9370 "Herausgebersignatur für bezogenen Benutzer fehlt"). Ältere Umsätze gibt es per FinTS nicht.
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
        // Nur gebuchte Umsätze (MT940); vorgemerkte liefert mapPendingBookings getrennt.
        for (GVRKUms.UmsLine line : result.getFlatData()) {
            bookings.add(mapBooking(line).withBalanceAfter(balanceAfter(line)));
        }
        return bookings;
    }

    /**
     * Saldo nach der Buchung: hbci4j schreibt ihn je Buchungstag aus dem Anfangssaldo (MT940 :60F:, CAMT OPBD/PRCD)
     * mit den Beträgen fort. UNGEPRÜFT (gegen echte Bank): ob jede Bank einen Anfangssaldo liefert; ohne ihn rechnet
     * hbci4j von 0, die Werte wären dann falsch. BankDesk erkennt das als Lücke, sobald ein anderer Bankwert nicht passt.
     */
    static BigDecimal balanceAfter(GVRKUms.UmsLine line) {
        return line.saldo == null || line.saldo.value == null ? null : line.saldo.value.getBigDecimalValue();
    }

    /**
     * Vorgemerkte Umsätze (MT942-Teil der Antwort auf {@code KUmsAll}). Sie ändern sich bis zur Buchung noch
     * und werden deshalb nicht gespeichert, nur angezeigt. Ohne Buchungstag gilt die Valuta, ohne beide
     * {@code today}. GEPRÜFT (Commerzbank, 07.12.2026): Die drei Umsätze des Tages, die die Banking-App zeigte,
     * kamen nicht als gebuchte, aber hier als Vormerkungen mit Buchungstag.
     */
    static List<BookingData> mapPendingBookings(HBCIJobResult jobResult, LocalDate today) {
        if (!(jobResult instanceof GVRKUms result) || !result.isOK()) {
            return null;
        }
        List<BookingData> pending = new ArrayList<>();
        for (GVRKUms.UmsLine line : result.getFlatDataUnbooked()) {
            BookingData booking = mapBooking(line);
            if (booking.bookingDate() == null) {
                booking = new BookingData(today, booking.valueDate(), booking.amount(), booking.currency(),
                        booking.counterpartyName(), booking.counterpartyIban(), booking.purpose(),
                        booking.bankReference());
            }
            pending.add(booking);
        }
        return pending;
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
                normalizeBlank(line.id),
                // Originalzeilen für den Import-Filter (Wörter über Zeilengrenzen); nur MT940 hat 27er-Zeilen.
                // UNGEPRÜFT (gegen echte Bank): ob line.usage die Zeilen ungekürzt liefert.
                line.isCamt || line.usage == null ? null : new ArrayList<>(line.usage));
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
