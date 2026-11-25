package de.bankdesk.fints;

import de.bankdesk.domain.BookingEntry;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.status.HBCIExecStatus;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.manager.HBCIVersion;
import org.kapott.hbci.passport.AbstractHBCIPassport;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * FinTS-Anbindung auf Basis von hbci4j (com.github.hbci4j:hbci4j-core), aufgebaut nach dem
 * offiziellen Beispiel {@code org.kapott.hbci.examples.UmsatzAbrufPinTan}.
 *
 * <p>Ungetestet gegen eine echte Bank. Mit "UNGEPRÜFT" markierte Stellen beruhen auf Annahmen.
 * Voraussetzung für den produktiven Einsatz ist außerdem eine Produktregistrierung bei der
 * Deutschen Kreditwirtschaft.
 */
@Service
public class FinTsBankConnector implements BankConnector {

    private static final Path PASSPORT_DIR = Path.of("data", "passports");

    private final TanPrompter tanPrompter;

    public FinTsBankConnector(TanPrompter tanPrompter) {
        this.tanPrompter = tanPrompter;
    }

    @Override
    public int testConnection(BankLogin login, String fintsUrl) {
        return inOwnThreadGroup(() -> {
            // hbci4j verwaltet seinen Zustand pro ThreadGroup (siehe inOwnThreadGroup).
            HBCIUtils.init(new Properties(), new BankDeskHbciCallback(login, tanPrompter));
            HBCIUtils.setParam("client.passport.default", "PinTan");
            HBCIUtils.setParam("client.passport.PinTan.init", "1");

            HBCIPassport passport = null;
            HBCIHandler handle = null;
            try {
                passport = AbstractHBCIPassport.getInstance(passportFile(login));
                passport.setCountry("DE");
                passport.setHost(hostAndPath(fintsUrl));
                passport.setPort(portOf(fintsUrl));
                passport.setFilterType("Base64");

                // Der Konstruktor baut die Verbindung auf; PIN und TAN kommen über den Callback.
                handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport);
                return passport.getAccounts().length;
            } finally {
                if (handle != null) {
                    handle.close(); // schließt auch den Passport
                } else if (passport != null) {
                    passport.close();
                }
            }
        });
    }

    @Override
    public List<BookingEntry> fetchBookings(BankLogin login, String iban, LocalDate since) {
        return inOwnThreadGroup(() -> {
            HBCIUtils.init(new Properties(), new BankDeskHbciCallback(login, tanPrompter));
            HBCIUtils.setParam("client.passport.default", "PinTan");
            HBCIUtils.setParam("client.passport.PinTan.init", "1");

            HBCIPassport passport = null;
            HBCIHandler handle = null;
            try {
                passport = AbstractHBCIPassport.getInstance(passportFile(login));
                passport.setFilterType("Base64");

                Konto konto = findAccount(passport, iban);

                handle = new HBCIHandler(HBCIVersion.HBCI_300.getId(), passport);
                HBCIJob<?> umsatzJob = handle.newJob("KUmsAll");
                umsatzJob.setParam("my", konto);
                if (since != null) {
                    umsatzJob.setParam("startdate", Date.valueOf(since));
                }
                umsatzJob.addToQueue();

                HBCIExecStatus status = handle.execute();
                if (!status.isOK()) {
                    throw new IllegalStateException("Umsatzabruf fehlgeschlagen: " + status);
                }

                GVRKUms result = (GVRKUms) umsatzJob.getJobResult();
                if (!result.isOK()) {
                    throw new IllegalStateException("Umsatzabruf fehlgeschlagen: " + result);
                }

                List<BookingEntry> bookings = new ArrayList<>();
                for (GVRKUms.UmsLine line : result.getFlatData()) {
                    bookings.add(mapBooking(line));
                }
                return bookings;
            } finally {
                if (handle != null) {
                    handle.close();
                } else if (passport != null) {
                    passport.close();
                }
            }
        });
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /**
     * hbci4j initialisiert sich pro ThreadGroup. Jede Sitzung läuft deshalb in einem eigenen
     * Thread mit eigener ThreadGroup, damit parallele oder wiederholte Aufrufe sich nicht stören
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

    private static Konto findAccount(HBCIPassport passport, String iban) {
        Konto[] accounts = passport.getAccounts();
        if (accounts == null || accounts.length == 0) {
            throw new IllegalStateException("Keine FinTS-Konten im Passport vorhanden.");
        }

        String normalizedIban = normalizeIban(iban);
        if (normalizedIban.isEmpty()) {
            if (accounts.length == 1) {
                return accounts[0];
            }
            throw new IllegalArgumentException("Keine IBAN angegeben und mehrere Konten verfügbar.");
        }

        for (Konto account : accounts) {
            if (normalizeIban(account.iban).equals(normalizedIban)) {
                return account;
            }
        }
        throw new IllegalArgumentException("Konto mit IBAN " + iban + " wurde im FinTS-Zugang nicht gefunden.");
    }

    private static BookingEntry mapBooking(GVRKUms.UmsLine line) {
        BookingEntry booking = new BookingEntry();
        booking.setBookingDate(toLocalDate(line.bdate != null ? line.bdate : line.valuta));

        if (line.other != null) {
            String name = joinNotBlank(line.other.name, line.other.name2);
            String fallback = firstNotBlank(line.other.iban, line.other.number);
            booking.setCounterparty(name.isBlank() ? fallback : name);
        }

        String purpose = joinUsage(line.usage);
        if (purpose.isEmpty()) {
            purpose = firstNotBlank(line.text, line.additional);
        }
        booking.setPurpose(normalizeBlank(purpose));

        Value value = line.value;
        if (value != null) {
            booking.setAmount(value.getBigDecimalValue());
            booking.setCurrency(normalizeBlank(value.getCurr()));
        }
        return booking;
    }

    private static LocalDate toLocalDate(java.util.Date date) {
        if (date == null) {
            return null;
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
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
        String name = login.bankCode() + "_" + login.userId().replaceAll("[^A-Za-z0-9._-]", "_") + ".dat";
        return PASSPORT_DIR.resolve(name).toFile();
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
