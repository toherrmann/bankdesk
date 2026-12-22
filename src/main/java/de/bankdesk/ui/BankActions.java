package de.bankdesk.ui;

import de.bankdesk.bank.WrongPinException;
import de.bankdesk.bank.psd2.ConsentRequiredException;
import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccessFetchOutcome;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountSyncService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.PinRequiredException;
import de.bankdesk.service.PinService;
import de.bankdesk.service.Psd2AuthorizationService;
import de.bankdesk.service.SyncSummary;
import de.bankdesk.service.TransferOutcome;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.TransferService;
import de.bankdesk.service.OrderOutcome;
import de.bankdesk.service.OrdersFetchOutcome;
import de.bankdesk.service.ScheduledTransferRow;
import de.bankdesk.service.StandingOrderRow;
import de.bankdesk.service.StandingOrderService;
import de.bankdesk.service.StatementService;
import de.bankdesk.service.StatementsFetchOutcome;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.stage.Window;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Bankaufrufe aus der Oberfläche (von mehreren Ansichten genutzt): gespeicherte PIN nehmen oder abfragen, Aufruf über den
 * {@link BankTaskRunner} im Hintergrund starten, Ergebnis in der Statusleiste melden ({@link StatusInfo}), beim
 * Kontenrundruf in einer Zusammenfassung ({@link RoundCallReport}). Läuft im JavaFX-Thread.
 */
@Slf4j
@Component
public class BankActions {

    private final BankAccessService accessService;
    private final AccountService accountService;
    private final AccountSyncService syncService;
    private final TransferService transferService;
    private final StandingOrderService standingOrderService;
    private final StatementService statementService;
    private final Psd2AuthorizationService psd2Authorization;
    private final BankTaskRunner runner;
    private final DialogService dialogs;
    private final StatusInfo statusInfo;

    public BankActions(BankAccessService accessService, AccountService accountService,
                       AccountSyncService syncService, TransferService transferService,
                       StandingOrderService standingOrderService, StatementService statementService,
                       Psd2AuthorizationService psd2Authorization,
                       BankTaskRunner runner, DialogService dialogs, StatusInfo statusInfo) {
        this.accessService = accessService;
        this.accountService = accountService;
        this.syncService = syncService;
        this.transferService = transferService;
        this.standingOrderService = standingOrderService;
        this.statementService = statementService;
        this.psd2Authorization = psd2Authorization;
        this.runner = runner;
        this.dialogs = dialogs;
        this.statusInfo = statusInfo;
    }

    /** {@code true}, solange ein Bankaufruf läuft (Schaltflächen sperren). */
    public ReadOnlyBooleanProperty runningProperty() {
        return runner.runningProperty();
    }

    /**
     * Ruft Konten und Salden ab, mit {@code withBookings} auch die Umsätze.
     *
     * @param onFinished läuft nach Ende des Aufrufs (Erfolg, Fehler, Abbruch), z. B. Ansicht neu laden
     */
    public void synchronize(Window owner, long accessId, boolean withBookings, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        BankAccess access = accessService.find(accessId).orElse(null);
        if (access == null) {
            return;
        }
        String description = withBookings
                ? "Umsätze von „" + access.getName() + "“ werden abgerufen …"
                : "Konten und Salden von „" + access.getName() + "“ werden abgerufen …";
        runWithPin(owner, access, description, PinEntry.stored(),
                pin -> syncService.synchronize(accessId, pin, withBookings),
                summary -> report(summary, withBookings),
                false, outcome -> onFinished.run());
    }

    /**
     * Holt nach Rückfrage die gesamte Umsatzhistorie eines Kontos neu (alle Umsätze, die die Bank
     * bereitstellt), z. B. wenn der erste Abruf nur 90 Tage geliefert hat. Abgerufen wird wie bei
     * „Umsätze abrufen“ der ganze Zugang; die anderen Konten ab ihrem letzten Buchungstag.
     */
    public void refetchHistory(Window owner, AccountView account, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        boolean confirmed = dialogs.confirm(owner, "Umsatzhistorie neu abrufen", "Gesamte Umsatzhistorie neu abrufen?",
                "Für „" + account.displayName() + "“ werden alle Umsätze abgerufen, die die Bank bereitstellt. "
                        + "Für Umsätze älter als 90 Tage verlangt die Bank meist eine TAN.\n\n"
                        + "Vorhandene Umsätze und zugeordnete Sachkonten bleiben erhalten, doppelte werden erkannt.");
        if (!confirmed) {
            return;
        }
        syncService.requestFullHistory(account.id());
        synchronize(owner, account.accessId(), true, onFinished);
    }

    /**
     * Kontenrundruf: ruft für alle Bank-Zugänge nacheinander Konten, Salden und Umsätze ab. Jeder Zugang
     * startet erst, wenn der vorige endgültig fertig ist (auch nach PIN-Abfrage); Fehler oder Abbruch bei
     * einem Zugang brechen den Rundruf nicht ab; Fehler erscheinen nicht einzeln als Dialog, sondern mit den
     * Ergebnissen je Konto in der Zusammenfassung am Ende ({@link DialogService#showRoundCall}).
     *
     * @param onFinished läuft einmal nach dem letzten Zugang (vor der Zusammenfassung), z. B. Ansicht neu laden
     */
    public void synchronizeAll(Window owner, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        List<BankAccess> accesses = accessService.findAll();
        if (accesses.isEmpty()) {
            statusInfo.warn("Keine Bank-Zugänge", "Bitte zuerst unter „Bank-Zugänge“ einen Zugang anlegen.");
            return;
        }
        new AccessSequence<SyncSummary>(owner, accesses,
                (index, access) -> "Kontenrundruf (" + index + "/" + accesses.size() + "): Umsätze von „"
                        + access.getName() + "“ werden abgerufen …",
                (access, pin) -> syncService.synchronize(access.getId(), pin, true),
                steps -> {
                    onFinished.run();
                    RoundCallReport report = new RoundCallReport(steps.stream()
                            .map(step -> switch (step.done().result()) {
                                case SUCCESS -> RoundCallReport.AccessOutcome.success(step.access().getName(),
                                        step.value());
                                case FAILED -> RoundCallReport.AccessOutcome.failed(step.access().getName(),
                                        step.done().error());
                                case CANCELLED -> RoundCallReport.AccessOutcome.cancelled(step.access().getName());
                            })
                            .toList());
                    // Nicht im Event-Handler des Runners blockieren (wie dessen Fehlerdialog).
                    Platform.runLater(() -> dialogs.showRoundCall(owner, report));
                }).next();
    }

    /**
     * Überweisung erfassen, bestätigen und senden.
     *
     * @param preselectedAccountId vorausgewähltes Auftraggeberkonto oder {@code null}
     */
    public void transfer(Window owner, Long preselectedAccountId, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        List<AccountView> accounts = accountService.allAccounts();
        if (accounts.isEmpty()) {
            statusInfo.warn("Keine Konten", "Bitte zuerst unter „Konten“ „Salden aktualisieren“ wählen.");
            return;
        }
        dialogs.transfer(owner, accounts, preselectedAccountId).ifPresent(preview -> {
            AccountView account = accounts.stream().filter(a -> a.id() == preview.accountId()).findFirst()
                    .orElseThrow();
            accessService.find(account.accessId()).ifPresent(access ->
                    runWithPin(owner, access, "Überweisung wird gesendet …", PinEntry.stored(),
                            pin -> transferService.execute(preview, pin),
                            outcome -> statusInfo.show(preview.instant() ? "Echtzeitüberweisung gesendet" : "Überweisung gesendet",
                                    describe(preview, outcome)),
                            false, done -> onFinished.run()));
        });
    }

    // ---- Daueraufträge und Terminüberweisungen ---------------------------------------------

    /** Bestand an Daueraufträgen und Terminüberweisungen eines Kontos abrufen (bei der DKB mit TAN). */
    public void fetchOrders(Window owner, AccountView account, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        accessService.find(account.accessId()).ifPresent(access ->
                runWithPin(owner, access, "Daueraufträge werden abgerufen …", PinEntry.stored(),
                        pin -> standingOrderService.fetch(account.id(), pin),
                        outcome -> report(outcome), false, done -> onFinished.run()));
    }

    /**
     * Dauerauftrag erfassen bzw. ändern, bestätigen und senden.
     *
     * @param existing zu ändernder Dauerauftrag oder {@code null} für einen neuen
     */
    public void standingOrder(Window owner, AccountView account, StandingOrderRow existing, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        dialogs.standingOrder(owner, account, existing).ifPresent(preview ->
                accessService.find(account.accessId()).ifPresent(access ->
                        runWithPin(owner, access, preview.isEdit() ? "Dauerauftrag wird geändert …"
                                        : "Dauerauftrag wird angelegt …", PinEntry.stored(),
                                pin -> standingOrderService.execute(preview, pin),
                                outcome -> statusInfo.show(preview.isEdit() ? "Dauerauftrag geändert"
                                        : "Dauerauftrag angelegt", Amounts.format(preview.amount(), preview.currency())
                                        + " " + preview.schedule().describe() + " an " + preview.recipientName()
                                        + "." + bankText(outcome)),
                                false, done -> onFinished.run())));
    }

    /** Dauerauftrag nach Rückfrage mit allen Daten bei der Bank löschen. */
    public void deleteStandingOrder(Window owner, AccountView account, StandingOrderRow order, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        String details = Amounts.format(order.amount(), order.currency()) + " " + order.schedule().describe()
                + "\nan " + order.recipientName() + " (" + Ibans.format(order.recipientIban()) + ")"
                + (order.purpose() == null || order.purpose().isBlank() ? "" : "\nVerwendungszweck: " + order.purpose())
                + "\nvon " + account.displayName() + " · " + account.formattedIdentifier();
        if (!dialogs.confirm(owner, "Dauerauftrag löschen", "Dauerauftrag bei der Bank löschen?",
                details + "\n\nDanach fragt BankDesk die PIN ab; die Bank verlangt eine TAN.")) {
            return;
        }
        accessService.find(account.accessId()).ifPresent(access ->
                runWithPin(owner, access, "Dauerauftrag wird gelöscht …", PinEntry.stored(),
                        pin -> standingOrderService.deleteStandingOrder(order.id(), pin),
                        outcome -> statusInfo.show("Dauerauftrag gelöscht", "An " + order.recipientName() + "."
                                + bankText(outcome)),
                        false, done -> onFinished.run()));
    }

    /** Terminüberweisung nach Rückfrage mit allen Daten bei der Bank löschen. */
    public void deleteScheduledTransfer(Window owner, AccountView account, ScheduledTransferRow transfer,
                                        Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        String details = Amounts.format(transfer.amount(), transfer.currency()) + " am "
                + transfer.executionDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                + "\nan " + transfer.recipientName() + " (" + Ibans.format(transfer.recipientIban()) + ")"
                + (transfer.purpose() == null || transfer.purpose().isBlank() ? ""
                : "\nVerwendungszweck: " + transfer.purpose())
                + "\nvon " + account.displayName() + " · " + account.formattedIdentifier();
        if (!dialogs.confirm(owner, "Terminüberweisung löschen", "Terminüberweisung bei der Bank löschen?",
                details + "\n\nDanach fragt BankDesk die PIN ab; die Bank verlangt eine TAN.")) {
            return;
        }
        accessService.find(account.accessId()).ifPresent(access ->
                runWithPin(owner, access, "Terminüberweisung wird gelöscht …", PinEntry.stored(),
                        pin -> standingOrderService.deleteScheduledTransfer(transfer.id(), pin),
                        outcome -> statusInfo.show("Terminüberweisung gelöscht", "An " + transfer.recipientName()
                                + "." + bankText(outcome)),
                        false, done -> onFinished.run()));
    }

    private void report(OrdersFetchOutcome outcome) {
        StringBuilder text = new StringBuilder(describe(outcome));
        for (String warning : outcome.warnings()) {
            text.append("\n• ").append(warning);
        }
        if (outcome.pinWarning() != null) {
            text.append("\n\n").append(outcome.pinWarning());
        }
        if (outcome.warnings().isEmpty()) {
            statusInfo.show("Daueraufträge abgerufen", text.toString());
        } else {
            statusInfo.warn("Daueraufträge abgerufen", text.toString());
        }
    }

    /** Ergebnis eines Kontos ohne Hinweise, z. B. „2 Daueraufträge, 1 Terminüberweisung.“ */
    static String describe(OrdersFetchOutcome outcome) {
        StringBuilder text = new StringBuilder();
        if (outcome.standingOrders() >= 0) {
            text.append(outcome.standingOrders() == 1 ? "1 Dauerauftrag" : outcome.standingOrders() + " Daueraufträge");
        }
        if (outcome.scheduledTransfers() >= 0) {
            text.append(text.isEmpty() ? "" : ", ").append(outcome.scheduledTransfers() == 1 ? "1 Terminüberweisung"
                    : outcome.scheduledTransfers() + " Terminüberweisungen");
        }
        return text.append('.').toString();
    }

    // ---- Kontoauszüge ----------------------------------------------------------------------

    /** Neue elektronische Kontoauszüge eines Kontos abrufen und archivieren (offene Quittungen gehen mit). */
    public void fetchStatements(Window owner, AccountView account, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        accessService.find(account.accessId()).ifPresent(access ->
                runWithPin(owner, access, "Kontoauszüge werden abgerufen …", PinEntry.stored(),
                        pin -> statementService.fetch(account.id(), pin),
                        this::report, false, done -> onFinished.run()));
    }

    private void report(StatementsFetchOutcome outcome) {
        StringBuilder text = new StringBuilder(describe(outcome));
        for (String warning : outcome.warnings()) {
            text.append("\n• ").append(warning);
        }
        if (outcome.pinWarning() != null) {
            text.append("\n\n").append(outcome.pinWarning());
        }
        if (outcome.warnings().isEmpty()) {
            statusInfo.show("Kontoauszüge abgerufen", text.toString());
        } else {
            statusInfo.warn("Kontoauszüge abgerufen", text.toString());
        }
    }

    /** Ergebnis eines Kontos ohne Hinweise, z. B. „2 neue Kontoauszüge archiviert. 2 Empfangsquittungen gesendet.“ */
    static String describe(StatementsFetchOutcome outcome) {
        StringBuilder text = new StringBuilder(switch (outcome.added()) {
            case 0 -> "Keine neuen Kontoauszüge.";
            case 1 -> "1 neuer Kontoauszug archiviert.";
            default -> outcome.added() + " neue Kontoauszüge archiviert.";
        });
        if (outcome.duplicates() > 0) {
            text.append(' ').append(outcome.duplicates() == 1 ? "1 Auszug war schon archiviert."
                    : outcome.duplicates() + " Auszüge waren schon archiviert.");
        }
        if (outcome.confirmedReceipts() > 0) {
            text.append(' ').append(outcome.confirmedReceipts() == 1 ? "1 Empfangsquittung gesendet."
                    : outcome.confirmedReceipts() + " Empfangsquittungen gesendet.");
        }
        return text.toString();
    }

    /**
     * „Alle abrufen“ im Bereich „Kontoauszüge“: je Zugang mit passenden Konten eine Sitzung (eine TAN), Zugänge
     * nacheinander; am Ende eine Zusammenfassung.
     *
     * @param accessIds Zugänge mit Konten, die elektronische Kontoauszüge erlauben
     */
    public void fetchAllStatements(Window owner, List<Long> accessIds, Runnable onFinished) {
        fetchAll(owner, accessIds, "Kontoauszüge", statementService::fetchAll, BankActions::describe,
                StatementsFetchOutcome::warnings, outcomes -> {
                    int added = outcomes.stream().mapToInt(StatementsFetchOutcome::added).sum();
                    return added == 0 ? "Keine neuen Kontoauszüge."
                            : added == 1 ? "1 neuer Kontoauszug." : added + " neue Kontoauszüge.";
                }, onFinished);
    }

    /**
     * „Alle abrufen“ im Bereich „Daueraufträge“: je Zugang mit passenden Konten eine Sitzung, Zugänge nacheinander;
     * am Ende eine Zusammenfassung.
     *
     * @param accessIds Zugänge mit Konten, die Daueraufträge oder Terminüberweisungen erlauben
     */
    public void fetchAllOrders(Window owner, List<Long> accessIds, Runnable onFinished) {
        fetchAll(owner, accessIds, "Daueraufträge", standingOrderService::fetchAll, BankActions::describe,
                OrdersFetchOutcome::warnings, outcomes -> {
                    int standing = outcomes.stream().mapToInt(o -> Math.max(0, o.standingOrders())).sum();
                    int scheduled = outcomes.stream().mapToInt(o -> Math.max(0, o.scheduledTransfers())).sum();
                    return (standing == 1 ? "1 Dauerauftrag" : standing + " Daueraufträge") + ", "
                            + (scheduled == 1 ? "1 Terminüberweisung" : scheduled + " Terminüberweisungen") + ".";
                }, onFinished);
    }

    /** Gemeinsamer Ablauf von „Alle abrufen“: Zugänge nacheinander, Fehler sammeln, am Ende zusammenfassen. */
    private <T> void fetchAll(Window owner, List<Long> accessIds, String what,
                              BiFunction<Long, PinEntry, AccessFetchOutcome<T>> work,
                              Function<T, String> describe, Function<T, List<String>> notes,
                              Function<List<T>, String> total, Runnable onFinished) {
        if (runner.isRunning()) {
            return;
        }
        List<BankAccess> accesses = accessIds.stream().distinct()
                .flatMap(id -> accessService.find(id).stream())
                .filter(access -> !access.isPsd2())
                .toList();
        if (accesses.isEmpty()) {
            statusInfo.warn(what + " abrufen", "Kein Konto zum Abrufen.");
            return;
        }
        new AccessSequence<AccessFetchOutcome<T>>(owner, accesses,
                (index, access) -> what + " (" + index + "/" + accesses.size() + "): „" + access.getName()
                        + "“ wird abgerufen …",
                (access, pin) -> work.apply(access.getId(), pin),
                steps -> {
                    onFinished.run();
                    FetchAllReport report = FetchAllReport.of(steps.stream()
                            .map(step -> new FetchAllReport.AccessStep<>(step.access().getName(),
                                    step.done().result(), step.done().error(), step.value()))
                            .toList(), describe, notes, total);
                    String title = what + " abgerufen";
                    if (report.errors()) {
                        // Nicht im Event-Handler des Runners blockieren (wie dessen Fehlerdialog).
                        Platform.runLater(() -> dialogs.showReport(owner, title, report.text()));
                    } else if (report.warnings()) {
                        statusInfo.warn(title, report.text());
                    } else {
                        statusInfo.show(title, report.text());
                    }
                }).next();
    }

    private static String bankText(OrderOutcome outcome) {
        return (outcome.message() == null || outcome.message().isBlank() ? "" : "\n\nBank: " + outcome.message())
                + (outcome.pinWarning() == null ? "" : "\n\n" + outcome.pinWarning());
    }

    /**
     * Speichert einen PSD2-Zugang im Hintergrund (Schlüssel in den Schlüsselbund, Entsperr-Dialog möglich). Ein
     * neuer Zugang wird danach gleich abgerufen; dabei holt BankDesk die Freigabe im Browser ein.
     *
     * @param onSaved läuft mit dem gespeicherten Zugang (z. B. Liste neu laden)
     */
    public void savePsd2Access(Window owner, Long id, BankAccessForm form, Consumer<BankAccess> onSaved,
                               Runnable onFinished) {
        if (runner.isRunning()) {
            form.wipe();
            statusInfo.warn("Bitte warten", "Es läuft noch ein Bankaufruf; der Zugang wurde nicht gespeichert.");
            return;
        }
        BankAccess[] saved = {null};
        runner.run(owner, "Zugang „" + form.name().trim() + "“ wird gespeichert …",
                () -> accessService.savePsd2(id, form),
                access -> {
                    saved[0] = access;
                    onSaved.accept(access);
                },
                () -> {
                    if (saved[0] != null && id == null) {
                        synchronize(owner, saved[0].getId(), true, onFinished);
                    } else {
                        onFinished.run();
                    }
                });
    }

    /**
     * PSD2: Freigabe bei der Bank (neu) einholen, im Browser. Die Statusleiste meldet, bis wann sie gilt.
     *
     * @param onFinished läuft nach Ende (Erfolg, Fehler, Abbruch), z. B. Ansicht neu laden
     */
    public void renewConsent(Window owner, BankAccess access, Runnable onFinished) {
        if (runner.isRunning() || !access.isPsd2()) {
            return;
        }
        authorize(owner, access, onFinished, done -> onFinished.run());
    }

    /**
     * Holt die Freigabe im Hintergrund ein. Danach {@code onAuthorized}; bei Fehler (Dialog des Runners) oder
     * Abbruch {@code onDone} mit dem Ergebnis.
     */
    private void authorize(Window owner, BankAccess access, Runnable onAuthorized, Consumer<Done> onDone) {
        boolean[] success = {false};
        boolean[] failed = {false};
        runner.run(owner, "Freigabe bei der Bank für „" + access.getName() + "“ …",
                () -> psd2Authorization.authorize(access.getId()),
                validUntil -> {
                    success[0] = true;
                    statusInfo.show("Freigabe erteilt", "Die Freigabe für „" + access.getName() + "“ gilt bis "
                            + formatDate(validUntil) + ".");
                },
                error -> {
                    failed[0] = true;
                    return false;
                },
                () -> {
                    if (success[0]) {
                        onAuthorized.run();
                    } else {
                        onDone.accept(new Done(failed[0] ? Result.FAILED : Result.CANCELLED, null));
                    }
                });
    }

    private static String formatDate(LocalDateTime dateTime) {
        return dateTime.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    }

    /** Löscht die gespeicherte PIN eines Zugangs; beim nächsten Bankaufruf wird sie abgefragt. */
    public void forgetPin(BankAccess access) {
        accessService.forgetPin(access.getId());
        statusInfo.show("PIN gelöscht", "Die gespeicherte PIN von „" + access.getName()
                + "“ wird gelöscht. Beim nächsten Abruf fragt BankDesk sie wieder ab.");
    }

    /** Endgültiges Ergebnis eines Bankaufrufs (nach einer eventuellen PIN-Abfrage). */
    enum Result { SUCCESS, FAILED, CANCELLED }

    /**
     * Ende eines Bankaufrufs.
     *
     * @param error Fehlermeldung, nur bei {@link Result#FAILED} mit {@code collectErrors}, sonst {@code null}
     */
    record Done(Result result, String error) {
    }

    /**
     * Startet einen Bankaufruf, zuerst mit der gespeicherten PIN. Fehlt sie oder lehnt die Bank die
     * PIN ab, erscheint der PIN-Dialog (mit Hinweis auf die Ablehnung), danach startet derselbe Aufruf
     * mit der eingegebenen PIN. Eine abgelehnte PIN wird nie ohne neue Eingabe erneut gesendet.
     *
     * @param collectErrors Fehler nicht als Dialog zeigen, sondern mit Meldung an {@code onDone} geben
     * @param onDone        läuft genau einmal am endgültigen Ende: nach Erfolg, Fehler oder Abbruch (auch im
     *                      PIN-Dialog), nie schon vor der PIN-Abfrage. So lassen sich Aufrufe verketten.
     */
    private <T> void runWithPin(Window owner, BankAccess access, String description, PinEntry pin,
                                Function<PinEntry, T> work, Consumer<T> onSuccess, boolean collectErrors,
                                Consumer<Done> onDone) {
        runWithPin(owner, access, description, pin, work, onSuccess, collectErrors, onDone, false);
    }

    /**
     * Wie oben. PSD2 ohne gültige Freigabe ({@link ConsentRequiredException}): außer im Kontenrundruf
     * ({@code collectErrors}) wird die Freigabe im Browser eingeholt und der Aufruf einmal wiederholt
     * ({@code consentTried}); im Kontenrundruf steht nur ein Hinweis in der Zusammenfassung.
     */
    private <T> void runWithPin(Window owner, BankAccess access, String description, PinEntry pin,
                                Function<PinEntry, T> work, Consumer<T> onSuccess, boolean collectErrors,
                                Consumer<Done> onDone, boolean consentTried) {
        if (runner.isRunning()) {
            PinService.wipe(pin);
            return;
        }
        // Ohne Erfolg und ohne gemeldeten Fehler war es ein Abbruch (UserCancelledException).
        Result[] result = {Result.CANCELLED};
        String[] errorMessage = {null};
        boolean[] pinRetry = {false};
        runner.run(owner, description, () -> work.apply(pin), value -> {
            result[0] = Result.SUCCESS;
            onSuccess.accept(value);
        }, error -> {
            if (error instanceof ConsentRequiredException) {
                if (collectErrors) {
                    result[0] = Result.FAILED;
                    errorMessage[0] = "Freigabe bei der Bank nötig – Zugang einzeln abrufen.";
                    return true;
                }
                if (!consentTried) {
                    pinRetry[0] = true;
                    Platform.runLater(() -> authorize(owner, access,
                            () -> runWithPin(owner, access, description, pin, work, onSuccess, collectErrors,
                                    onDone, true),
                            onDone));
                    return true;
                }
                result[0] = Result.FAILED;
                return false;
            }
            if (!(error instanceof PinRequiredException) && !(error instanceof WrongPinException)) {
                result[0] = Result.FAILED;
                if (!collectErrors) {
                    return false;
                }
                // Exceptions enthalten nie PIN oder TAN (siehe security.md), der Stacktrace darf ins Log.
                log.error("Bankaufruf fehlgeschlagen: {}", description, error);
                errorMessage[0] = error.getMessage() != null ? error.getMessage() : "Unbekannter Fehler.";
                return true;
            }
            pinRetry[0] = true;
            String hint = error instanceof WrongPinException ? error.getMessage() : null;
            Platform.runLater(() -> dialogs.askPin(owner, access, hint, accessService.canStorePin()).ifPresentOrElse(
                    entered -> runWithPin(owner, access, description, entered, work, onSuccess, collectErrors, onDone,
                            consentTried),
                    () -> {
                        runner.markCancelled();
                        onDone.accept(new Done(Result.CANCELLED, null));
                    }));
            return true;
        }, () -> {
            if (!pinRetry[0]) {
                onDone.accept(new Done(result[0], errorMessage[0]));
            }
        });
    }

    /**
     * Ergebnis eines Zugangs in einer {@link AccessSequence}.
     *
     * @param value Ergebnis des Aufrufs, nur bei {@link Result#SUCCESS}
     */
    record AccessStep<T>(BankAccess access, Done done, T value) {
    }

    /**
     * Ruft Zugänge nacheinander auf (Kontenrundruf, „Alle abrufen“): jeder über {@link #runWithPin} mit gesammelten
     * Fehlern, der nächste erst im {@code onDone} des vorigen; Fehler oder Abbruch eines Zugangs halten die übrigen
     * nicht auf. Am Ende bekommt {@code onAllDone} das Ergebnis je Zugang.
     */
    private final class AccessSequence<T> {

        private final Window owner;
        private final List<BankAccess> accesses;
        private final BiFunction<Integer, BankAccess, String> description;
        private final BiFunction<BankAccess, PinEntry, T> work;
        private final Consumer<List<AccessStep<T>>> onAllDone;
        private final List<AccessStep<T>> steps = new ArrayList<>();
        private int index;

        /** @param description Fortschrittstext aus laufender Nummer (ab 1) und Zugang */
        AccessSequence(Window owner, List<BankAccess> accesses,
                       BiFunction<Integer, BankAccess, String> description,
                       BiFunction<BankAccess, PinEntry, T> work,
                       Consumer<List<AccessStep<T>>> onAllDone) {
            this.owner = owner;
            this.accesses = accesses;
            this.description = description;
            this.work = work;
            this.onAllDone = onAllDone;
        }

        void next() {
            if (index == accesses.size()) {
                onAllDone.accept(List.copyOf(steps));
                return;
            }
            BankAccess access = accesses.get(index++);
            List<T> value = new ArrayList<>(1);
            runWithPin(owner, access, description.apply(index, access), PinEntry.stored(),
                    pin -> work.apply(access, pin), value::add, true, done -> {
                        steps.add(new AccessStep<>(access, done, value.isEmpty() ? null : value.getFirst()));
                        next();
                    });
        }
    }

    /** Ergebnis eines Abrufs in der Statusleiste; mit Warnungen hervorgehoben. */
    private void report(SyncSummary summary, boolean withBookings) {
        String text = describe(summary, withBookings);
        if (summary.warnings().isEmpty()) {
            statusInfo.show("Abruf abgeschlossen", text);
        } else {
            statusInfo.warn("Abruf abgeschlossen", text);
        }
    }

    static String describe(SyncSummary summary, boolean withBookings) {
        StringBuilder text = new StringBuilder();
        text.append(summary.accounts() == 1 ? "1 Konto abgerufen" : summary.accounts() + " Konten abgerufen");
        if (summary.newAccounts() > 0) {
            text.append(" (").append(summary.newAccounts()).append(" neu)");
        }
        text.append('.');
        if (withBookings) {
            text.append(' ').append(summary.newBookings() == 1 ? "1 neuer Umsatz."
                    : summary.newBookings() + " neue Umsätze.");
        }
        for (String warning : summary.warnings()) {
            text.append("\n• ").append(warning);
        }
        return text.toString();
    }

    private static String describe(TransferPreview preview, TransferOutcome outcome) {
        return Amounts.format(preview.amount(), preview.currency()) + " an " + preview.recipientName()
                + " (" + Ibans.format(preview.recipientIban()) + ")."
                + (outcome.message() == null || outcome.message().isBlank() ? "" : "\n\nBank: " + outcome.message())
                + (outcome.pinWarning() == null ? "" : "\n\n" + outcome.pinWarning());
    }
}
