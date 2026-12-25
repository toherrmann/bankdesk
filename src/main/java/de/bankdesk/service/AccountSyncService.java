package de.bankdesk.service;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.bank.amazon.AmazonConnector;
import de.bankdesk.bank.amazon.AmazonResult;
import de.bankdesk.bank.psd2.ConsentRequiredException;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.bank.psd2.Psd2Credentials;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.Ibans;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.ImportFilterContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Ruft Konten, Salden und Umsätze eines Zugangs bei der Bank ab und gleicht sie mit der
 * Datenbank ab. Konten werden über die IBAN wiedererkannt, Umsätze über ihren Fingerprint
 * (siehe {@link BookingFingerprint}); bekannte Umsätze werden nicht erneut gespeichert.
 *
 * <p>Der Bankaufruf kann Minuten dauern (TAN). Er läuft deshalb außerhalb einer Datenbank-
 * Transaktion; gelesen und gespeichert wird jeweils in einer eigenen, kurzen Transaktion.
 *
 * <p>PSD2-Zugänge (Enable Banking) laufen ohne PIN über den {@link Psd2Connector} und werden genauso gespeichert.
 */
@Slf4j
@Service
public class AccountSyncService {

    /** Ab so viel Restlaufzeit weist der PSD2-Abruf auf die ablaufende Freigabe hin. */
    static final java.time.Duration CONSENT_WARNING = java.time.Duration.ofDays(14);

    private final BankAccessRepository accessRepository;
    private final AccountRepository accountRepository;
    private final BookingRepository bookingRepository;
    private final BankConnector connector;
    private final PinService pins;
    private final Psd2Connector psd2;
    private final Psd2KeyStore psd2Keys;
    private final AmazonConnector amazon;
    private final AmazonOrderStore amazonOrders;
    private final PendingBookingService pendingBookings;
    private final ImportFilterChain importFilters;
    private final DepotStore depots;
    private final BalanceHistory balanceHistory;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AccountSyncService(BankAccessRepository accessRepository, AccountRepository accountRepository,
                              BookingRepository bookingRepository, BankConnector connector, PinService pins,
                              Psd2Connector psd2, Psd2KeyStore psd2Keys, AmazonConnector amazon, AmazonOrderStore amazonOrders,
                              PendingBookingService pendingBookings, ImportFilterChain importFilters,
                              DepotStore depots, BalanceHistory balanceHistory,
                              PlatformTransactionManager transactionManager, Clock clock) {
        this.accessRepository = accessRepository;
        this.accountRepository = accountRepository;
        this.bookingRepository = bookingRepository;
        this.connector = connector;
        this.pins = pins;
        this.psd2 = psd2;
        this.psd2Keys = psd2Keys;
        this.amazon = amazon;
        this.amazonOrders = amazonOrders;
        this.pendingBookings = pendingBookings;
        this.importFilters = importFilters;
        this.depots = depots;
        this.balanceHistory = balanceHistory;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Ruft Konten und Salden ab, mit {@code withBookings} zusätzlich die Umsätze aller Konten.
     * Blockiert; nicht im JavaFX-Thread aufrufen. Die PIN wird danach überschrieben. Bei einem PSD2-Zugang
     * spielt die PIN keine Rolle (siehe {@link #synchronizePsd2}).
     *
     * @throws PinRequiredException      keine PIN eingegeben und keine gespeichert
     * @throws de.bankdesk.bank.WrongPinException PIN abgelehnt (eine gespeicherte ist dann gelöscht)
     * @throws ConsentRequiredException  PSD2-Zugang ohne gültige Freigabe
     */
    public SyncSummary synchronize(long accessId, PinEntry entry, boolean withBookings) {
        char[] pin = null;
        try {
            BankAccess access = tx.execute(s -> accessRepository.findById(accessId)
                    .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden.")));
            if (access.isPsd2()) {
                return synchronizePsd2(access, withBookings);
            }
            if (access.isAmazon()) {
                return synchronizeAmazon(access, withBookings);
            }
            pin = pins.resolve(access, entry);
            SyncRequest request = withBookings
                    ? SyncRequest.withBookings(tx.execute(s -> bookingsSince(accessId)))
                    : SyncRequest.accountsAndBalances();

            SyncResult result;
            try {
                result = connector.synchronize(
                        new BankLogin(access.getBankCode(), access.getUserId(), pin, access.getTanMethod(),
                                access.getName()),
                        new BankEndpoint(access.getFintsUrl()),
                        request);
            } catch (WrongPinException e) {
                throw pins.rejected(access, entry, e);
            }
            String pinWarning = pins.accepted(access, entry, pin);

            SyncSummary summary = tx.execute(s -> store(accessId, request, result));
            if (pinWarning != null) {
                List<String> warnings = new ArrayList<>(summary.warnings());
                warnings.add(pinWarning);
                summary = summary.withWarnings(warnings);
            }
            log.info("Abruf für Zugang {}: {} Konten ({} neu), {} neue Umsätze, {} Hinweise.", accessId,
                    summary.accounts(), summary.newAccounts(), summary.newBookings(), summary.warnings().size());
            summary.warnings().forEach(warning -> log.warn("Abruf für Zugang {}: {}", accessId, warning));
            return summary;
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    /**
     * PSD2: Ohne Session oder nach ihrem Ablauf wird ohne Bankkontakt eine neue Freigabe verlangt. Lehnt die Bank
     * die Session ab, wird sie verworfen. Der Schlüssel kommt aus dem Schlüsselbund und wird danach überschrieben.
     */
    private SyncSummary synchronizePsd2(BankAccess access, boolean withBookings) {
        long accessId = access.getId();
        if (access.getPsd2SessionId() == null || access.getPsd2ValidUntil() == null
                || !access.getPsd2ValidUntil().isAfter(LocalDateTime.now(clock))) {
            throw new ConsentRequiredException("Für „" + access.getName() + "“ ist eine Freigabe bei der Bank nötig.");
        }
        char[] key = psd2Keys.load(access.getPsd2ApplicationId()).orElseThrow(
                () -> Psd2KeyStore.missingKey(access.getPsd2ApplicationId(), psd2Keys.isAvailable()));
        Psd2Credentials credentials = new Psd2Credentials(access.getPsd2ApplicationId(), key);
        try {
            SyncRequest request = withBookings
                    ? SyncRequest.withBookings(tx.execute(s -> bookingsSince(accessId)))
                    : SyncRequest.accountsAndBalances();
            SyncResult result;
            try {
                result = psd2.synchronize(credentials, access.getPsd2SessionId(), request);
            } catch (ConsentRequiredException e) {
                tx.executeWithoutResult(s -> accessRepository.findById(accessId)
                        .ifPresent(a -> a.setPsd2SessionId(null)));
                log.info("PSD2-Freigabe für Zugang {} abgelaufen; Session verworfen.", accessId);
                throw e;
            }
            SyncSummary summary = tx.execute(s -> store(accessId, request, result));
            LocalDateTime validUntil = access.getPsd2ValidUntil();
            if (validUntil.isBefore(LocalDateTime.now(clock).plus(CONSENT_WARNING))) {
                List<String> warnings = new ArrayList<>(summary.warnings());
                warnings.add("Die Freigabe für „" + access.getName() + "“ läuft am "
                        + validUntil.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                        + " ab. Bitte unter „Bank-Zugänge“ mit „Freigabe erneuern“ verlängern.");
                summary = summary.withWarnings(warnings);
            }
            log.info("PSD2-Abruf für Zugang {}: {} Konten ({} neu), {} neue Umsätze, {} Hinweise.", accessId,
                    summary.accounts(), summary.newAccounts(), summary.newBookings(), summary.warnings().size());
            summary.warnings().forEach(warning -> log.warn("PSD2-Abruf für Zugang {}: {}", accessId, warning));
            return summary;
        } finally {
            credentials.wipe();
        }
    }

    /**
     * Amazon: ohne PIN; angemeldet wird bei Bedarf im Browserfenster ({@link AmazonConnector}). Gespeichert wird wie
     * bei den Banken (Fingerprint, Duplikaterkennung, Import-Filter).
     */
    private SyncSummary synchronizeAmazon(BankAccess access, boolean withBookings) {
        long accessId = access.getId();
        SyncRequest request = withBookings
                ? SyncRequest.withBookings(tx.execute(s -> bookingsSince(accessId)))
                : SyncRequest.accountsAndBalances();
        AmazonResult result = amazon.synchronize(request);
        // Bestellungen zuerst: der Import-Filter „Amazon-Artikel“ setzt daraus den Zweck der neuen Umsätze.
        SyncSummary summary = tx.execute(s -> {
            amazonOrders.store(accessRepository.findById(accessId).orElseThrow(), result.orders());
            return store(accessId, request, result.sync());
        });
        log.info("Amazon-Abruf für Zugang {}: {} Konten ({} neu), {} neue Umsätze, {} Hinweise.", accessId,
                summary.accounts(), summary.newAccounts(), summary.newBookings(), summary.warnings().size());
        // Hinweise enthalten nur Anzahlen und den Ordner der Strukturprobe, keine Bestelldaten
        summary.warnings().forEach(warning -> log.warn("Amazon-Abruf für Zugang {}: {}", accessId, warning));
        return summary;
    }

    /**
     * Beim nächsten Umsatzabruf alle Umsätze holen, die die Bank für das Konto bereitstellt, statt ab dem
     * letzten Buchungstag (z. B. wenn die Bank beim ersten Abruf nur 90 Tage geliefert hat). Vorhandene
     * Umsätze bleiben; die Duplikaterkennung verhindert doppelte, weil ganze Tage abgerufen werden.
     */
    public void requestFullHistory(long accountId) {
        tx.executeWithoutResult(status -> accountRepository.findById(accountId).ifPresent(account -> {
            account.setBookingHistoryComplete(false);
            log.info("Konto {}: gesamte Umsatzhistorie wird beim nächsten Abruf neu angefordert.", accountId);
        }));
    }

    /**
     * Je Konto: ab dem letzten bekannten Buchungstag (inklusive, damit der Tag vollständig ist).
     * Konten, deren Umsätze noch nie vollständig abgerufen wurden (neue Konten und solche aus der
     * Zeit des 90-Tage-Abrufs), fehlen in der Map und bekommen alle Umsätze, die die Bank liefert.
     * Die Duplikaterkennung bleibt dabei stabil, weil immer ganze Tage abgerufen werden.
     */
    private Map<String, LocalDate> bookingsSince(long accessId) {
        Map<String, LocalDate> since = new HashMap<>();
        for (Account account : accountRepository.findByBankAccessIdOrderByNameAscIbanAsc(accessId)) {
            if (!account.isBookingHistoryComplete()) {
                continue;
            }
            // Amazon ohne gespeicherte Zahlung: wieder von vorn lesen. Sonst hielte ein Abruf, der nichts erkannt
            // hat (Seite nicht fertig geladen, Aufbau geändert), alle älteren Zahlungen für schon bekannt.
            boolean amazon = account.getBankAccess().isAmazon();
            (account.isDepot() ? depots.latestTradeDate(account.getId())
                    : bookingRepository.findLatestBookingDate(account.getId()))
                    .or(() -> amazon ? Optional.empty() : Optional.ofNullable(account.getBookingsFetchedAt())
                            .map(LocalDateTime::toLocalDate))
                    .ifPresent(date -> since.put(account.identifier(), date));
        }
        return since;
    }

    private SyncSummary store(long accessId, SyncRequest request, SyncResult result) {
        BankAccess access = accessRepository.findById(accessId)
                .orElseThrow(() -> new IllegalStateException("Zugang wurde während des Abrufs gelöscht."));
        if (result.tanMethod() != null) {
            access.setTanMethod(result.tanMethod());
        }

        List<String> warnings = new ArrayList<>(result.warnings());
        int newAccounts = 0;
        int newBookings = 0;
        List<SyncSummary.AccountResult> accountResults = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now(clock);

        for (AccountData data : result.accounts()) {
            String iban = Ibans.normalize(data.iban());
            String number = iban.isEmpty() && data.accountNumber() != null && !data.accountNumber().isBlank()
                    ? data.accountNumber().strip() : null;
            if (iban.isEmpty() && number == null) {
                warnings.add("Ein Konto ohne IBAN und Kontonummer wurde übersprungen.");
                continue;
            }
            String key = data.key();
            Account account = (number == null
                    ? accountRepository.findByBankAccessIdAndIban(accessId, iban)
                    : accountRepository.findByBankAccessIdAndAccountNumber(accessId, number)).orElse(null);
            boolean isNew = account == null;
            if (isNew) {
                account = new Account();
                account.setBankAccess(access);
                account.setIban(number == null ? iban : null);
                account.setAccountNumber(number);
                newAccounts++;
            }
            account.setBic(data.bic());
            account.setName(data.name());
            account.setAccountType(data.accountType());
            account.setCurrency(data.currency());
            account.setOwnerName(data.ownerName());
            account.setAllowedJobs(data.allowedJobs() == null ? null
                    : String.join(",", new java.util.TreeSet<>(data.allowedJobs())));
            if (data.balance() != null) {
                account.setBalance(data.balance().amount());
                account.setBalanceTimestamp(data.balance().timestamp() != null ? data.balance().timestamp() : now);
            }
            account = accountRepository.save(account);
            if (data.balance() != null) {
                // Saldo-Historie: je Tag der zuletzt abgerufene Saldo
                balanceHistory.recordBalance(account, account.getBalanceTimestamp().toLocalDate(),
                        data.balance().amount(), data.balance().currency() != null ? data.balance().currency()
                                : account.getCurrency(), now);
            }

            Integer accountNewBookings = null;
            if (data.bookings() != null) {
                accountNewBookings = storeBookings(account, data.bookings(), warnings);
                balanceHistory.recordDayEnds(account, data.bookings(), account.getCurrency(), now);
                newBookings += accountNewBookings;
                account.setBookingsFetchedAt(now);
                if (request.sinceFor(key) == null) {
                    account.setBookingHistoryComplete(true);
                }
            }
            if (data.depot() != null) {
                Integer depotNew = depots.store(account, data.depot(), now.toLocalDate(), warnings);
                if (depotNew != null) {
                    accountNewBookings = depotNew;
                    newBookings += depotNew;
                    account.setBookingsFetchedAt(now);
                    if (request.sinceFor(key) == null) {
                        account.setBookingHistoryComplete(true);
                    }
                }
            }
            if (data.pendingBookings() != null) {
                // Vormerkungen nur im Speicher, nie in der Datenbank (siehe PendingBookingService)
                pendingBookings.replace(account.getId(), data.pendingBookings(), account.getCurrency());
            }
            String balanceCurrency = data.balance() == null || data.balance().currency() == null
                    ? account.getCurrency() : data.balance().currency();
            accountResults.add(new SyncSummary.AccountResult(key, displayName(account), isNew,
                    data.balance() == null ? null : data.balance().amount(), balanceCurrency, accountNewBookings,
                    data.pendingBookings() == null ? 0 : data.pendingBookings().size(), account.isDepot()));
        }
        return new SyncSummary(result.accounts().size(), newAccounts, newBookings, warnings, accountResults);
    }

    /** Anzeigename wie {@link AccountView#displayName()}: Bezeichnung, sonst Kontoart, sonst IBAN/Kontonummer. */
    private static String displayName(Account account) {
        if (account.getName() != null && !account.getName().isBlank()) {
            return account.getName();
        }
        if (account.getAccountType() != null && !account.getAccountType().isBlank()) {
            return account.getAccountType();
        }
        return Ibans.formatIdentifier(account.identifier());
    }

    private int storeBookings(Account account, List<BookingData> bookings, List<String> warnings) {
        List<BookingData> valid = new ArrayList<>();
        for (BookingData booking : bookings) {
            if (booking.bookingDate() == null || booking.amount() == null) {
                warnings.add("Ein Umsatz ohne Buchungsdatum oder Betrag auf " + displayName(account)
                        + " wurde übersprungen.");
            } else {
                valid.add(booking);
            }
        }

        // Ein Tag stammt aus genau einer Quelle: Tage mit importierten Umsätzen (CSV) überspringt der Abruf,
        // weil Bank und Export dieselben Buchungen verschieden aufbereiten (siehe BookingImportService).
        Set<LocalDate> imported = bookingRepository.findImportedBookingDates(account.getId());
        int before = valid.size();
        valid.removeIf(booking -> imported.contains(booking.bookingDate()));
        if (valid.size() < before) {
            log.info("Konto {}: {} Umsätze an Tagen mit importierten Umsätzen übersprungen.", account.getId(),
                    before - valid.size());
        }

        Set<String> known = new HashSet<>(bookingRepository.findFingerprintsByAccountId(account.getId()));
        List<String> fingerprints = BookingFingerprint.compute(account.identifier(), valid);
        List<BookingEntry> fresh = new ArrayList<>();
        Map<String, BookingData> knownWithExtras = new HashMap<>();
        for (int i = 0; i < valid.size(); i++) {
            if (known.add(fingerprints.get(i))) {
                fresh.add(toEntry(account, valid.get(i), fingerprints.get(i)));
            } else if (valid.get(i).balanceAfter() != null || valid.get(i).counterpartyEmail() != null) {
                knownWithExtras.put(fingerprints.get(i), valid.get(i));
            }
        }
        // Saldo und E-Mail der Gegenpartei für schon gespeicherte Umsätze nachtragen (z. B. nach „Gesamte
        // Umsatzhistorie neu abrufen …“); vorhandene Werte bleiben. Beide gehören nicht zum Fingerprint.
        if (!knownWithExtras.isEmpty()) {
            for (BookingEntry entry : bookingRepository.findByAccountIdAndFingerprintIn(account.getId(),
                    knownWithExtras.keySet())) {
                BookingData data = knownWithExtras.get(entry.getFingerprint());
                if (entry.getBalanceAfter() == null) {
                    entry.setBalanceAfter(data.balanceAfter());
                }
                if (entry.getCounterpartyEmail() == null) {
                    entry.setCounterpartyEmail(truncate(data.counterpartyEmail(), 320));
                }
            }
        }
        // Import-Filter (z. B. Sachkonten-Regeln) nach dem Fingerprint: sie ändern dessen Felder nicht.
        importFilters.apply(fresh, new ImportFilterContext(account.getId(), ImportFilterContext.Trigger.BANK));
        bookingRepository.saveAll(fresh);
        return fresh.size();
    }

    private static BookingEntry toEntry(Account account, BookingData data, String fingerprint) {
        BookingEntry entry = new BookingEntry();
        entry.setAccount(account);
        entry.setBookingDate(data.bookingDate());
        entry.setValueDate(data.valueDate());
        entry.setAmount(data.amount());
        entry.setCurrency(data.currency() != null ? data.currency() : account.getCurrency());
        entry.setCounterparty(data.counterpartyName());
        entry.setCounterpartyIban(data.counterpartyIban());
        entry.setCounterpartyEmail(truncate(data.counterpartyEmail(), 320));
        entry.setPurpose(truncate(data.purpose(), 2000));
        if (data.purposeLines() != null) {
            entry.setPurposeLines(truncate(String.join("\n", data.purposeLines().stream()
                    .filter(java.util.Objects::nonNull).toList()), 2000));
        }
        entry.setBankReference(data.bankReference());
        entry.setBalanceAfter(data.balanceAfter());
        entry.setFingerprint(fingerprint);
        return entry;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
