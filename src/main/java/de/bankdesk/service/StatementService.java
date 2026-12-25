package de.bankdesk.service;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.AccountStatements;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.StatementRequest;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.StatementData;
import de.bankdesk.bank.StatementsResult;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.AccountStatement;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.AccountStatementRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Elektronische Kontoauszüge (PDF): neue Auszüge abrufen, im Archivordner ablegen ({@link StatementArchive}) und je
 * Auszug eine Zeile speichern. Erneut gelieferte Auszüge erkennt die Prüfsumme. Verlangt die Bank eine
 * Empfangsquittung, wird sie gespeichert und beim nächsten Abruf in derselben Sitzung gesendet (eine TAN pro Abruf).
 * Wie bei {@link StandingOrderService} läuft während des Bankaufrufs keine Transaktion, die PIN wird danach
 * überschrieben.
 */
@Service
@Slf4j
public class StatementService {

    static final String NO_STATEMENTS = "Für dieses Konto erlaubt die Bank keinen Abruf elektronischer "
            + "Kontoauszüge per FinTS.";

    private final AccountRepository accountRepository;
    private final AccountStatementRepository statementRepository;
    private final StatementArchive archive;
    private final BankConnector connector;
    private final PinService pins;
    private final TransactionTemplate tx;
    private final Clock clock;

    public StatementService(AccountRepository accountRepository, AccountStatementRepository statementRepository,
                            StatementArchive archive, BankConnector connector, PinService pins,
                            PlatformTransactionManager transactionManager, Clock clock) {
        this.accountRepository = accountRepository;
        this.statementRepository = statementRepository;
        this.archive = archive;
        this.connector = connector;
        this.pins = pins;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // ---- Lesen ------------------------------------------------------------------------------

    /** FinTS-Konten mit IBAN, bei denen die Bank elektronische Kontoauszüge zulässt (unbekannt = ja). */
    public List<AccountView> accounts() {
        return tx.execute(s -> accountRepository.findAllByOrderByBankAccessNameAscNameAscIbanAsc().stream()
                .filter(account -> account.getBankAccess().isFints())
                .map(AccountView::of)
                .filter(StatementService::supportsStatements)
                .toList());
    }

    /** Archivierte Auszüge eines Kontos, neueste zuerst. */
    public Optional<StatementsView> statements(long accountId) {
        return tx.execute(s -> accountRepository.findWithBankAccessById(accountId).map(account -> new StatementsView(
                AccountView.of(account), account.getStatementsFetchedAt(),
                statementRepository
                        .findByAccountIdOrderByStatementYearDescStatementNumberDescEndDateDescFetchedAtDesc(accountId)
                        .stream().map(StatementRow::of).toList())));
    }

    /** Konto mit IBAN (kein Depot), für das die Bank HKEKP oder HKEKA zulässt (unbekannt = ja). */
    public static boolean supportsStatements(AccountView account) {
        return account.iban() != null && !account.isDepot()
                && (account.allows(BankJobs.STATEMENT_PDF) || account.allows(BankJobs.STATEMENT));
    }

    /** PDF-Datei eines archivierten Auszugs; Meldung, wenn sie im Archivordner fehlt. */
    public Path file(long statementId) {
        String relative = tx.execute(s -> statementRepository.findById(statementId)
                .map(AccountStatement::getFilePath)
                .orElseThrow(() -> new IllegalArgumentException("Kontoauszug nicht gefunden.")));
        Path path = archive.resolve(relative);
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("Die Datei des Kontoauszugs fehlt im Archivordner: " + path);
        }
        return path;
    }

    /** Ordner der Auszüge eines Kontos (wird angelegt, damit er sich öffnen lässt). */
    public Path folder(long accountId) {
        String iban = tx.execute(s -> accountRepository.findById(accountId).map(Account::getIban)
                .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden.")));
        Path dir = iban == null ? archive.root() : archive.accountDir(iban);
        try {
            Files.createDirectories(dir);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Archivordner kann nicht angelegt werden: " + dir, e);
        }
        return dir;
    }

    // ---- Abruf ------------------------------------------------------------------------------

    /**
     * Holt neue Auszüge, sendet offene Quittungen mit und archiviert, was noch nicht da ist. Blockiert (PIN, ggf.
     * TAN); nicht im JavaFX-Thread aufrufen.
     */
    public StatementsFetchOutcome fetch(long accountId, PinEntry entry) {
        char[] pin = null;
        try {
            Account account = tx.execute(s -> accountRepository.findWithBankAccessById(accountId)
                    .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden.")));
            BankAccess access = account.getBankAccess();
            if (!access.isFints() || !supportsStatements(AccountView.of(account))) {
                throw new IllegalStateException(NO_STATEMENTS);
            }
            List<byte[]> pendingReceipts = tx.execute(s -> statementRepository
                    .findByAccountIdAndReceiptIsNotNull(accountId).stream()
                    .map(AccountStatement::getReceipt).toList());
            pin = pins.resolve(access, entry);
            StatementsResult result;
            try {
                result = connector.fetchStatements(login(access, pin), new BankEndpoint(access.getFintsUrl()),
                        account.getIban(), pendingReceipts);
            } catch (WrongPinException e) {
                throw pins.rejected(access, entry, e);
            }
            StatementsFetchOutcome outcome = stored(accountId, account.getIban(), result, null);
            String pinWarning = pins.accepted(access, entry, pin);
            return new StatementsFetchOutcome(outcome.added(), outcome.duplicates(), outcome.confirmedReceipts(),
                    outcome.warnings(), pinWarning);
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    /**
     * Holt die Auszüge aller Konten eines Zugangs, die elektronische Kontoauszüge erlauben, in <b>einer</b> Sitzung
     * (eine TAN). Scheitert ein Konto, bleiben die übrigen gespeichert und der Fehler steht in seinem Ergebnis.
     * Blockiert (PIN, ggf. TAN); nicht im JavaFX-Thread aufrufen.
     */
    public AccessFetchOutcome<StatementsFetchOutcome> fetchAll(long accessId, PinEntry entry) {
        char[] pin = null;
        try {
            List<Account> accounts = tx.execute(s -> accountRepository.findByBankAccessIdOrderByNameAscIbanAsc(accessId)
                    .stream()
                    .filter(account -> account.getBankAccess().isFints())
                    .filter(account -> supportsStatements(AccountView.of(account)))
                    .toList());
            if (accounts.isEmpty()) {
                return new AccessFetchOutcome<>(List.of(), null);
            }
            BankAccess access = accounts.getFirst().getBankAccess();
            List<StatementRequest> requests = tx.execute(s -> accounts.stream()
                    .map(account -> new StatementRequest(account.getIban(), statementRepository
                            .findByAccountIdAndReceiptIsNotNull(account.getId()).stream()
                            .map(AccountStatement::getReceipt).toList()))
                    .toList());
            pin = pins.resolve(access, entry);
            List<AccountStatements> results;
            try {
                results = connector.fetchStatements(login(access, pin), new BankEndpoint(access.getFintsUrl()),
                        requests);
            } catch (WrongPinException e) {
                throw pins.rejected(access, entry, e);
            }
            List<AccessFetchOutcome.AccountResult<StatementsFetchOutcome>> outcomes = new ArrayList<>();
            for (int i = 0; i < accounts.size(); i++) {
                Account account = accounts.get(i);
                AccountStatements result = results.get(i);
                AccountView view = AccountView.of(account);
                if (result.error() != null) {
                    outcomes.add(new AccessFetchOutcome.AccountResult<>(view, null, result.error()));
                    continue;
                }
                try {
                    outcomes.add(new AccessFetchOutcome.AccountResult<>(view,
                            stored(account.getId(), account.getIban(), result.result(), null), null));
                } catch (RuntimeException e) {
                    log.error("Kontoauszüge für Konto {} konnten nicht archiviert werden.", account.getId(), e);
                    outcomes.add(new AccessFetchOutcome.AccountResult<>(view, null,
                            "Kontoauszüge konnten nicht archiviert werden: " + e.getMessage()));
                }
            }
            return new AccessFetchOutcome<>(outcomes, pins.accepted(access, entry, pin));
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    /** Archiviert das Ergebnis eines Kontos und fasst es für die Meldung zusammen. */
    private StatementsFetchOutcome stored(long accountId, String iban, StatementsResult result, String pinWarning) {
        int[] counts = store(accountId, iban, result);
        int confirmed = result.confirmedReceipts() == null ? 0 : result.confirmedReceipts().size();
        log.info("Kontoauszüge für Konto {}: {} neu, {} schon archiviert, {} Quittungen angenommen.", accountId,
                counts[0], counts[1], confirmed);
        return new StatementsFetchOutcome(counts[0], counts[1], confirmed,
                result.warnings() == null ? List.of() : result.warnings(), pinWarning);
    }

    /**
     * Archiviert in einer Transaktion; schlägt sie fehl, werden die dabei geschriebenen Dateien wieder entfernt.
     *
     * @return neu archivierte und doppelte Auszüge
     */
    private int[] store(long accountId, String iban, StatementsResult result) {
        List<String> written = new ArrayList<>();
        try {
            return tx.execute(s -> {
                Account account = accountRepository.findWithBankAccessById(accountId)
                        .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden."));
                LocalDateTime now = LocalDateTime.now(clock);
                int added = 0;
                int duplicates = 0;
                Set<String> seen = new HashSet<>();
                List<StatementData> statements = result.statements() == null ? List.of() : result.statements();
                for (StatementData statement : statements) {
                    String sha = sha256(statement.pdf());
                    if (!seen.add(sha) || statementRepository.existsByAccountIdAndSha256(accountId, sha)) {
                        duplicates++;
                        continue;
                    }
                    String path = archive.store(iban, statement, sha, now.toLocalDate());
                    written.add(path);
                    AccountStatement entity = new AccountStatement();
                    entity.setAccount(account);
                    entity.setStatementYear(statement.year());
                    entity.setStatementNumber(statement.number());
                    entity.setStartDate(statement.startDate());
                    entity.setEndDate(statement.endDate());
                    entity.setCreatedDate(statement.createdDate());
                    entity.setBankFileName(statement.fileName());
                    entity.setFilePath(path);
                    entity.setSha256(sha);
                    entity.setSize(statement.pdf().length);
                    entity.setFetchedAt(now);
                    entity.setReceipt(statement.receipt());
                    statementRepository.save(entity);
                    added++;
                }
                List<byte[]> confirmed = result.confirmedReceipts() == null ? List.of() : result.confirmedReceipts();
                if (!confirmed.isEmpty()) {
                    for (AccountStatement pending : statementRepository.findByAccountIdAndReceiptIsNotNull(accountId)) {
                        if (confirmed.stream().anyMatch(receipt -> Arrays.equals(receipt, pending.getReceipt()))) {
                            pending.setReceipt(null);
                        }
                    }
                }
                account.setStatementsFetchedAt(now);
                if (result.tanMethod() != null) {
                    account.getBankAccess().setTanMethod(result.tanMethod());
                }
                return new int[]{added, duplicates};
            });
        } catch (RuntimeException e) {
            written.forEach(archive::deleteQuietly);
            throw e;
        }
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nicht verfügbar.", e);
        }
    }

    private static BankLogin login(BankAccess access, char[] pin) {
        return new BankLogin(access.getBankCode(), access.getUserId(), pin, access.getTanMethod(),
                access.getName());
    }
}
