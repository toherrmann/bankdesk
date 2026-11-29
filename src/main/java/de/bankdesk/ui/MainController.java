package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Controller für {@code fxml/main.fxml}: schaltet über die Navigationsleiste zwischen den Bereichen
 * Bank-Zugänge, Konten und Umsätze um (über {@code fx:include} eingebunden, immer genau einer sichtbar),
 * verbindet sie miteinander und zeigt den Fortschritt laufender Bankaufrufe in der Statusleiste.
 */
@Component
public class MainController {

    private final BankTaskRunner runner;
    private final Environment environment;

    @FXML private ToggleGroup navGroup;
    @FXML private ToggleButton accessNav;
    @FXML private ToggleButton accountsNav;
    @FXML private ToggleButton bookingsNav;
    @FXML private Label modeLabel;
    @FXML private ProgressIndicator progress;
    @FXML private Label statusLabel;

    // Wurzelknoten der eingebundenen FXML-Dateien (fx:id des fx:include)
    @FXML private Node bankAccess;
    @FXML private Node accounts;
    @FXML private Node bookings;

    // Controller der eingebundenen FXML-Dateien (fx:id + "Controller")
    @FXML private BankAccessController bankAccessController;
    @FXML private AccountsController accountsController;
    @FXML private BookingsController bookingsController;

    private Map<Toggle, Node> views;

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

        views = Map.of(accessNav, bankAccess, accountsNav, accounts, bookingsNav, bookings);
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
        });
        accountsController.setOnOpenAccount(accountId -> {
            navGroup.selectToggle(bookingsNav);
            bookingsController.showAccount(accountId);
        });
        accountsController.setOnDataChanged(bookingsController::reloadTree);
        bookingsController.setOnDataChanged(accountsController::reload);
    }

    /** Zeigt den Bereich zum gewählten Navigations-Button und lädt Konten bzw. Umsätze neu. */
    private void showView(Toggle selected) {
        views.forEach((toggle, view) -> {
            boolean active = toggle == selected;
            view.setVisible(active);
            view.setManaged(active);
        });
        if (selected == accountsNav) {
            accountsController.reload();
        } else if (selected == bookingsNav) {
            bookingsController.reloadTree();
        }
    }
}
