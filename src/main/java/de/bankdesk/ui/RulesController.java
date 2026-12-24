package de.bankdesk.ui;

import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleField;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.ImportFilterService;
import de.bankdesk.service.LedgerRuleService;
import de.bankdesk.service.LedgerRuleView;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Controller für {@code fxml/rules.fxml} (Bereich "Regeln"): Sachkonten-Regeln des Import-Filters pflegen und
 * ordnen; „Regel anwenden“ wendet alle Import-Filter nachträglich auf die vorhandenen Umsätze an. Enthält keine Fachlogik.
 */
@Component
public class RulesController {

    private final LedgerRuleService service;
    private final ImportFilterService importFilters;
    private final AccountService accountService;
    private final DialogService dialogs;
    private final StatusInfo statusInfo;

    private final ObservableList<LedgerRuleView> rules = FXCollections.observableArrayList();
    private Runnable onDataChanged = () -> { };

    @FXML private TableView<LedgerRuleView> ruleTable;
    @FXML private TableColumn<LedgerRuleView, String> positionColumn;
    @FXML private TableColumn<LedgerRuleView, String> nameColumn;
    @FXML private TableColumn<LedgerRuleView, String> accountColumn;
    @FXML private TableColumn<LedgerRuleView, String> conditionColumn;
    @FXML private TableColumn<LedgerRuleView, String> directionColumn;
    @FXML private TableColumn<LedgerRuleView, String> ledgerColumn;
    @FXML private TableColumn<LedgerRuleView, String> purposeColumn;
    @FXML private TableColumn<LedgerRuleView, String> enabledColumn;
    @FXML private Label countLabel;
    @FXML private Button applyButton;
    @FXML private Button editButton;
    @FXML private Button upButton;
    @FXML private Button downButton;
    @FXML private Button deleteButton;

    public RulesController(LedgerRuleService service, ImportFilterService importFilters,
                           AccountService accountService, DialogService dialogs, StatusInfo statusInfo) {
        this.service = service;
        this.importFilters = importFilters;
        this.accountService = accountService;
        this.dialogs = dialogs;
        this.statusInfo = statusInfo;
    }

    /** Umsätze haben (nachträglich) Sachkonten bekommen: Umsätze neu laden. */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    @FXML
    private void initialize() {
        positionColumn.setCellValueFactory(c -> text(String.valueOf(rules.indexOf(c.getValue()) + 1)));
        nameColumn.setCellValueFactory(c -> text(c.getValue().name()));
        accountColumn.setCellValueFactory(c -> text(c.getValue().accountLabel() == null ? "Alle Konten"
                : c.getValue().accountLabel()));
        conditionColumn.setCellValueFactory(c -> text(condition(c.getValue())));
        directionColumn.setCellValueFactory(c -> text(c.getValue().direction().label()));
        ledgerColumn.setCellValueFactory(c -> text(c.getValue().ledgerAccountNumber()));
        purposeColumn.setCellValueFactory(c -> text(purposeText(c.getValue())));
        enabledColumn.setCellValueFactory(c -> text(c.getValue().enabled() ? "ja" : "nein"));
        ruleTable.setItems(rules);
        ruleTable.setRowFactory(t -> {
            TableRow<LedgerRuleView> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    onEdit();
                }
            });
            return row;
        });

        var none = ruleTable.getSelectionModel().selectedItemProperty().isNull();
        editButton.disableProperty().bind(none);
        deleteButton.disableProperty().bind(none);
        upButton.disableProperty().bind(none.or(ruleTable.getSelectionModel().selectedIndexProperty().isEqualTo(0)));
        downButton.disableProperty().bind(none.or(ruleTable.getSelectionModel().selectedIndexProperty()
                .isEqualTo(Bindings.size(rules).subtract(1))));
        reload(null);
    }

    /** Lädt die Regeln neu und wählt die mit der ID aus (sonst die bisher gewählte, falls vorhanden). */
    void reload(Long selectId) {
        LedgerRuleView selected = ruleTable.getSelectionModel().getSelectedItem();
        Long select = selectId != null ? selectId : selected == null ? null : selected.id();
        rules.setAll(service.rules());
        countLabel.setText(rules.size() == 1 ? "1 Regel" : rules.size() + " Regeln");
        ruleTable.getSelectionModel().clearSelection();
        rules.stream().filter(r -> select != null && r.id() == select).findFirst()
                .ifPresent(r -> ruleTable.getSelectionModel().select(r));
    }

    /**
     * Bedingungen als Satz, mehrere mit „und“ verbunden, z. B. {@code Empfänger/Auftraggeber enthält „Stadtwerke“
     * und Verwendungszweck enthält „Strom“}.
     */
    static String condition(LedgerRuleView rule) {
        return rule.conditions().stream().map(RulesController::condition).collect(Collectors.joining(" und "));
    }

    private static String condition(RuleCondition condition) {
        String pattern = condition.field() == RuleField.COUNTERPARTY_IBAN ? condition.pattern()
                : "„" + condition.pattern() + "“";
        return condition.field().label() + " " + condition.operator().label() + " " + pattern;
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onNew() {
        dialogs.editRule(window(), accountService.allAccounts(), null).ifPresent(this::saved);
    }

    @FXML
    private void onEdit() {
        LedgerRuleView rule = selected();
        if (rule != null) {
            dialogs.editRule(window(), accountService.allAccounts(), rule).ifPresent(this::saved);
        }
    }

    @FXML
    private void onUp() {
        move(-1);
    }

    @FXML
    private void onDown() {
        move(1);
    }

    @FXML
    private void onDelete() {
        LedgerRuleView rule = selected();
        if (rule == null) {
            return;
        }
        boolean confirmed = dialogs.confirm(window(), "Regel löschen", "Regel löschen?",
                "Die Regel „" + condition(rule) + " → " + actions(rule) + "“ wird gelöscht. "
                        + "Bereits gesetzte Sachkonten und Verwendungszwecke an den Umsätzen bleiben erhalten.");
        if (confirmed) {
            service.delete(rule.id());
            ruleTable.getSelectionModel().clearSelection();
            reload(null);
        }
    }

    /**
     * Wendet alle Import-Filter (Verwendungszweck aufbereiten, Sachkonten-Regeln …) auf die vorhandenen Umsätze an
     * (nur Datenbank, kein Bankaufruf) und meldet je Filter die Anzahl geänderter Umsätze.
     */
    @FXML
    private void onApply() {
        Map<String, Integer> changed = importFilters.applyToExisting();
        String summary = changed.entrySet().stream()
                .map(e -> e.getKey() + ": " + (e.getValue() == 1 ? "1 Umsatz" : e.getValue() + " Umsätze"))
                .collect(Collectors.joining(" · "));
        statusInfo.show("Filter angewendet", summary.isEmpty() ? "Keine Umsätze." : summary);
        if (changed.values().stream().anyMatch(count -> count > 0)) {
            onDataChanged.run();
        }
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Was die Regel setzt, z. B. „4210“, „Zweck „Miete Büro““ oder beides. */
    static String actions(LedgerRuleView rule) {
        List<String> parts = new java.util.ArrayList<>();
        if (rule.ledgerAccountNumber() != null) {
            parts.add(rule.ledgerAccountNumber());
        }
        if (rule.purposePattern() != null) {
            parts.add("Zweck " + purposeText(rule));
        } else if (rule.purpose() != null) {
            parts.add("Zweck „" + rule.purpose() + "“");
        }
        return String.join(", ", parts);
    }

    /**
     * Zweck-Aktion für die Spalte „Verwendungszweck“: fester Text unverändert, Suchen und Ersetzen als
     * „Muster“ → „Ersetzung“; {@code null} ohne Zweck-Aktion.
     */
    static String purposeText(LedgerRuleView rule) {
        if (rule.purposePattern() != null) {
            return "„" + rule.purposePattern() + "“ → „" + (rule.purpose() == null ? "" : rule.purpose()) + "“";
        }
        return rule.purpose();
    }

    /** Nach dem Speichern: Liste neu laden, ggf. das Anwenden melden und die Umsätze neu laden. */
    private void saved(RuleDialogController.RuleSaved result) {
        reload(result.id());
        if (result.applied() == null) {
            statusInfo.show("Regel gespeichert", "Sie gilt für neue Umsätze.");
            return;
        }
        statusInfo.show("Regel angewendet", appliedText(result.applied()));
        if (result.applied() > 0) {
            onDataChanged.run();
        }
    }

    /** „N Umsätze geändert“ für die Statusleiste (auch für „Regel aus Umsatz erstellen“). */
    static String appliedText(int applied) {
        return applied == 0 ? "Keine Umsätze geändert." : applied == 1 ? "1 Umsatz geändert."
                : applied + " Umsätze geändert.";
    }

    private void move(int direction) {
        LedgerRuleView rule = selected();
        if (rule != null) {
            service.move(rule.id(), direction);
            reload(rule.id());
        }
    }

    private LedgerRuleView selected() {
        return ruleTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return ruleTable.getScene().getWindow();
    }

    private static SimpleStringProperty text(String value) {
        return new SimpleStringProperty(value);
    }
}
