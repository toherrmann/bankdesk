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
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.GV_Result.GVRSaldoReq;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.passport.AbstractHBCIPassport;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Saldo;
import org.kapott.hbci.structures.Value;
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

/**
 * FinTS-Anbindung auf Basis von hbci4j (com.github.hbci4j:hbci4j-core), aufgebaut nach dem
 * offiziellen Beispiel {@code org.kapott.hbci.examples.UmsatzAbrufPinTan}. Aktiv nur mit dem
 * Spring-Profil {@code fints}, sonst läuft die Mock-Bank.
 *
 * <p>Ungetestet gegen eine echte Bank. Mit "UNGEPRÜFT" markierte Stellen beruhen auf Annahmen.
 * Voraussetzung für den produktiven Einsatz ist außerdem eine Produktregistrierung bei der
 * Deutschen Kreditwirtschaft.
 */
@Service
@Profile("fints")
public class FinTsBankConnector implements BankConnector {

    private static final Path PASSPORT_DIR = Path.of("data", "passports");

    private final BankInteraction interaction;

    public FinTsBankConnector(BankInteraction interaction) {
        this.interaction = interaction;
    }

    @Override
    public SyncResult synchronize(BankLogin login, BankEndpoint endpoint, SyncRequest request) {
        return inSession(login, endpoint, false, (handle, passport, callback) -> {
            List<String> warnings = new ArrayList<>();
            Map<Konto, HBCIJob<?>> balanceJobs = new LinkedHashMap<>();
            Map<Konto, HBCIJob<?>> bookingJobs = new LinkedHashMap<>();

            List<Konto> accounts = new ArrayList<>();
            Konto[] known = passport.getAccounts();
            for (Konto konto : known == null ? new Konto[0] : known) {
                if (normalizeIban(konto.iban).isEmpty()) {
                    // z. B. Depots oder Kreditkarten ohne IBAN; werden (noch) nicht unterstützt
                    warnings.add("Konto " + konto.number + " ohne IBAN wurde übersprungen.");
                    continue;
                }
                accounts.add(konto);
                // UNGEPRÜFT: Annahme, dass Banken nicht unterstützte Geschäftsvorfälle je Konto
                // mit einem Fehler im Job-Ergebnis beantworten und nicht die ganze Sitzung abbrechen.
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
                    if (since != null) {
                        job.setParam("startdate", Date.valueOf(since));
                    }
                    job.addToQueue();
                    bookingJobs.put(konto, job);
                }
            }

            if (!balanceJobs.isEmpty() || !bookingJobs.isEmpty()) {
                HBCIExecStatus status = handle.execute();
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

            // UNGEPRÜFT: Parameternamen laut GVUebSEPA/GVTermUebSEPA (src, dst, btg, usage, date).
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
            HBCIUtils.init(new Properties(), callback);
            HBCIUtils.setParam("client.passport.default", "PinTan");
            HBCIUtils.setParam("client.passport.PinTan.init", "1");

            HBCIPassport passport = null;
            HBCIHandler handle = null;
            try {
                passport = AbstractHBCIPassport.getInstance(passportFile(login));
                passport.setCountry("DE");
                passport.setHost(hostAndPath(endpoint.fintsUrl()));
                passport.setPort(portOf(endpoint.fintsUrl()));
                passport.setFilterType("Base64");

                // Der Konstruktor baut die Verbindung auf.
                handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport);
                return work.run(handle, passport, callback);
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
            warnings.add("Saldo für " + iban + " konnte nicht abgerufen werden.");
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

    private static List<BookingData> mapBookings(HBCIJobResult jobResult, String iban, List<String> warnings) {
        if (!(jobResult instanceof GVRKUms result) || !result.isOK()) {
            warnings.add("Umsätze für " + iban + " konnten nicht abgerufen werden.");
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
                    return account;
                }
            }
        }
        throw new IllegalArgumentException("Konto mit IBAN " + iban + " wurde im FinTS-Zugang nicht gefunden.");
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

    /** Eine Passport-Datei je Bank und Benutzer unter ./data/passports (steht in .gitignore). */
    private static File passportFile(BankLogin login) {
        try {
            Files.createDirectories(PASSPORT_DIR);
        } catch (IOException e) {
            throw new IllegalStateException("Passport-Ordner konnte nicht angelegt werden: " + PASSPORT_DIR, e);
        }
        return passportPath(login.bankCode(), login.userId()).toFile();
    }

    private static Path passportPath(String bankCode, String userId) {
        String name = bankCode + "_" + userId.replaceAll("[^A-Za-z0-9._-]", "_") + ".dat";
        return PASSPORT_DIR.resolve(name);
    }

    /**
     * UNGEPRÜFT: Das Beispiel übergibt {@code BankInfo.getPinTanAddress()} an {@code setHost};
     * ich gehe davon aus, dass das Host plus Pfad ohne "https://" ist, und entferne deshalb das Schema.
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
