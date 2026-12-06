package de.bankdesk.ui;

import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountSyncService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.PinRequiredException;
import de.bankdesk.service.PinService;
import de.bankdesk.service.SyncSummary;
import de.bankdesk.service.TransferOutcome;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.TransferService;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Bankaufrufe aus der Oberfläche (von mehreren Ansichten genutzt): gespeicherte PIN nehmen oder abfragen, Aufruf über den
 * {@link BankTaskRunner} im Hintergrund starten, Ergebnis in der Statusleiste melden ({@link StatusInfo}). Läuft im JavaFX-Thread.
 */
@Component
public class BankActions {

    private final BankAccessService accessService;
    private final AccountService accountService;
    private final AccountSyncService syncService;
    private final TransferService transferService;
    private final BankTaskRunner runner;
    private final DialogService dialogs;
    private final StatusInfo statusInfo;

    public BankActions(BankAccessService accessService, AccountService accountService,
                       AccountSyncService syncService, TransferService transferService,
                       BankTaskRunner runner, DialogService dialogs, StatusInfo statusInfo) {
        this.accessService = accessService;
        this.accountService = accountService;
        this.syncService = syncService;
        this.transferService = transferService;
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
                result -> onFinished.run());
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
     * einem Zugang brechen den Rundruf nicht ab. Am Ende steht eine Zusammenfassung in der Statusleiste.
     *
     * @param onFinished läuft einmal nach dem letzten Zugang, z. B. Ansicht neu laden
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
        new RoundCall(owner, accesses, onFinished).next();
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
                            outcome -> statusInfo.show("Überweisung gesendet", describe(preview, outcome)),
                            result -> onFinished.run()));
        });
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
     * Startet einen Bankaufruf, zuerst mit der gespeicherten PIN. Fehlt sie oder lehnt die Bank die
     * PIN ab, erscheint der PIN-Dialog (mit Hinweis auf die Ablehnung), danach startet derselbe Aufruf
     * mit der eingegebenen PIN. Eine abgelehnte PIN wird nie ohne neue Eingabe erneut gesendet.
     *
     * @param onDone läuft genau einmal am endgültigen Ende: nach Erfolg, Fehler oder Abbruch (auch im
     *               PIN-Dialog), nie schon vor der PIN-Abfrage. So lassen sich Aufrufe verketten.
     */
    private <T> void runWithPin(Window owner, BankAccess access, String description, PinEntry pin,
                                Function<PinEntry, T> work, Consumer<T> onSuccess, Consumer<Result> onDone) {
        if (runner.isRunning()) {
            PinService.wipe(pin);
            return;
        }
        // Ohne Erfolg und ohne gemeldeten Fehler war es ein Abbruch (UserCancelledException).
        Result[] result = {Result.CANCELLED};
        boolean[] pinRetry = {false};
        runner.run(owner, description, () -> work.apply(pin), value -> {
            result[0] = Result.SUCCESS;
            onSuccess.accept(value);
        }, error -> {
            if (!(error instanceof PinRequiredException) && !(error instanceof WrongPinException)) {
                result[0] = Result.FAILED;
                return false;
            }
            pinRetry[0] = true;
            String hint = error instanceof WrongPinException ? error.getMessage() : null;
            Platform.runLater(() -> dialogs.askPin(owner, access, hint, accessService.canStorePin()).ifPresentOrElse(
                    entered -> runWithPin(owner, access, description, entered, work, onSuccess, onDone),
                    () -> {
                        runner.markCancelled();
                        onDone.accept(Result.CANCELLED);
                    }));
            return true;
        }, () -> {
            if (!pinRetry[0]) {
                onDone.accept(result[0]);
            }
        });
    }

    /** Ablauf eines Kontenrundrufs: Zugänge nacheinander, Ergebnisse sammeln, am Ende zusammenfassen. */
    private final class RoundCall {

        private final Window owner;
        private final List<BankAccess> accesses;
        private final Runnable onFinished;
        private final List<String> problems = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private int index;
        private int succeeded;
        private int accounts;
        private int newBookings;

        RoundCall(Window owner, List<BankAccess> accesses, Runnable onFinished) {
            this.owner = owner;
            this.accesses = accesses;
            this.onFinished = onFinished;
        }

        void next() {
            if (index == accesses.size()) {
                report();
                onFinished.run();
                return;
            }
            BankAccess access = accesses.get(index++);
            String description = "Kontenrundruf (" + index + "/" + accesses.size() + "): Umsätze von „"
                    + access.getName() + "“ werden abgerufen …";
            runWithPin(owner, access, description, PinEntry.stored(),
                    pin -> syncService.synchronize(access.getId(), pin, true),
                    summary -> {
                        succeeded++;
                        accounts += summary.accounts();
                        newBookings += summary.newBookings();
                        summary.warnings().forEach(w -> warnings.add("„" + access.getName() + "“: " + w));
                    },
                    result -> {
                        if (result == Result.FAILED) {
                            problems.add("„" + access.getName() + "“: fehlgeschlagen");
                        } else if (result == Result.CANCELLED) {
                            problems.add("„" + access.getName() + "“: abgebrochen");
                        }
                        next();
                    });
        }

        private void report() {
            StringBuilder text = new StringBuilder()
                    .append(succeeded).append(" von ").append(accesses.size())
                    .append(accesses.size() == 1 ? " Bank-Zugang abgerufen: " : " Bank-Zugängen abgerufen: ")
                    .append(accounts == 1 ? "1 Konto, " : accounts + " Konten, ")
                    .append(newBookings == 1 ? "1 neuer Umsatz." : newBookings + " neue Umsätze.");
            problems.forEach(p -> text.append("\n• ").append(p));
            warnings.forEach(w -> text.append("\n• ").append(w));
            if (problems.isEmpty() && warnings.isEmpty()) {
                statusInfo.show("Kontenrundruf abgeschlossen", text.toString());
            } else {
                statusInfo.warn("Kontenrundruf abgeschlossen", text.toString());
            }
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
