package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Controller für {@code fxml/main.fxml}: verbindet die Tabs (über {@code fx:include} eingebunden)
 * und zeigt den Fortschritt laufender Bankaufrufe in der Statusleiste.
 */
@Component
public class MainController {

    private final BankTaskRunner runner;
    private final Environment environment;

    @FXML private TabPane tabs;
    @FXML private Tab accountsTab;
    @FXML private Tab bookingsTab;
    @FXML private Label modeLabel;
    @FXML private ProgressIndicator progress;
    @FXML private Label statusLabel;

    // Controller der eingebundenen FXML-Dateien (fx:id + "Controller")
    @FXML private BankAccessController bankAccessController;
    @FXML private AccountsController accountsController;
    @FXML private BookingsController bookingsController;

    public MainController(BankTaskRunner runner, Environment environment) {
        this.runner = runner;
        this.environment = environment;
    }

    @FXML
    private void initialize() {
        progress.visibleProperty().bind(runner.runningProperty());
        progress.managedProperty().bind(runner.runningProperty());
        statusLabel.textProperty().bind(runner.statusProperty());

        boolean fints = environment.matchesProfiles("fints");
        modeLabel.setText(fints ? "FinTS – echte Bank" : "Mock-Bank (Testdaten)");
        modeLabel.getStyleClass().add(fints ? "mode-live" : "mode-mock");

        bankAccessController.setOnOpenAccess(accessId -> {
            tabs.getSelectionModel().select(accountsTab);
            accountsController.showAccess(accessId);
        });
        bankAccessController.setOnDataChanged(() -> {
            accountsController.reload();
            bookingsController.reloadTree();
        });
        accountsController.setOnOpenAccount(accountId -> {
            tabs.getSelectionModel().select(bookingsTab);
            bookingsController.showAccount(accountId);
        });
        accountsController.setOnDataChanged(bookingsController::reloadTree);
        bookingsController.setOnDataChanged(accountsController::reload);
        accountsTab.setOnSelectionChanged(e -> {
            if (accountsTab.isSelected()) {
                accountsController.reload();
            }
        });
        bookingsTab.setOnSelectionChanged(e -> {
            if (bookingsTab.isSelected()) {
                bookingsController.reloadTree();
            }
        });
    }
}
