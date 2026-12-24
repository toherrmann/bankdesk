package de.bankdesk.ui;

import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerRuleForm;
import de.bankdesk.service.LedgerRuleService;
import de.bankdesk.service.LedgerRuleView;
import de.bankdesk.service.ValidationException;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Controller für {@code fxml/rule-dialog.fxml}: Sachkonten-Regel anlegen oder bearbeiten. Eine Regel hat eine oder
 * mehrere Bedingungen (alle müssen passen): „+“ fügt hinter einer Bedingung eine weitere ein, „−“ entfernt eine weitere
 * (die erste bleibt). Bis {@link #VISIBLE_CONDITIONS} Zeilen wächst der Dialog mit, danach scrollt die Liste.
 */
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

    /** So viele Bedingungen sind ohne Scrollen sichtbar; bis dahin wächst der Dialog. */
    static final int VISIBLE_CONDITIONS = 3;

    /** Breite des vertikalen Scroll-Balkens (ab {@link #VISIBLE_CONDITIONS} + 1 Zeilen) samt Rand. */
    private static final double SCROLLBAR_ALLOWANCE = 18;

    /**
     * Ergebnis des Dialogs: die gespeicherte Regel und, wenn sie gleich angewendet wurde, die Anzahl geänderter Umsätze
     * ({@code applied == null} = nicht angewendet).
     */
    record RuleSaved(long id, Integer applied) {
    }

    /** Art der Zweck-Aktion: fester Text oder Suchen und Ersetzen mit regulärem Ausdruck. */
    enum PurposeMode {
        TEXT("Ersetzen durch Text"),
        REPLACE("Suchen und Ersetzen (regulärer Ausdruck)");

        private final String label;

        PurposeMode(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    private final LedgerRuleService service;
    private final LedgerAccountService ledgerAccounts;
    private final DialogService dialogs;

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private ComboBox<AccountChoice> accountBox;
    @FXML private ScrollPane conditionsScroll;
    @FXML private VBox conditionsBox;
    @FXML private Label conditionsHint;
    @FXML private ComboBox<RuleDirection> directionBox;
    @FXML private TextField ledgerField;
    @FXML private Label ledgerNameLabel;
    @FXML private ComboBox<PurposeMode> purposeModeBox;
    @FXML private VBox textPurposeBox;
    @FXML private GridPane replacePurposeBox;
    @FXML private TextField purposeField;
    @FXML private TextField searchField;
    @FXML private TextField replaceField;
    @FXML private TextField sampleField;
    @FXML private Label previewLabel;
    @FXML private CheckBox enabledCheck;
    @FXML private Label errorLabel;

    /** Größte gemessene Höhe einer Bedingungszeile (siehe {@link #updateViewport()}). */
    private double rowHeight;
    private Long ruleId;
    private RuleSaved saved;

    public RuleDialogController(LedgerRuleService service, LedgerAccountService ledgerAccounts,
                                DialogService dialogs) {
        this.service = service;
        this.ledgerAccounts = ledgerAccounts;
        this.dialogs = dialogs;
    }

    @FXML
    private void initialize() {
        conditionsBox.getChildren().setAll(new ConditionRow(null, true));
        setUp(directionBox, RuleDirection.values(), RuleDirection::label, RuleDirection.ANY);
        setUp(purposeModeBox, PurposeMode.values(), PurposeMode::label, PurposeMode.TEXT);
        purposeModeBox.valueProperty().addListener((o, old, mode) -> showPurposeMode());
        searchField.textProperty().addListener((o, old, text) -> updatePreview());
        replaceField.textProperty().addListener((o, old, text) -> updatePreview());
        sampleField.textProperty().addListener((o, old, text) -> updatePreview());
        updatePreview();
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
        showConditions(existing.conditions());
        directionBox.setValue(existing.direction());
        ledgerField.setText(existing.ledgerAccountNumber());
        showPurpose(existing.purpose(), existing.purposePattern());
        enabledCheck.setSelected(existing.enabled());
    }

    /** Zweck-Aktion vorbelegen: mit Muster Suchen und Ersetzen, sonst fester Text. */
    private void showPurpose(String purpose, String pattern) {
        if (pattern != null) {
            searchField.setText(pattern);
            replaceField.setText(purpose);
            purposeModeBox.setValue(PurposeMode.REPLACE);
        } else {
            purposeField.setText(purpose);
            purposeModeBox.setValue(PurposeMode.TEXT);
        }
    }

    /** Blendet die Felder der gewählten Zweck-Aktion ein; Eingaben der anderen bleiben bis zum Speichern stehen. */
    private void showPurposeMode() {
        boolean replace = purposeModeBox.getValue() == PurposeMode.REPLACE;
        textPurposeBox.setVisible(!replace);
        textPurposeBox.setManaged(!replace);
        replacePurposeBox.setVisible(replace);
        replacePurposeBox.setManaged(replace);
    }

    /** Ergebnis von Suchen und Ersetzen für das Beispiel, oder ein Fehler in Muster bzw. Ersetzung. */
    private void updatePreview() {
        LedgerRuleService.PurposePreview preview = service.previewPurpose(searchField.getText(),
                replaceField.getText(), sampleField.getText());
        previewLabel.getStyleClass().remove("error-text");
        if (preview.error() != null) {
            previewLabel.getStyleClass().add("error-text");
            previewLabel.setText(preview.error());
        } else if (searchField.getText() == null || searchField.getText().isBlank()) {
            previewLabel.setText("");
        } else if (sampleField.getText() == null || sampleField.getText().isBlank()) {
            previewLabel.setText("Beispiel eingeben, um das Ergebnis zu sehen.");
        } else if (preview.result() == null) {
            previewLabel.setText("Kein Treffer oder keine Änderung – der Zweck bliebe unverändert.");
        } else {
            previewLabel.setText("→ " + preview.result());
        }
    }

    /**
     * Neue Regel mit Vorbelegung, z. B. aus einem Umsatz („Regel aus Umsatz erstellen“). Gespeichert wird erst mit
     * „Speichern“; ein Bankkonto, das nicht in der Liste steht, bleibt bei „Alle Konten“.
     */
    void initNew(List<AccountView> accounts, LedgerRuleForm preset) {
        initNew(accounts, preset, null);
    }

    /** Wie {@link #initNew(List, LedgerRuleForm)}, mit Beispiel für Suchen und Ersetzen (z. B. Zweck des Umsatzes). */
    void initNew(List<AccountView> accounts, LedgerRuleForm preset, String sample) {
        init(accounts, null);
        sampleField.setText(sample);
        accountBox.getItems().stream()
                .filter(c -> c.accountId() != null && c.accountId().equals(preset.accountId())).findFirst()
                .ifPresent(c -> accountBox.getSelectionModel().select(c));
        if (preset.name() != null) {
            nameField.setText(preset.name());
        }
        showConditions(preset.conditions());
        directionBox.setValue(preset.direction());
        ledgerField.setText(preset.ledgerAccountNumber());
        showPurpose(preset.purpose(), preset.purposePattern());
        enabledCheck.setSelected(preset.enabled());
    }

    /** Eine Zeile je Bedingung; ohne Bedingungen eine leere. */
    private void showConditions(List<RuleCondition> conditions) {
        List<ConditionRow> rows = new ArrayList<>();
        for (RuleCondition condition : conditions) {
            rows.add(new ConditionRow(condition, rows.isEmpty()));
        }
        if (rows.isEmpty()) {
            rows.add(new ConditionRow(null, true));
        }
        conditionsBox.getChildren().setAll(rows);
    }

    private List<ConditionRow> rows() {
        return conditionsBox.getChildren().stream().map(ConditionRow.class::cast).toList();
    }

    /** Neue, leere Bedingung direkt hinter {@code after}, mit Fokus und in den sichtbaren Bereich gescrollt. */
    private void addAfter(ConditionRow after) {
        ConditionRow row = new ConditionRow(null, false);
        conditionsBox.getChildren().add(conditionsBox.getChildren().indexOf(after) + 1, row);
        updateViewport();
        row.patternField.requestFocus();
        Platform.runLater(() -> scrollTo(row));
    }

    private void remove(ConditionRow row) {
        int index = conditionsBox.getChildren().indexOf(row);
        conditionsBox.getChildren().remove(row);
        updateViewport();
        rows().get(Math.max(0, index - 1)).patternField.requestFocus();
    }

    /**
     * Sichtbare Höhe: {@link #VISIBLE_CONDITIONS} Zeilen, mehr Zeilen scrollen. Gerechnet mit der größten bisher
     * gemessenen Zeilenhöhe, weil die Zeile mit dem Fokus durch den Fokusrahmen etwas höher ist; sonst würde der
     * Dialog beim Wechsel des Fokus zucken.
     */
    private void updateViewport() {
        List<ConditionRow> rows = rows();
        rows.forEach(r -> rowHeight = Math.max(rowHeight, r.getHeight()));
        int visible = Math.min(rows.size(), VISIBLE_CONDITIONS);
        double height = rowHeight * visible + conditionsBox.getSpacing() * (visible - 1);
        if (rowHeight > 0) {
            conditionsScroll.setPrefViewportHeight(height);
            conditionsScroll.setMinViewportHeight(height);
        }
        // Ein ScrollPane meldet die Mindestbreite seines Inhalts nicht weiter: ohne das würde der Dialog nicht
        // breiter, und die Bedingungen (mit „+“ und „−“) würden rechts abgeschnitten. Platz für den Scroll-Balken.
        double width = rows.stream().mapToDouble(r -> r.minWidth(-1)).max().orElse(0);
        if (width > 0) {
            conditionsScroll.setMinWidth(Math.ceil(width + SCROLLBAR_ALLOWANCE));
        }
        boolean several = rows.size() > 1;
        conditionsHint.setVisible(several);
        conditionsHint.setManaged(several);
    }

    private void scrollTo(ConditionRow row) {
        conditionsScroll.layout();
        double content = conditionsBox.getHeight();
        double viewport = conditionsScroll.getViewportBounds().getHeight();
        if (content <= viewport) {
            return;
        }
        double top = row.getBoundsInParent().getMinY();
        double bottom = row.getBoundsInParent().getMaxY();
        double shownTop = conditionsScroll.getVvalue() * (content - viewport);
        if (top < shownTop) {
            conditionsScroll.setVvalue(top / (content - viewport));
        } else if (bottom > shownTop + viewport) {
            conditionsScroll.setVvalue(Math.min(1, (bottom - viewport) / (content - viewport)));
        }
    }

    /** Gespeicherte Regel; leer = abgebrochen. */
    Optional<RuleSaved> getResult() {
        return Optional.ofNullable(saved);
    }

    @FXML
    private void onSave() {
        AccountChoice account = accountBox.getValue();
        LedgerRuleForm form = new LedgerRuleForm(nameField.getText(), account == null ? null : account.accountId(),
                rows().stream().map(ConditionRow::condition).toList(), directionBox.getValue(),
                ledgerField.getText(), enabledCheck.isSelected(), purpose(), purposePattern());
        long id;
        try {
            id = service.save(ruleId, form);
        } catch (ValidationException e) {
            errorLabel.setText(String.join("\n", e.errors()));
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
            return;
        }
        // Gespeichert ist die Regel in jedem Fall; nur deaktivierte nicht anbieten (sie würde nichts ändern)
        Integer applied = null;
        if (enabledCheck.isSelected() && dialogs.ask(nameField.getScene().getWindow(), "Regel anwenden",
                "Regel jetzt anwenden?", "Die Regel auf die vorhandenen Umsätze anwenden? Vorhandene Sachkonten und "
                        + "geänderte Verwendungszwecke bleiben.", "Jetzt anwenden", "Nicht jetzt")) {
            applied = service.apply(id);
        }
        saved = new RuleSaved(id, applied);
        close();
    }

    /** Fester Text bzw. Ersetzung der gewählten Zweck-Aktion; {@code null} = leer. */
    private String purpose() {
        String text = purposeModeBox.getValue() == PurposeMode.REPLACE ? replaceField.getText() : purposeField.getText();
        return text == null || text.isBlank() ? null : text;
    }

    /** Suchmuster nur bei Suchen und Ersetzen. */
    private String purposePattern() {
        String text = purposeModeBox.getValue() == PurposeMode.REPLACE ? searchField.getText() : null;
        return text == null || text.isBlank() ? null : text;
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void close() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    /**
     * Eine Bedingung in zwei Zeilen: oben Feld und Vergleich, rechts „+“ und (außer bei der ersten) „−“, darunter
     * der Suchtext über die ganze Breite. Die Elemente tragen Style-Klassen ({@code condition-field} …) statt IDs,
     * weil es mehrere Bedingungen gibt.
     */
    private final class ConditionRow extends VBox {

        private final ComboBox<RuleField> fieldBox = new ComboBox<>();
        private final ComboBox<RuleOperator> operatorBox = new ComboBox<>();
        private final TextField patternField = new TextField();

        ConditionRow(RuleCondition condition, boolean first) {
            super(6);
            getStyleClass().add("rule-condition");
            setUp(fieldBox, RuleField.selectable(), RuleField::label, RuleField.PURPOSE);
            setUp(operatorBox, RuleOperator.values(), RuleOperator::label, RuleOperator.CONTAINS);
            fieldBox.setMinWidth(Region.USE_PREF_SIZE);
            operatorBox.setMinWidth(Region.USE_PREF_SIZE);
            fieldBox.getStyleClass().add("condition-field");
            operatorBox.getStyleClass().add("condition-operator");
            patternField.getStyleClass().add("condition-pattern");
            patternField.setPromptText("z. B. Miete");
            patternField.setMaxWidth(Double.MAX_VALUE);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Button add = iconButton("fas-plus-circle", "Bedingung hinzufügen", "condition-add");
            add.setOnAction(e -> addAfter(this));
            HBox top = new HBox(8, fieldBox, operatorBox, gap, add);
            top.setAlignment(Pos.CENTER_LEFT);
            if (!first) {
                Button remove = iconButton("fas-minus-circle", "Bedingung entfernen", "condition-remove");
                remove.setOnAction(e -> remove(this));
                top.getChildren().add(remove);
            } else {
                // Platz des „−“ freihalten, damit „+“ bei allen Bedingungen an derselben Stelle steht
                Region spacer = new Region();
                spacer.minWidthProperty().bind(add.widthProperty());
                top.getChildren().add(spacer);
            }
            getChildren().addAll(top, patternField);
            if (condition != null) {
                if (condition.field() != null && !fieldBox.getItems().contains(condition.field())) {
                    // ältere Bedingung mit nicht mehr angebotenem Feld: nur hier anzeigen, damit sie sich nicht
                    // unbemerkt ändert
                    fieldBox.getItems().add(condition.field());
                }
                fieldBox.setValue(condition.field());
                operatorBox.setValue(condition.operator());
                patternField.setText(condition.pattern());
            }
            heightProperty().addListener((o, old, height) -> updateViewport());
            widthProperty().addListener((o, old, width) -> updateViewport());
        }

        RuleCondition condition() {
            return new RuleCondition(fieldBox.getValue(), operatorBox.getValue(), patternField.getText());
        }
    }

    private static Button iconButton(String icon, String tooltip, String styleClass) {
        Button button = new Button(null, new FontIcon(icon));
        button.setTooltip(new Tooltip(tooltip));
        button.getStyleClass().addAll("icon-button", styleClass);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setFocusTraversable(false);
        return button;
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
