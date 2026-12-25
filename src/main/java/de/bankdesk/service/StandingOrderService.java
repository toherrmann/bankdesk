package de.bankdesk.service;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.AccountOrders;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.OrderResult;
import de.bankdesk.bank.OrdersResult;
import de.bankdesk.bank.Schedule;
import de.bankdesk.bank.ScheduledTransferData;
import de.bankdesk.bank.StandingOrderData;
import de.bankdesk.bank.StandingOrderOrder;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.ScheduledTransfer;
import de.bankdesk.domain.StandingOrder;
import de.bankdesk.domain.Transfer;
import de.bankdesk.domain.TransferKind;
import de.bankdesk.domain.TransferStatus;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.ScheduledTransferRepository;
import de.bankdesk.repo.StandingOrderRepository;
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
import java.util.Optional;
import java.util.function.Function;

/**
 * Daueraufträge und Terminüberweisungen eines Kontos: Bestand abrufen und speichern, Daueraufträge anlegen, ändern und
 * löschen, Terminüberweisungen löschen. Wie bei {@link TransferService} läuft während des Bankaufrufs keine
 * Transaktion (TAN kann dauern), die PIN wird danach überschrieben, und jeder Auftrag steht im Überweisungsprotokoll.
 */
@Service
@Slf4j
public class StandingOrderService {

    static final String NO_ORDERS = "Für dieses Konto erlaubt die Bank keine Daueraufträge oder Terminüberweisungen "
            + "per FinTS.";

    private final AccountRepository accountRepository;
    private final StandingOrderRepository standingOrderRepository;
    private final ScheduledTransferRepository scheduledTransferRepository;
    private final TransferRepository transferRepository;
    private final BankConnector connector;
    private final PinService pins;
    private final TransactionTemplate tx;
    private final Clock clock;

    public StandingOrderService(AccountRepository accountRepository,
                                StandingOrderRepository standingOrderRepository,
                                ScheduledTransferRepository scheduledTransferRepository,
                                TransferRepository transferRepository, BankConnector connector, PinService pins,
                                PlatformTransactionManager transactionManager, Clock clock) {
        this.accountRepository = accountRepository;
        this.standingOrderRepository = standingOrderRepository;
        this.scheduledTransferRepository = scheduledTransferRepository;
        this.transferRepository = transferRepository;
        this.connector = connector;
        this.pins = pins;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // ---- Lesen ------------------------------------------------------------------------------

    /** FinTS-Konten mit IBAN, bei denen die Bank Daueraufträge oder Terminüberweisungen zulässt (unbekannt = ja). */
    public List<AccountView> accounts() {
        return tx.execute(s -> accountRepository.findAllByOrderByBankAccessNameAscNameAscIbanAsc().stream()
                .filter(account -> account.getBankAccess().isFints() && account.getIban() != null)
                .map(AccountView::of)
                .filter(StandingOrderService::supportsOrders)
                .toList());
    }

    /** Gespeicherter Bestand eines Kontos. */
    public Optional<OrdersView> orders(long accountId) {
        return tx.execute(s -> accountRepository.findWithBankAccessById(accountId).map(account -> new OrdersView(
                AccountView.of(account), account.getOrdersFetchedAt(),
                standingOrderRepository.findByAccountIdOrderByRecipientNameAscIdAsc(accountId).stream()
                        .map(StandingOrderRow::of).toList(),
                scheduledTransferRepository.findByAccountIdOrderByExecutionDateAscIdAsc(accountId).stream()
                        .map(ScheduledTransferRow::of).toList())));
    }

    /** Konto mit IBAN, für das die Bank Daueraufträge oder Terminüberweisungen zulässt (unbekannt = ja). */
    public static boolean supportsOrders(AccountView account) {
        return account.iban() != null && !account.isDepot()
                && (account.allows(BankJobs.STANDING_ORDERS) || account.allows(BankJobs.SCHEDULED_TRANSFERS));
    }

    // ---- Abruf ------------------------------------------------------------------------------

    /**
     * Ruft den Bestand ab und ersetzt den gespeicherten. Blockiert (PIN, ggf. TAN); nicht im JavaFX-Thread aufrufen.
     * Erlaubt die Bank nur eine der beiden Listen, bleibt die andere unverändert.
     */
    public OrdersFetchOutcome fetch(long accountId, PinEntry entry) {
        char[] pin = null;
        try {
            Account account = loadAccount(accountId);
            BankAccess access = account.getBankAccess();
            if (!access.isFints() || !supportsOrders(AccountView.of(account))) {
                throw new IllegalStateException(NO_ORDERS);
            }
            pin = pins.resolve(access, entry);
            OrdersResult result;
            try {
                result = connector.fetchOrders(login(access, pin), new BankEndpoint(access.getFintsUrl()),
                        account.getIban());
            } catch (WrongPinException e) {
                throw pins.rejected(access, entry, e);
            }
            tx.executeWithoutResult(s -> store(accountId, result));
            String pinWarning = pins.accepted(access, entry, pin);
            return outcome(result, pinWarning);
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    /**
     * Ruft den Bestand aller Konten eines Zugangs, für die die Bank Daueraufträge oder Terminüberweisungen zulässt, in
     * <b>einer</b> Sitzung ab und ersetzt ihn je Konto. Scheitert ein Konto, bleibt sein alter Bestand, der Fehler
     * steht in seinem Ergebnis. Blockiert (PIN, ggf. TAN); nicht im JavaFX-Thread aufrufen.
     */
    public AccessFetchOutcome<OrdersFetchOutcome> fetchAll(long accessId, PinEntry entry) {
        char[] pin = null;
        try {
            List<Account> accounts = tx.execute(s -> accountRepository.findByBankAccessIdOrderByNameAscIbanAsc(accessId)
                    .stream()
                    .filter(account -> account.getBankAccess().isFints() && account.getIban() != null)
                    .filter(account -> supportsOrders(AccountView.of(account)))
                    .toList());
            if (accounts.isEmpty()) {
                return new AccessFetchOutcome<>(List.of(), null);
            }
            BankAccess access = accounts.getFirst().getBankAccess();
            pin = pins.resolve(access, entry);
            List<AccountOrders> results;
            try {
                results = connector.fetchOrders(login(access, pin), new BankEndpoint(access.getFintsUrl()),
                        accounts.stream().map(Account::getIban).toList());
            } catch (WrongPinException e) {
                throw pins.rejected(access, entry, e);
            }
            List<AccessFetchOutcome.AccountResult<OrdersFetchOutcome>> outcomes = new ArrayList<>();
            for (int i = 0; i < accounts.size(); i++) {
                Account account = accounts.get(i);
                AccountOrders result = results.get(i);
                AccountView view = AccountView.of(account);
                if (result.error() != null) {
                    outcomes.add(new AccessFetchOutcome.AccountResult<>(view, null, result.error()));
                    continue;
                }
                tx.executeWithoutResult(s -> store(account.getId(), result.result()));
                outcomes.add(new AccessFetchOutcome.AccountResult<>(view, outcome(result.result(), null), null));
            }
            return new AccessFetchOutcome<>(outcomes, pins.accepted(access, entry, pin));
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    private static OrdersFetchOutcome outcome(OrdersResult result, String pinWarning) {
        return new OrdersFetchOutcome(result.standingOrders() == null ? -1 : result.standingOrders().size(),
                result.scheduledTransfers() == null ? -1 : result.scheduledTransfers().size(),
                result.warnings() == null ? List.of() : result.warnings(), pinWarning);
    }

    private void store(long accountId, OrdersResult result) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden."));
        if (result.standingOrders() != null) {
            standingOrderRepository.deleteByAccount(accountId);
            List<StandingOrder> orders = new ArrayList<>();
            for (StandingOrderData data : result.standingOrders()) {
                StandingOrder order = new StandingOrder();
                order.setAccount(account);
                apply(order, data);
                orders.add(order);
            }
            standingOrderRepository.saveAll(orders);
        }
        if (result.scheduledTransfers() != null) {
            scheduledTransferRepository.deleteByAccount(accountId);
            List<ScheduledTransfer> transfers = new ArrayList<>();
            for (ScheduledTransferData data : result.scheduledTransfers()) {
                ScheduledTransfer transfer = new ScheduledTransfer();
                transfer.setAccount(account);
                transfer.setOrderId(data.orderId());
                transfer.setRecipientName(data.recipientName());
                transfer.setRecipientIban(data.recipientIban());
                transfer.setRecipientBic(data.recipientBic());
                transfer.setAmount(data.amount());
                transfer.setCurrency(data.currency());
                transfer.setPurpose(data.purpose());
                transfer.setExecutionDate(data.executionDate());
                transfer.setCanDelete(data.canDelete());
                transfers.add(transfer);
            }
            scheduledTransferRepository.saveAll(transfers);
        }
        account.setOrdersFetchedAt(LocalDateTime.now(clock));
    }

    // ---- Dauerauftrag anlegen und ändern -----------------------------------------------------

    /** Prüft die Eingaben. Speichert nichts und spricht nicht mit der Bank. */
    public StandingOrderPreview prepare(StandingOrderForm form) {
        List<String> errors = new ArrayList<>();
        Account account = form.accountId() == null ? null
                : tx.execute(s -> accountRepository.findWithBankAccessById(form.accountId()).orElse(null));
        AccountView view = account == null ? null : AccountView.of(account);
        StandingOrder existing = form.standingOrderId() == null ? null
                : tx.execute(s -> standingOrderRepository.findById(form.standingOrderId())
                .filter(order -> order.getAccount().getId().equals(form.accountId()))
                .orElse(null));
        boolean edit = form.standingOrderId() != null;

        if (account == null) {
            errors.add("Bitte ein Auftraggeberkonto wählen.");
        } else if (!account.getBankAccess().isFints() || account.getIban() == null) {
            errors.add(NO_ORDERS);
        } else if (edit && existing == null) {
            errors.add("Der Dauerauftrag ist nicht mehr gespeichert. Bitte neu abrufen.");
        } else if (edit && (!view.allows(BankJobs.STANDING_ORDER_EDIT) || !existing.isCanChange())) {
            errors.add("Die Bank erlaubt nicht, diesen Dauerauftrag zu ändern.");
        } else if (!edit && !view.allows(BankJobs.STANDING_ORDER_NEW)) {
            errors.add("Für dieses Konto erlaubt die Bank keine neuen Daueraufträge per FinTS.");
        }

        String name = SepaChecks.recipientName(form.recipientName(), errors);
        String iban = SepaChecks.iban(form.recipientIban(), errors);
        String bic = SepaChecks.bic(form.recipientBic(), errors);
        BigDecimal amount = SepaChecks.amount(form.amountText(), errors);
        String purpose = SepaChecks.purpose(form.purpose(), errors);

        LocalDate today = LocalDate.now(clock);
        LocalDate first = form.firstDate();
        boolean firstUnchanged = existing != null && first != null && first.equals(existing.getFirstDate());
        if (first == null) {
            errors.add("Bitte die erste Ausführung angeben.");
        } else if (!first.isAfter(today) && !firstUnchanged) {
            errors.add("Die erste Ausführung muss in der Zukunft liegen.");
        }
        Schedule schedule = null;
        if (form.unit() == null) {
            errors.add("Bitte den Turnus wählen.");
        } else if (form.unit() == Schedule.Unit.MONTHLY) {
            if (form.interval() < 1 || form.interval() > 12) {
                errors.add("Der Turnus muss zwischen 1 und 12 Monaten liegen.");
            }
            if ((form.executionDay() < 1 || form.executionDay() > 30)
                    && form.executionDay() != Schedule.LAST_DAY_OF_MONTH) {
                errors.add("Der Ausführungstag muss zwischen 1 und 30 liegen oder der Monatsletzte sein.");
            }
            schedule = new Schedule(form.unit(), form.interval(), form.executionDay());
        } else {
            if (form.interval() < 1 || form.interval() > 52) {
                errors.add("Der Turnus muss zwischen 1 und 52 Wochen liegen.");
            }
            if (form.executionDay() < 1 || form.executionDay() > 7) {
                errors.add("Bitte einen Wochentag wählen.");
            }
            schedule = new Schedule(form.unit(), form.interval(), form.executionDay());
        }
        if (form.lastDate() != null && first != null && form.lastDate().isBefore(first)) {
            errors.add("Die letzte Ausführung darf nicht vor der ersten liegen.");
        }

        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        return new StandingOrderPreview(account.getId(), form.standingOrderId(),
                existing == null ? null : existing.getOrderId(), view.displayName(), account.getIban(),
                ownerName(account), name, iban, bic, amount, "EUR", purpose, first, schedule, form.lastDate());
    }

    /**
     * Sendet den bestätigten Dauerauftrag (anlegen oder ändern) und passt den gespeicherten Bestand an. Blockiert
     * (PIN, Empfängerprüfung, TAN); nicht im JavaFX-Thread aufrufen.
     */
    public OrderOutcome execute(StandingOrderPreview preview, PinEntry entry) {
        TransferKind kind = preview.isEdit() ? TransferKind.DAUERAUFTRAG_AENDERN : TransferKind.DAUERAUFTRAG_NEU;
        StandingOrderData data = new StandingOrderData(preview.orderId(), preview.recipientName(),
                preview.recipientIban(), preview.recipientBic(), preview.amount(), preview.currency(),
                preview.purpose(), preview.firstDate(), preview.schedule(), preview.lastDate(), null, true, true);
        return send(preview.accountId(), entry, protocol(kind, data.recipientName(), data.recipientIban(),
                        data.recipientBic(), data.amount(), data.currency(), data.purpose(), data.firstDate(),
                        data.schedule().describe()),
                (call) -> connector.submitStandingOrder(call.login(), call.endpoint(),
                        new StandingOrderOrder(call.account().getIban(), ownerName(call.account()), data)),
                (account, result) -> {
                    StandingOrder order = preview.isEdit()
                            ? standingOrderRepository.findById(preview.standingOrderId()).orElse(null)
                            : null;
                    if (order == null) {
                        order = new StandingOrder();
                        order.setAccount(account);
                    }
                    String orderId = result.orderId() != null ? result.orderId() : preview.orderId();
                    // Nächste Ausführung bis zum nächsten Abruf: die erste, sofern sie noch kommt
                    LocalDate next = preview.firstDate().isAfter(LocalDate.now(clock)) ? preview.firstDate() : null;
                    apply(order, new StandingOrderData(orderId, data.recipientName(), data.recipientIban(),
                            data.recipientBic(), data.amount(), data.currency(), data.purpose(), data.firstDate(),
                            data.schedule(), data.lastDate(), next, true, true));
                    standingOrderRepository.save(order);
                });
    }

    // ---- Löschen ------------------------------------------------------------------------------

    /** Löscht einen gespeicherten Dauerauftrag bei der Bank und danach lokal. Blockiert (PIN, TAN). */
    public OrderOutcome deleteStandingOrder(long standingOrderId, PinEntry entry) {
        StandingOrder order = tx.execute(s -> standingOrderRepository.findById(standingOrderId).map(found -> {
            found.getAccount().getId();
            return found;
        }).orElse(null));
        if (order == null) {
            PinService.wipe(entry);
            throw new IllegalStateException("Der Dauerauftrag ist nicht mehr gespeichert. Bitte neu abrufen.");
        }
        long accountId = order.getAccount().getId();
        StandingOrderData data = new StandingOrderData(order.getOrderId(), order.getRecipientName(),
                order.getRecipientIban(), order.getRecipientBic(), order.getAmount(), order.getCurrency(),
                order.getPurpose(), order.getFirstDate(),
                new Schedule(order.getTimeUnit(), order.getTurnus(), order.getExecutionDay()), order.getLastDate(),
                order.getNextDate(), order.isCanChange(), order.isCanDelete());
        return send(accountId, entry, protocol(TransferKind.DAUERAUFTRAG_LOESCHEN, data.recipientName(),
                        data.recipientIban(), data.recipientBic(), data.amount(), data.currency(), data.purpose(),
                        data.nextDate(), data.schedule().describe()),
                call -> {
                    if (!AccountView.of(call.account()).allows(BankJobs.STANDING_ORDER_DELETE) || !order.isCanDelete()) {
                        throw new IllegalStateException("Die Bank erlaubt nicht, diesen Dauerauftrag zu löschen.");
                    }
                    return connector.deleteStandingOrder(call.login(), call.endpoint(),
                            new StandingOrderOrder(call.account().getIban(), ownerName(call.account()), data));
                },
                (account, result) -> standingOrderRepository.deleteById(standingOrderId));
    }

    /** Löscht eine gespeicherte Terminüberweisung bei der Bank und danach lokal. Blockiert (PIN, TAN). */
    public OrderOutcome deleteScheduledTransfer(long scheduledTransferId, PinEntry entry) {
        ScheduledTransfer transfer = tx.execute(s -> scheduledTransferRepository.findById(scheduledTransferId)
                .map(found -> {
                    found.getAccount().getId();
                    return found;
                }).orElse(null));
        if (transfer == null) {
            PinService.wipe(entry);
            throw new IllegalStateException("Die Terminüberweisung ist nicht mehr gespeichert. Bitte neu abrufen.");
        }
        long accountId = transfer.getAccount().getId();
        ScheduledTransferData data = new ScheduledTransferData(transfer.getOrderId(), transfer.getRecipientName(),
                transfer.getRecipientIban(), transfer.getRecipientBic(), transfer.getAmount(), transfer.getCurrency(),
                transfer.getPurpose(), transfer.getExecutionDate(), transfer.isCanDelete());
        return send(accountId, entry, protocol(TransferKind.TERMINUEBERWEISUNG_LOESCHEN, data.recipientName(),
                        data.recipientIban(), data.recipientBic(), data.amount(), data.currency(), data.purpose(),
                        data.executionDate(), null),
                call -> {
                    if (!AccountView.of(call.account()).allows(BankJobs.SCHEDULED_TRANSFER_DELETE)
                            || !transfer.isCanDelete()) {
                        throw new IllegalStateException("Die Bank erlaubt nicht, diese Terminüberweisung zu löschen.");
                    }
                    return connector.deleteScheduledTransfer(call.login(), call.endpoint(),
                            call.account().getIban(), ownerName(call.account()), data);
                },
                (account, result) -> scheduledTransferRepository.deleteById(scheduledTransferId));
    }

    // ---- Ablauf eines Auftrags -----------------------------------------------------------------

    private record Call(Account account, BankLogin login, BankEndpoint endpoint) {
    }

    @FunctionalInterface
    private interface LocalUpdate {
        void apply(Account account, OrderResult result);
    }

    /**
     * Gemeinsamer Ablauf: Konto laden, PIN, Protokolleintrag, Bankaufruf ohne Transaktion, Protokoll abschließen,
     * gespeicherten Bestand anpassen. Prüfungen in {@code work} laufen vor dem Bankaufruf; scheitern sie, steht der
     * Auftrag als fehlgeschlagen im Protokoll.
     */
    private OrderOutcome send(long accountId, PinEntry entry, Transfer draft, Function<Call, OrderResult> work,
                              LocalUpdate localUpdate) {
        char[] pin = null;
        try {
            Account account = loadAccount(accountId);
            BankAccess access = account.getBankAccess();
            if (!access.isFints() || account.getIban() == null) {
                throw new IllegalStateException(NO_ORDERS);
            }
            // Vor dem Protokolleintrag: ohne PIN wird nichts versucht.
            pin = pins.resolve(access, entry);
            draft.setAccount(account);
            long transferId = tx.execute(s -> transferRepository.save(draft).getId());

            OrderResult result;
            try {
                result = work.apply(new Call(account, login(access, pin), new BankEndpoint(access.getFintsUrl())));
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
            tx.executeWithoutResult(s -> localUpdate.apply(accountRepository.findById(accountId).orElseThrow(),
                    result));
            String pinWarning = pins.accepted(access, entry, pin);
            return new OrderOutcome(transferId, result.message(), pinWarning);
        } finally {
            PinService.wipe(entry, pin);
        }
    }

    private Transfer protocol(TransferKind kind, String recipientName, String recipientIban, String recipientBic,
                              BigDecimal amount, String currency, String purpose, LocalDate date, String schedule) {
        Transfer transfer = new Transfer();
        transfer.setKind(kind);
        transfer.setRecipientName(recipientName);
        transfer.setRecipientIban(recipientIban);
        transfer.setRecipientBic(recipientBic);
        transfer.setAmount(amount);
        transfer.setCurrency(currency);
        transfer.setPurpose(purpose);
        transfer.setExecutionDate(date);
        transfer.setSchedule(schedule);
        transfer.setStatus(TransferStatus.ENTWURF);
        transfer.setCreatedAt(LocalDateTime.now(clock));
        return transfer;
    }

    private void finish(long transferId, TransferStatus status, String message) {
        // Ohne Empfänger und Betrag; die stehen im Überweisungsprotokoll der Datenbank.
        log.info("Auftrag {}: {} ({})", transferId, status, message);
        tx.executeWithoutResult(s -> transferRepository.findById(transferId).ifPresent(transfer -> {
            transfer.setStatus(status);
            transfer.setExecutedAt(LocalDateTime.now(clock));
            transfer.setBankMessage(message == null ? null
                    : message.substring(0, Math.min(message.length(), 2000)));
        }));
    }

    // ---- Hilfsmethoden ---------------------------------------------------------------------------

    private Account loadAccount(long accountId) {
        return tx.execute(s -> accountRepository.findWithBankAccessById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden.")));
    }

    private static BankLogin login(BankAccess access, char[] pin) {
        return new BankLogin(access.getBankCode(), access.getUserId(), pin, access.getTanMethod(),
                access.getName());
    }

    private static String ownerName(Account account) {
        return account.getOwnerName() != null && !account.getOwnerName().isBlank()
                ? account.getOwnerName() : account.getBankAccess().getName();
    }

    private static void apply(StandingOrder order, StandingOrderData data) {
        order.setOrderId(data.orderId());
        order.setRecipientName(data.recipientName());
        order.setRecipientIban(data.recipientIban());
        order.setRecipientBic(data.recipientBic());
        order.setAmount(data.amount());
        order.setCurrency(data.currency());
        order.setPurpose(data.purpose());
        order.setFirstDate(data.firstDate());
        order.setTimeUnit(data.schedule().unit());
        order.setTurnus(data.schedule().interval());
        order.setExecutionDay(data.schedule().executionDay());
        order.setLastDate(data.lastDate());
        order.setNextDate(data.nextDate());
        order.setCanChange(data.canChange());
        order.setCanDelete(data.canDelete());
    }
}
