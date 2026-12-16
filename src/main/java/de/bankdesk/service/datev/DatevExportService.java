package de.bankdesk.service.datev;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.service.BookingFilter;
import de.bankdesk.service.BookingQueryService;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.ValidationException;
import de.bankdesk.service.datev.DatevBookingBatchWriter.Header;
import de.bankdesk.service.datev.DatevBookingBatchWriter.Line;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * DATEV-Export der gespeicherten Umsätze eines Bankkontos als Buchungsstapel ({@link DatevBookingBatchWriter}).
 * Exportiert werden die Umsätze im Zeitraum, die zusätzlich den Umsatzfilter erfüllen; Vormerkungen nie, weil sie
 * nicht gespeichert sind. Jeder Umsatz braucht ein Sachkonto (Konto), das Bankkonto ebenfalls (Gegenkonto). Nur
 * lokale Datei und Datenbank, kein Bankaufruf.
 */
@Slf4j
@Service
public class DatevExportService {

    public static final String FILE_NAME = "EXTF_Buchungsstapel.csv";

    private static final Pattern CONSULTANT = Pattern.compile("\\d{4,7}");
    private static final Pattern CLIENT = Pattern.compile("\\d{1,5}");
    private static final Pattern LEDGER_ACCOUNT = Pattern.compile("\\d{4,8}");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final AccountRepository accounts;
    private final BookingQueryService bookings;
    private final Clock clock;

    public DatevExportService(AccountRepository accounts, BookingQueryService bookings, Clock clock) {
        this.accounts = accounts;
        this.bookings = bookings;
        this.clock = clock;
    }

    /** Vorbelegung des Dialogs für das Konto; der Zeitraum kommt aus dem Umsatzfilter, sonst der Vormonat. */
    @Transactional(readOnly = true)
    public DatevExportDefaults defaults(long accountId, BookingFilter filter) {
        Account account = account(accountId);
        LocalDate lastMonth = LocalDate.now(clock).withDayOfMonth(1).minusMonths(1);
        LocalDate from = filter != null && filter.from() != null ? filter.from() : null;
        LocalDate to = filter != null && filter.to() != null ? filter.to() : null;
        if (from == null && to == null) {
            from = lastMonth;
            to = lastMonth.withDayOfMonth(lastMonth.lengthOfMonth());
        } else if (from == null) {
            from = to.withDayOfYear(1);                       // nur „bis“: ab Jahresbeginn
        } else if (to == null) {
            to = min(LocalDate.now(clock), from.withDayOfYear(from.lengthOfYear())); // nur „von“: bis heute
        }
        Path dir = account.getDatevExportDir() == null ? Path.of(System.getProperty("user.home"))
                : Path.of(account.getDatevExportDir());
        ChartOfAccounts chart = account.getChartOfAccounts();
        return new DatevExportDefaults(name(account), chart == null ? null : chart.getId(),
                account.getDatevConsultantNumber(), account.getDatevClientNumber(), account.getLedgerAccountNumber(),
                from, to, dir.resolve(FILE_NAME));
    }

    /** Prüft die Eingaben und zählt die Umsätze, ohne etwas zu schreiben. */
    @Transactional(readOnly = true)
    public DatevExportPreview prepare(DatevExportForm form) {
        return evaluate(form).preview();
    }

    /**
     * Schreibt die Datei (über eine temporäre Datei, dann Verschieben; eine vorhandene wird ersetzt) und merkt
     * Beraternummer, Mandantennummer, Sachkonto und Ordner am Konto.
     *
     * @return Anzahl exportierter Umsätze und Datei
     * @throws ValidationException wenn {@link #prepare} Fehler meldet
     */
    @Transactional
    public DatevExportResult export(DatevExportForm form) {
        Evaluation evaluation = evaluate(form);
        if (!evaluation.preview().exportable()) {
            throw new ValidationException(evaluation.preview().errors());
        }
        Account account = evaluation.account();
        account.setDatevConsultantNumber(form.consultantNumber());
        account.setDatevClientNumber(form.clientNumber());
        account.setLedgerAccountNumber(form.bankLedgerAccount());
        Path file = form.file().toAbsolutePath();
        account.setDatevExportDir(file.getParent().toString());

        ChartOfAccounts chart = account.getChartOfAccounts();
        Header header = new Header(form.consultantNumber(), form.clientNumber(), form.bankLedgerAccount().length(),
                form.from(), form.to(), "BankDesk " + name(account),
                account.getCurrency() == null ? "EUR" : account.getCurrency(),
                DatevBookingBatchWriter.chartCode(chart == null ? null : chart.getName()));
        List<Line> lines = evaluation.rows().stream()
                .sorted(Comparator.comparing(BookingRow::bookingDate).thenComparing(BookingRow::id))
                .map(row -> new Line(row.bookingDate(), row.amount(), row.ledgerAccountNumber(),
                        form.bankLedgerAccount(), text(row)))
                .toList();
        String content = DatevBookingBatchWriter.write(header, lines, LocalDateTime.now(clock));
        write(file, DatevBookingBatchWriter.encode(content));
        log.info("DATEV-Export: {} Umsätze, Zeitraum {} bis {}", lines.size(), form.from(), form.to());
        return new DatevExportResult(lines.size(), file);
    }

    private record Evaluation(Account account, List<BookingRow> rows, DatevExportPreview preview) {
    }

    private Evaluation evaluate(DatevExportForm form) {
        Account account = account(form.accountId());
        List<String> errors = new ArrayList<>();
        if (form.consultantNumber() == null || !CONSULTANT.matcher(form.consultantNumber()).matches()
                || Integer.parseInt(form.consultantNumber()) < 1001) {
            errors.add("Die Beraternummer muss eine Zahl von 1001 bis 9999999 sein.");
        }
        if (form.clientNumber() == null || !CLIENT.matcher(form.clientNumber()).matches()
                || Integer.parseInt(form.clientNumber()) < 1) {
            errors.add("Die Mandantennummer muss eine Zahl von 1 bis 99999 sein.");
        }
        String bankAccount = form.bankLedgerAccount();
        boolean bankAccountValid = bankAccount != null && LEDGER_ACCOUNT.matcher(bankAccount).matches();
        if (!bankAccountValid) {
            errors.add("Das Sachkonto des Bankkontos muss aus 4 bis 8 Ziffern bestehen.");
        }
        boolean periodValid = form.from() != null && form.to() != null;
        if (!periodValid) {
            errors.add("Bitte den Zeitraum vollständig angeben.");
        } else if (form.from().isAfter(form.to())) {
            errors.add("Der Zeitraum beginnt nach seinem Ende.");
            periodValid = false;
        } else if (form.from().getYear() != form.to().getYear()) {
            errors.add("Der Zeitraum muss in einem Wirtschaftsjahr (Kalenderjahr) liegen.");
            periodValid = false;
        }
        if (form.file() == null) {
            errors.add("Bitte die Exportdatei angeben.");
        } else {
            Path parent = form.file().toAbsolutePath().getParent();
            if (parent == null || !Files.isDirectory(parent)) {
                errors.add("Der Ordner der Exportdatei existiert nicht.");
            } else if (Files.isDirectory(form.file())) {
                errors.add("Die Exportdatei ist ein Ordner.");
            }
        }

        List<BookingRow> rows = List.of();
        BigDecimal incoming = BigDecimal.ZERO;
        BigDecimal outgoing = BigDecimal.ZERO;
        if (periodValid) {
            rows = bookings.bookings(account.getId()).stream()
                    .filter(row -> !row.pending())
                    .filter(row -> row.amount().signum() != 0)
                    .filter(row -> !row.bookingDate().isBefore(form.from()) && !row.bookingDate().isAfter(form.to()))
                    .filter(form.filter())
                    .toList();
            incoming = sum(rows.stream().filter(row -> row.amount().signum() > 0));
            outgoing = sum(rows.stream().filter(row -> row.amount().signum() < 0));
            if (rows.isEmpty()) {
                errors.add("Im Zeitraum gibt es keine Umsätze"
                        + (form.filter().isEmpty() ? "." : ", die den Filter erfüllen."));
            }
            List<BookingRow> missing = rows.stream().filter(row -> row.ledgerAccountNumber() == null).toList();
            if (!missing.isEmpty()) {
                LocalDate first = missing.stream().map(BookingRow::bookingDate).min(Comparator.naturalOrder())
                        .orElseThrow();
                errors.add(missing.size() + (missing.size() == 1 ? " Umsatz hat" : " Umsätze haben")
                        + " kein Sachkonto (frühester am " + first.format(DATE) + ").");
            }
            if (bankAccountValid) {
                String lengths = rows.stream().map(BookingRow::ledgerAccountNumber)
                        .filter(number -> number != null && number.length() != bankAccount.length())
                        .distinct().sorted().collect(Collectors.joining(", "));
                if (!lengths.isEmpty()) {
                    errors.add("Sachkonten mit anderer Stellenzahl als das Bankkonto (" + bankAccount.length()
                            + "): " + lengths + ".");
                }
            }
        }
        return new Evaluation(account, rows, new DatevExportPreview(rows.size(), incoming, outgoing, errors));
    }

    private static BigDecimal sum(Stream<BookingRow> rows) {
        return rows.map(BookingRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Buchungstext: Gegenpartei und aufbereiteter Verwendungszweck. */
    static String text(BookingRow row) {
        return Stream.of(row.counterparty(), row.displayPurpose())
                .filter(part -> part != null && !part.isBlank())
                .map(String::strip)
                .collect(Collectors.joining(" "));
    }

    private static void write(Path file, byte[] bytes) {
        Path temp = null;
        try {
            temp = Files.createTempFile(file.getParent(), ".datev-", ".tmp");
            Files.write(temp, bytes);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Die Exportdatei konnte nicht geschrieben werden: " + e.getMessage(), e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException e) {
                    log.warn("Temporäre Exportdatei konnte nicht gelöscht werden", e);
                }
            }
        }
    }

    private Account account(long id) {
        return accounts.findById(id).orElseThrow(() -> new NoSuchElementException("Konto nicht gefunden: " + id));
    }

    private static String name(Account account) {
        if (account.getName() != null && !account.getName().isBlank()) {
            return account.getName();
        }
        return account.getAccountType() != null ? account.getAccountType() : account.identifier();
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
