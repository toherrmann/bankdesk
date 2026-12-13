package de.bankdesk.service;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.TransferOrder;
import de.bankdesk.bank.TransferResult;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.domain.Transfer;
import de.bankdesk.domain.TransferStatus;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.TransferRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Überweisungen: {@link #prepare} prüft die Eingaben und liefert die Daten für die
 * Bestätigungsansicht, {@link #execute} sendet den bestätigten Auftrag an die Bank und
 * protokolliert das Ergebnis. Empfängerprüfung und TAN laufen dabei über die BankInteraction.
 */
@Service
@Slf4j
public class TransferService {

    static final int MAX_NAME = 70;
    static final int MAX_PURPOSE = 140;
    static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999.99");

    /** Zeichensatz der Deutschen Kreditwirtschaft für SEPA (Latin plus Umlaute, ß, &amp;, *, $, %). */
    private static final Pattern SEPA_CHARS = Pattern.compile("[A-Za-z0-9 /?:().,'+\\-ÄÖÜäöüß&*$%]*");
    private static final Pattern BIC = Pattern.compile("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?");

    private final AccountRepository accountRepository;
    private final TransferRepository transferRepository;
    private final BankConnector connector;
    private final PinService pins;
    private final TransactionTemplate tx;
    private final Clock clock;

    /** Meldung für Konten, für die die Bank laut UPD keine Überweisung freigeschaltet hat (z. B. flatex). */
    public static final String NO_TRANSFER = "Für dieses Konto erlaubt die Bank keine Überweisung per FinTS.";

    public TransferService(AccountRepository accountRepository, TransferRepository transferRepository,
                           BankConnector connector, PinService pins, PlatformTransactionManager transactionManager,
                           Clock clock) {
        this.accountRepository = accountRepository;
        this.transferRepository = transferRepository;
        this.connector = connector;
        this.pins = pins;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Prüft die Eingaben. Speichert nichts und spricht nicht mit der Bank. */
    public TransferPreview prepare(TransferForm form) {
        List<String> errors = new ArrayList<>();

        Account account = form.accountId() == null ? null
                : tx.execute(s -> accountRepository.findWithBankAccessById(form.accountId()).orElse(null));
        AccountView view = account == null ? null : AccountView.of(account);
        if (account == null) {
            errors.add("Bitte ein Auftraggeberkonto wählen.");
        } else if (account.getBankAccess().isPsd2() || !view.allows(BankJobs.TRANSFER)) {
            // PSD2-Zugänge (Enable Banking) können nur abrufen.
            errors.add(NO_TRANSFER);
        } else if (form.instant() && !view.allows(BankJobs.INSTANT_TRANSFER)) {
            errors.add("Für dieses Konto erlaubt die Bank keine Echtzeitüberweisung.");
        }

        String name = trim(form.recipientName());
        if (name.isEmpty()) {
            errors.add("Bitte den Namen des Empfängers eingeben.");
        } else if (name.length() > MAX_NAME) {
            errors.add("Der Name des Empfängers darf höchstens " + MAX_NAME + " Zeichen haben.");
        } else if (!SEPA_CHARS.matcher(name).matches()) {
            errors.add("Der Name des Empfängers enthält nicht erlaubte Zeichen.");
        }

        String iban = Ibans.normalize(form.recipientIban());
        if (!Ibans.isValid(iban)) {
            errors.add("Die IBAN ist ungültig (Länge oder Prüfziffer stimmt nicht).");
        }

        String bic = trim(form.recipientBic()).toUpperCase(Locale.ROOT).replace(" ", "");
        if (!bic.isEmpty() && !BIC.matcher(bic).matches()) {
            errors.add("Die BIC ist ungültig (8 oder 11 Zeichen).");
        }

        BigDecimal amount = null;
        try {
            amount = Amounts.parse(form.amountText());
            if (amount.signum() <= 0) {
                errors.add("Der Betrag muss größer als 0 sein.");
            } else if (amount.compareTo(MAX_AMOUNT) > 0) {
                errors.add("Der Betrag ist zu hoch.");
            }
        } catch (IllegalArgumentException e) {
            errors.add(trim(form.amountText()).isEmpty() ? "Bitte einen Betrag eingeben." : e.getMessage());
        }

        String purpose = trim(form.purpose());
        if (purpose.length() > MAX_PURPOSE) {
            errors.add("Der Verwendungszweck darf höchstens " + MAX_PURPOSE + " Zeichen haben.");
        } else if (!SEPA_CHARS.matcher(purpose).matches()) {
            errors.add("Der Verwendungszweck enthält nicht erlaubte Zeichen.");
        }

        LocalDate date = form.executionDate();
        if (date != null && !date.isAfter(LocalDate.now(clock))) {
            errors.add("Der Termin muss in der Zukunft liegen (für heute: ohne Termin überweisen).");
        }
        if (date != null && form.instant()) {
            errors.add("Echtzeitüberweisungen sind nur ohne Termin möglich.");
        }

        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        BankAccess access = account.getBankAccess();
        String owner = account.getOwnerName() != null && !account.getOwnerName().isBlank()
                ? account.getOwnerName() : access.getName();
        return new TransferPreview(account.getId(), view.displayName(), account.getIban(), owner,
                name, iban, bic.isEmpty() ? null : bic, amount, "EUR", purpose, date, form.instant());
    }

    /**
     * Sendet den bestätigten Auftrag. Blockiert (PIN, Empfängerprüfung, TAN); nicht im JavaFX-Thread
     * aufrufen. Die PIN wird danach überschrieben. Bei Abbruch oder Fehler wird das Protokoll
     * entsprechend gesetzt und die Exception weitergereicht.
     */
    public TransferOutcome execute(TransferPreview preview, PinEntry entry) {
        char[] pin = null;
        try {
            Account account = tx.execute(s -> accountRepository.findWithBankAccessById(preview.accountId())
                    .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden.")));
            BankAccess access = account.getBankAccess();
            if (access.isPsd2()) {
                throw new IllegalStateException(NO_TRANSFER);
            }
            // Vor dem Protokolleintrag: ohne PIN wird nichts versucht.
            pin = pins.resolve(access, entry);
            long transferId = tx.execute(s -> createDraft(account, preview));

            TransferResult result;
            try {
                result = connector.transfer(
                        new BankLogin(access.getBankCode(), access.getUserId(), pin, access.getTanMethod()),
                        new BankEndpoint(access.getFintsUrl()),
                        new TransferOrder(preview.sourceIban(), preview.ownerName(), preview.recipientName(),
                                preview.recipientIban(), preview.recipientBic(), preview.amount(),
                                preview.currency(), preview.purpose(), preview.executionDate(),
                                preview.instant()));
            } catch (UserCancelledException e) {
                finish(transferId, TransferStatus.ABGEBROCHEN, "Vom Benutzer abgebrochen.");
                throw e;
            } catch (WrongPinException e) {
                finish(transferId, TransferStatus.FEHLGESCHLAGEN, "PIN abgelehnt.");
                throw pins.rejected(access, entry, e);
            } catch (RuntimeException e) {
                finish(transferId, TransferStatus.FEHLGESCHLAGEN, e.getMessage());
                throw e;
            }
            finish(transferId, TransferStatus.GESENDET, result.message());
            String pinWarning = pins.accepted(access, entry, pin);
            return new TransferOutcome(transferId, TransferStatus.GESENDET, result.message(), pinWarning);
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    private long createDraft(Account account, TransferPreview preview) {
        Transfer transfer = new Transfer();
        transfer.setAccount(account);
        transfer.setRecipientName(preview.recipientName());
        transfer.setRecipientIban(preview.recipientIban());
        transfer.setRecipientBic(preview.recipientBic());
        transfer.setAmount(preview.amount());
        transfer.setCurrency(preview.currency());
        transfer.setPurpose(preview.purpose());
        transfer.setExecutionDate(preview.executionDate());
        transfer.setInstant(preview.instant());
        transfer.setStatus(TransferStatus.ENTWURF);
        transfer.setCreatedAt(LocalDateTime.now(clock));
        return transferRepository.save(transfer).getId();
    }

    private void finish(long transferId, TransferStatus status, String message) {
        // Ohne Empfänger und Betrag; die stehen im Überweisungsprotokoll der Datenbank.
        log.info("Überweisung {}: {} ({})", transferId, status, message);
        tx.executeWithoutResult(s -> transferRepository.findById(transferId).ifPresent(transfer -> {
            transfer.setStatus(status);
            transfer.setExecutedAt(LocalDateTime.now(clock));
            transfer.setBankMessage(message == null ? null
                    : message.substring(0, Math.min(message.length(), 2000)));
        }));
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
