package de.bankdesk.ui;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.concurrent.Task;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;
import de.bankdesk.service.AppSettings;
import de.bankdesk.service.backup.BackupService;
import de.bankdesk.service.update.UpdateCheck;
import de.bankdesk.service.update.UpdateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.function.LongConsumer;

/**
 * Controller für {@code fxml/main.fxml}: schaltet über die Navigationsleiste zwischen den Bereichen
 * Bank-Zugänge, Konten, Umsätze, Kontenpläne und Regeln um (über {@code fx:include} eingebunden, immer genau einer sichtbar),
 * verbindet sie miteinander und zeigt in der Statusleiste den Fortschritt laufender Bankaufrufe sowie
 * Hinweise aus {@link StatusInfo}.
 */
@Slf4j
@Component
public class MainController {

    private final BankTaskRunner runner;
    private final Environment environment;
    private final StatusInfo statusInfo;
    private final DialogService dialogs;
    private final UpdateService updates;
    private final AppSettings settings;
    private final BackupService backups;

    @FXML private HBox header;
    @FXML private HBox brand;
    @FXML private Button updateBadge;
    @FXML private ToggleGroup navGroup;
    @FXML private ToggleButton accessNav;
    @FXML private ToggleButton accountsNav;
    @FXML private ToggleButton bookingsNav;
    @FXML private ToggleButton depotNav;
    @FXML private ToggleButton ordersNav;
    @FXML private ToggleButton statementsNav;
    @FXML private ToggleButton chartsNav;
    @FXML private ToggleButton rulesNav;
    @FXML private Label modeLabel;
    @FXML private Button backupButton;
    @FXML private ProgressIndicator progress;
    @FXML private Label statusLabel;
    @FXML private HBox statusInfoBox;
    @FXML private FontIcon statusInfoIcon;
    @FXML private Label statusInfoLabel;

    // Wurzelknoten der eingebundenen FXML-Dateien (fx:id des fx:include)
    @FXML private Node bankAccess;
    @FXML private Node accounts;
    @FXML private Node bookings;
    @FXML private Node depot;
    @FXML private Node orders;
    @FXML private Node statements;
    @FXML private Node charts;
    @FXML private Node rules;

    // Controller der eingebundenen FXML-Dateien (fx:id + "Controller")
    @FXML private BankAccessController bankAccessController;
    @FXML private AccountsController accountsController;
    @FXML private BookingsController bookingsController;
    @FXML private DepotController depotController;
    @FXML private StandingOrdersController ordersController;
    @FXML private StatementsController statementsController;
    @FXML private ChartsOfAccountsController chartsController;
    @FXML private RulesController rulesController;

    private Map<Toggle, Node> views;
    private SequentialTransition statusInfoFade;

    public MainController(BankTaskRunner runner, Environment environment, StatusInfo statusInfo, DialogService dialogs,
                          UpdateService updates, AppSettings settings, BackupService backups) {
        this.runner = runner;
        this.environment = environment;
        this.statusInfo = statusInfo;
        this.dialogs = dialogs;
        this.updates = updates;
        this.settings = settings;
        this.backups = backups;
    }

    @FXML
    private void initialize() {
        progress.visibleProperty().bind(runner.runningProperty());
        progress.managedProperty().bind(runner.runningProperty());
        statusLabel.textProperty().bind(runner.statusProperty());
        setUpStatusInfo();
        HeaderLayout.install(header);
        Tooltip.install(brand, new Tooltip("Über BankDesk"));
        startUpdateCheck();
        backupButton.disableProperty().bind(runner.runningProperty());
        showBackupReminder();

        boolean fints = environment.matchesProfiles("fints");
        modeLabel.setText(fints ? "Echtbetrieb – echte Banken" : "Testbetrieb – Mock-Bank");
        modeLabel.getStyleClass().add(fints ? "mode-live" : "mode-mock");

        views = Map.of(accessNav, bankAccess, accountsNav, accounts, bookingsNav, bookings, depotNav, depot,
                ordersNav, orders, statementsNav, statements, chartsNav, charts, rulesNav, rules);
        navGroup.selectedToggleProperty().addListener((obs, previous, selected) -> {
            if (selected == null) {
                // Ein Bereich bleibt immer gewählt: erneutes Klicken auf den aktiven Button ignorieren
                navGroup.selectToggle(previous);
            } else {
                showView(selected);
            }
        });
        navGroup.selectToggle(accessNav);

        bankAccessController.setOnOpenAccess(accessId -> {
            navGroup.selectToggle(accountsNav);
            accountsController.showAccess(accessId);
        });
        bankAccessController.setOnDataChanged(() -> {
            accountsController.reload();
            bookingsController.reloadTree();
            depotController.reload();
        });
        accountsController.setOnOpenAccount(accountId -> {
            navGroup.selectToggle(bookingsNav);
            bookingsController.showAccount(accountId);
        });
        accountsController.setOnOpenDepot(accountId -> {
            navGroup.selectToggle(depotNav);
            depotController.showDepot(accountId);
        });
        LongConsumer openOrders = accountId -> {
            navGroup.selectToggle(ordersNav);
            ordersController.showAccount(accountId);
        };
        LongConsumer openStatements = accountId -> {
            navGroup.selectToggle(statementsNav);
            statementsController.showAccount(accountId);
        };
        accountsController.setOnOpenOrders(openOrders);
        accountsController.setOnOpenStatements(openStatements);
        bookingsController.setOnOpenOrders(openOrders);
        bookingsController.setOnOpenStatements(openStatements);
        accountsController.setOnDataChanged(() -> {
            bookingsController.reloadTree();
            depotController.reload();
        });
        bookingsController.setOnDataChanged(() -> {
            accountsController.reload();
            depotController.reload();
        });
        depotController.setOnDataChanged(() -> {
            accountsController.reload();
            bookingsController.reloadTree();
        });
        // Neue oder geänderte Sachkonten und Pläne ändern die Bezeichnungen in Konten und Umsätzen.
        chartsController.setOnDataChanged(() -> {
            accountsController.reload();
            bookingsController.reloadTree();
        });
        // Nachträglich angewendete Regeln ändern die Sachkonten der Umsätze.
        rulesController.setOnDataChanged(bookingsController::reloadTree);
    }

    /** Hinweise aus {@link StatusInfo}: einige Sekunden voll sichtbar, dann ausblenden (wie faktura). */
    private void setUpStatusInfo() {
        FadeTransition fade = new FadeTransition(Duration.seconds(2), statusInfoBox);
        fade.setFromValue(1.0);
        fade.setToValue(0.0);
        statusInfoFade = new SequentialTransition(new PauseTransition(Duration.seconds(4)), fade);
        statusInfoFade.setOnFinished(e -> {
            statusInfoBox.setVisible(false);
            statusInfoBox.setManaged(false);
        });
        statusInfo.messageProperty().addListener((obs, old, message) -> {
            if (message != null) {
                showStatusInfo(message);
            }
        });
    }

    private void showStatusInfo(StatusInfo.Message message) {
        statusInfoFade.stop();
        statusInfoLabel.setText(message.text());
        statusInfoIcon.setIconLiteral(message.warning() ? "fas-exclamation-triangle" : "fas-check-circle");
        statusInfoBox.getStyleClass().remove("warning");
        if (message.warning()) {
            statusInfoBox.getStyleClass().add("warning");
        }
        statusInfoBox.setOpacity(1.0);
        statusInfoBox.setVisible(true);
        statusInfoBox.setManaged(true);
        statusInfoFade.playFromStart();
    }

    /**
     * Zeigt den Bereich zum gewählten Navigations-Button und lädt Konten bzw. Umsätze neu. Im Bereich
     * "Konten" steht der Filter danach auf "Alle Bank-Zugänge"; der Doppelklick auf einen Zugang setzt
     * ihn anschließend über {@link AccountsController#showAccess} auf diesen Zugang.
     */
    /** Klick auf Logo oder Namen in der Kopfzeile: „Über BankDesk“. */
    @FXML
    private void onBrandClicked(MouseEvent event) {
        if (event.getButton() == MouseButton.PRIMARY) {
            showAbout();
        }
    }

    /** Klick auf den Update-Hinweis: „Über BankDesk“ mit dem schon vorhandenen Prüfergebnis. */
    @FXML
    private void onUpdateBadge() {
        showAbout();
    }

    /** „Datensicherung …“ in der Statusleiste. */
    @FXML
    private void onBackup() {
        dialogs.showBackup(backupButton.getScene().getWindow()).ifPresent(result -> {
            String text = result.file() + "\n" + result.bookings() + " Umsätze, " + result.statements() + " Kontoauszüge";
            if (result.missingStatements() > 0) {
                statusInfo.warn("Datensicherung erstellt", text + "\n" + result.missingStatements()
                        + " Kontoauszüge fehlen im Archivordner");
            } else {
                statusInfo.show("Datensicherung erstellt", text);
            }
            showBackupReminder();
        });
    }

    /** Fehlt eine aktuelle Sicherung, wird der Button zum Hinweis. */
    private void showBackupReminder() {
        var reminder = backups.reminder();
        backupButton.setText(reminder.orElse("Datensicherung") + " …");
        backupButton.getStyleClass().remove("reminder");
        if (reminder.isPresent()) {
            backupButton.getStyleClass().add("reminder");
        }
    }

    private void showAbout() {
        dialogs.showAbout(brand.getScene().getWindow());
        // Im Dialog kann neu geprüft worden sein
        showUpdateBadge(updates.lastCheck().orElse(null));
    }

    /**
     * Sucht einmal je Programmstart im Hintergrund nach einer neueren Version (nur im installierten Programm, abschaltbar
     * im Info-Dialog). Eigener Thread statt {@link BankTaskRunner}: kein Bankaufruf, soll Abrufe nicht aufhalten. Fehler
     * (z. B. offline) nur im Log.
     */
    private void startUpdateCheck() {
        if (!updates.checksOnStart() || !settings.checkUpdatesOnStart()) {
            return;
        }
        Task<UpdateCheck> task = new Task<>() {
            @Override
            protected UpdateCheck call() throws Exception {
                return updates.check();
            }
        };
        task.setOnSucceeded(event -> showUpdateBadge(task.getValue()));
        task.setOnFailed(event -> log.warn("Update-Prüfung beim Start fehlgeschlagen: {}", task.getException().toString()));
        Thread thread = new Thread(task, "update-check");
        thread.setDaemon(true);
        thread.start();
    }

    void showUpdateBadge(UpdateCheck check) {
        boolean available = check != null && check.updateAvailable();
        if (available) {
            String version = check.release().version().toString();
            updateBadge.setText("Update " + version);
            updateBadge.setTooltip(new Tooltip("Version " + version + " ist verfügbar"));
        }
        if (updateBadge.isVisible() != available) {
            updateBadge.setVisible(available);
            updateBadge.setManaged(available);
            // Die Kopfzeile misst ihre Stufen sonst nur bei Breitenänderung
            HeaderLayout.update(header);
        }
    }

    private void showView(Toggle selected) {
        views.forEach((toggle, view) -> {
            boolean active = toggle == selected;
            view.setVisible(active);
            view.setManaged(active);
        });
        if (selected == accountsNav) {
            accountsController.showAll();
        } else if (selected == bookingsNav) {
            bookingsController.reloadTree();
        } else if (selected == depotNav) {
            depotController.reload();
        } else if (selected == ordersNav) {
            ordersController.reload();
        } else if (selected == statementsNav) {
            statementsController.reload();
        } else if (selected == chartsNav) {
            chartsController.reload(null);
        } else if (selected == rulesNav) {
            rulesController.reload(null);
        }
    }
}
