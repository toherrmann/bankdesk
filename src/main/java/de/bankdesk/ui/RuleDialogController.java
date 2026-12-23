package de.bankdesk.ui;

import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerRuleForm;
import de.bankdesk.service.LedgerRuleService;
import de.bankdesk.service.LedgerRuleView;
import de.bankdesk.service.ValidationException;
import javafx.fxml.FXML;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Controller für {@code fxml/rule-dialog.fxml}: Sachkonten-Regel anlegen oder bearbeiten. */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class RuleDialogController {

    /**
     * Eintrag der Auswahl „Gilt für“; {@code accountId == null} = alle Konten. {@code chartId} ist der Kontenplan
     * des Bankkontos (für die Bezeichnung des Sachkontos), sonst {@code null}.
     */
    record AccountChoice(Long accountId, Long chartId, String label) {
        static final AccountChoice ALL = new AccountChoice(null, null, "Alle Konten");

        @Override
        public String toString() {
            return label;
        }
    }

    private final LedgerRuleService service;
    private final LedgerAccountService ledgerAccounts;

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private ComboBox<AccountChoice> accountBox;
    @FXML private ComboBox<RuleField> fieldBox;
    @FXML private ComboBox<RuleOperator> operatorBox;
    @FXML private TextField patternField;
    @FXML private ComboBox<RuleDirection> directionBox;
    @FXML private TextField ledgerField;
    @FXML private Label ledgerNameLabel;
    @FXML private CheckBox enabledCheck;
    @FXML private Label errorLabel;

    private Long ruleId;
    private Long savedId;

    public RuleDialogController(LedgerRuleService service, LedgerAccountService ledgerAccounts) {
        this.service = service;
        this.ledgerAccounts = ledgerAccounts;
    }

    @FXML
    private void initialize() {
        setUp(fieldBox, RuleField.selectable(), RuleField::label, RuleField.PURPOSE);
        setUp(operatorBox, RuleOperator.values(), RuleOperator::label, RuleOperator.CONTAINS);
        setUp(directionBox, RuleDirection.values(), RuleDirection::label, RuleDirection.ANY);
        // Bezeichnung des Sachkontos schon während der Eingabe und nach Wechsel des Bankkontos (anderer Plan)
        ledgerField.textProperty().addListener((o, old, text) -> showLedgerAccountName());
        accountBox.valueProperty().addListener((o, old, choice) -> showLedgerAccountName());
        // Buchstaben statt Nummer: Vorschlagsliste, ohne Bankkonto aus allen Plänen
        LedgerAccountSuggest.attach(ledgerField, text -> {
            AccountChoice choice = accountBox.getValue();
            return ledgerAccounts.search(choice == null ? null : choice.chartId(), text);
        });
    }

    private void showLedgerAccountName() {
        AccountChoice choice = accountBox.getValue();
        ledgerNameLabel.setText(ledgerAccounts.ledgerAccountName(choice == null ? null : choice.chartId(),
                ledgerField.getText()).orElse(""));
    }

    /**
     * @param accounts alle Bankkonten zur Auswahl „Gilt für“
     * @param existing zu bearbeitende Regel oder {@code null} für eine neue
     */
    void init(List<AccountView> accounts, LedgerRuleView existing) {
        List<AccountChoice> choices = new ArrayList<>();
        choices.add(AccountChoice.ALL);
        accounts.forEach(a -> choices.add(new AccountChoice(a.id(), a.chartOfAccountsId(), a.accessName() + " – " + a)));
        if (existing != null && existing.accountId() != null
                && choices.stream().noneMatch(c -> existing.accountId().equals(c.accountId()))) {
            choices.add(new AccountChoice(existing.accountId(), null, existing.accountLabel()));
        }
        accountBox.getItems().setAll(choices);
        accountBox.getSelectionModel().select(AccountChoice.ALL);
        if (existing == null) {
            return;
        }
        ruleId = existing.id();
        titleLabel.setText("Regel bearbeiten");
        nameField.setText(existing.name());
        choices.stream().filter(c -> c.accountId() != null && c.accountId().equals(existing.accountId())).findFirst()
                .ifPresent(c -> accountBox.getSelectionModel().select(c));
        if (!fieldBox.getItems().contains(existing.field())) {
            // ältere Regel mit nicht mehr angebotenem Feld: nur hier anzeigen, damit sie sich nicht unbemerkt ändert
            fieldBox.getItems().add(existing.field());
        }
        fieldBox.setValue(existing.field());
        operatorBox.setValue(existing.operator());
        patternField.setText(existing.pattern());
        directionBox.setValue(existing.direction());
        ledgerField.setText(existing.ledgerAccountNumber());
        enabledCheck.setSelected(existing.enabled());
    }

    /**
     * Neue Regel mit Vorbelegung, z. B. aus einem Umsatz („Regel aus Umsatz erstellen“). Gespeichert wird erst mit
     * „Speichern“; ein Bankkonto, das nicht in der Liste steht, bleibt bei „Alle Konten“.
     */
    void initNew(List<AccountView> accounts, LedgerRuleForm preset) {
        init(accounts, null);
        accountBox.getItems().stream()
                .filter(c -> c.accountId() != null && c.accountId().equals(preset.accountId())).findFirst()
                .ifPresent(c -> accountBox.getSelectionModel().select(c));
        if (preset.name() != null) {
            nameField.setText(preset.name());
        }
        fieldBox.setValue(preset.field());
        operatorBox.setValue(preset.operator());
        patternField.setText(preset.pattern());
        directionBox.setValue(preset.direction());
        ledgerField.setText(preset.ledgerAccountNumber());
        enabledCheck.setSelected(preset.enabled());
    }

    /** ID der gespeicherten Regel; leer = abgebrochen. */
    Optional<Long> getResult() {
        return Optional.ofNullable(savedId);
    }

    @FXML
    private void onSave() {
        AccountChoice account = accountBox.getValue();
        LedgerRuleForm form = new LedgerRuleForm(nameField.getText(), account == null ? null : account.accountId(),
                fieldBox.getValue(), operatorBox.getValue(), patternField.getText(), directionBox.getValue(),
                ledgerField.getText(), enabledCheck.isSelected());
        try {
            savedId = service.save(ruleId, form);
        } catch (ValidationException e) {
            errorLabel.setText(String.join("\n", e.errors()));
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
            return;
        }
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void close() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private static <T> void setUp(ComboBox<T> box, T[] values, Function<T, String> label, T selected) {
        box.getItems().setAll(values);
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : label.apply(value);
            }

            @Override
            public T fromString(String text) {
                return null;
            }
        });
        box.setValue(selected);
    }
}
