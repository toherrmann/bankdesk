package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountSyncService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.SyncSummary;
import de.bankdesk.service.TransferOutcome;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.TransferService;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * Bankaufrufe aus der Oberfläche (von mehreren Ansichten genutzt): PIN abfragen, Aufruf über den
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
        dialogs.askPin(owner, access).ifPresent(pin -> {
            String description = withBookings
                    ? "Umsätze von „" + access.getName() + "“ werden abgerufen …"
                    : "Konten und Salden von „" + access.getName() + "“ werden abgerufen …";
            startOrWipe(pin, () -> runner.run(owner, description,
                    () -> syncService.synchronize(accessId, pin, withBookings),
                    summary -> report(summary, withBookings),
                    onFinished));
        });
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
            accessService.find(account.accessId()).flatMap(access -> dialogs.askPin(owner, access)).ifPresent(pin ->
                    startOrWipe(pin, () -> runner.run(owner, "Überweisung wird gesendet …",
                            () -> transferService.execute(preview, pin),
                            outcome -> statusInfo.show("Überweisung gesendet", describe(preview, outcome)),
                            onFinished)));
        });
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

    /** Startet den Aufruf; läuft schon einer, wird die PIN sofort überschrieben. */
    private void startOrWipe(char[] pin, Runnable start) {
        if (runner.isRunning()) {
            Arrays.fill(pin, '\0');
            return;
        }
        start.run();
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
                + (outcome.message() == null || outcome.message().isBlank() ? "" : "\n\nBank: " + outcome.message());
    }
}
