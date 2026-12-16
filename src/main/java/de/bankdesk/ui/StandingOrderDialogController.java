package de.bankdesk.ui;

import de.bankdesk.bank.Schedule;
import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.StandingOrderForm;
import de.bankdesk.service.StandingOrderPreview;
import de.bankdesk.service.StandingOrderRow;
import de.bankdesk.service.StandingOrderService;
import de.bankdesk.service.ValidationException;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.util.converter.LocalDateStringConverter;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Controller für {@code fxml/standing-order-dialog.fxml}. Schritt 1 erfasst den Dauerauftrag (beim Ändern vorbelegt),
 * den der {@link StandingOrderService} prüft; Schritt 2 zeigt alle Daten zur Bestätigung. Das Ergebnis ist der
 * bestätigte Auftrag; gesendet wird er vom Aufrufer (PIN, Empfängerprüfung, TAN).
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class StandingOrderDialogController {

    /** Auswahl des Turnus. */
    record Interval(Schedule.Unit unit, int count) {
        String label() {
            return new Schedule(unit, count, 1).describe().replace(" am 1.", "").replace(" am Montag", "");
        }
    }

    /** Ausführungstag: monatlich 1–30 oder Monatsletzter, wöchentlich Montag bis Sonntag. */
    record Day(int value, String label) {
    }

    static final List<Interval> INTERVALS = List.of(
            new Interval(Schedule.Unit.MONTHLY, 1), new Interval(Schedule.Unit.MONTHLY, 2),
            new Interval(Schedule.Unit.MONTHLY, 3), new Interval(Schedule.Unit.MONTHLY, 6),
            new Interval(Schedule.Unit.MONTHLY, 12), new Interval(Schedule.Unit.WEEKLY, 1),
            new Interval(Schedule.Unit.WEEKLY, 2), new Interval(Schedule.Unit.WEEKLY, 4));

    private static final String[] WEEKDAYS = {"Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag",
            "Sonntag"};

    private final StandingOrderService service;

    @FXML private VBox formPane;
    @FXML private VBox confirmPane;
    @FXML private Label formTitle;
    @FXML private Label accountLabel;
    @FXML private TextField recipientNameField;
    @FXML private TextField ibanField;
    @FXML private Label ibanHint;
    @FXML private TextField bicField;
    @FXML private TextField amountField;
    @FXML private ComboBox<Interval> intervalBox;
    @FXML private ComboBox<Day> dayBox;
    @FXML private DatePicker firstDatePicker;
    @FXML private DatePicker lastDatePicker;
    @FXML private TextField purposeField;
    @FXML private Label purposeHint;
    @FXML private Label errorLabel;

    @FXML private Label confirmAmount;
    @FXML private Label confirmSchedule;
    @FXML private Label confirmPeriod;
    @FXML private Label confirmRecipient;
    @FXML private Label confirmIban;
    @FXML private Label confirmBic;
    @FXML private Label confirmPurpose;
    @FXML private Label confirmSource;

    @FXML private Button backButton;
    @FXML private Button nextButton;
    @FXML private Button confirmButton;

    private AccountView account;
    private StandingOrderRow existing;
    private StandingOrderPreview preview;
    private StandingOrderPreview result;

    public StandingOrderDialogController(StandingOrderService service) {
        this.service = service;
    }

    @FXML
    private void initialize() {
        ibanField.textProperty().addListener((o, a, text) -> updateIbanHint(text));
        purposeField.textProperty().addListener((o, a, text) ->
                purposeHint.setText((text == null ? 0 : text.length()) + " / 140 Zeichen"));
        firstDatePicker.setConverter(new LocalDateStringConverter(BookingsController.DATE, BookingsController.DATE));
        lastDatePicker.setConverter(new LocalDateStringConverter(BookingsController.DATE, BookingsController.DATE));
        intervalBox.getItems().setAll(INTERVALS);
        intervalBox.setConverter(converter(Interval::label));
        dayBox.setConverter(converter(Day::label));
        intervalBox.valueProperty().addListener((o, old, interval) -> updateDays(old, interval));
        intervalBox.setValue(INTERVALS.getFirst());
    }

    /** Wird vom {@link DialogService} nach dem Laden aufgerufen; {@code existing == null} legt neu an. */
    void init(AccountView account, StandingOrderRow existing) {
        this.account = account;
        this.existing = existing;
        accountLabel.setText(account.displayName() + " · " + account.formattedIdentifier());
        formTitle.setText(existing == null ? "Neuer Dauerauftrag" : "Dauerauftrag ändern");
        confirmButton.setText(existing == null ? "Dauerauftrag freigeben" : "Änderung freigeben");
        if (existing != null) {
            recipientNameField.setText(existing.recipientName());
            ibanField.setText(existing.recipientIban() == null ? "" : Ibans.format(existing.recipientIban()));
            bicField.setText(existing.recipientBic() == null ? "" : existing.recipientBic());
            amountField.setText(existing.amount() == null ? "" : Amounts.format(existing.amount(), "EUR").replace(" €", ""));
            purposeField.setText(existing.purpose() == null ? "" : existing.purpose());
            firstDatePicker.setValue(existing.firstDate());
            lastDatePicker.setValue(existing.lastDate());
            Schedule schedule = existing.schedule();
            Interval interval = new Interval(schedule.unit(), schedule.interval());
            if (!intervalBox.getItems().contains(interval)) {
                // Turnus der Bank, den die Auswahl sonst nicht anbietet (z. B. alle 4 Monate)
                intervalBox.getItems().add(interval);
            }
            intervalBox.setValue(interval);
            dayBox.getItems().stream().filter(day -> day.value() == schedule.executionDay()).findFirst()
                    .ifPresent(dayBox::setValue);
        }
    }

    Optional<StandingOrderPreview> getResult() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onNext() {
        Interval interval = intervalBox.getValue();
        Day day = dayBox.getValue();
        StandingOrderForm form = new StandingOrderForm(account.id(), existing == null ? null : existing.id(),
                recipientNameField.getText(), ibanField.getText(), bicField.getText(), amountField.getText(),
                purposeField.getText(), firstDatePicker.getValue(), interval == null ? null : interval.unit(),
                interval == null ? 0 : interval.count(), day == null ? 0 : day.value(), lastDatePicker.getValue());
        try {
            preview = service.prepare(form);
        } catch (ValidationException e) {
            errorLabel.setText(String.join("\n", e.errors()));
            show(errorLabel, true);
            return;
        }
        show(errorLabel, false);
        confirmAmount.setText(Amounts.format(preview.amount(), preview.currency()));
        confirmSchedule.setText(preview.schedule().describe());
        confirmPeriod.setText("ab " + BookingsController.DATE.format(preview.firstDate())
                + (preview.lastDate() == null ? ", unbefristet"
                : " bis " + BookingsController.DATE.format(preview.lastDate())));
        confirmRecipient.setText(preview.recipientName());
        confirmIban.setText(Ibans.format(preview.recipientIban()));
        confirmBic.setText(preview.recipientBic() == null ? "–" : preview.recipientBic());
        confirmPurpose.setText(preview.purpose() == null || preview.purpose().isBlank() ? "–" : preview.purpose());
        confirmSource.setText(preview.accountName() + " · " + Ibans.format(preview.sourceIban())
                + " (" + preview.ownerName() + ")");
        showStep(true);
    }

    @FXML
    private void onBack() {
        preview = null;
        showStep(false);
    }

    @FXML
    private void onConfirm() {
        result = preview;
        close();
    }

    @FXML
    private void onCancel() {
        result = null;
        close();
    }

    /** Tage passend zur Zeiteinheit; beim Wechsel innerhalb derselben Einheit bleibt der gewählte Tag. */
    private void updateDays(Interval old, Interval interval) {
        if (interval == null) {
            dayBox.getItems().clear();
            return;
        }
        if (old != null && old.unit() == interval.unit() && !dayBox.getItems().isEmpty()) {
            return;
        }
        List<Day> days = new ArrayList<>();
        if (interval.unit() == Schedule.Unit.MONTHLY) {
            for (int value = 1; value <= 30; value++) {
                days.add(new Day(value, value + "."));
            }
            days.add(new Day(Schedule.LAST_DAY_OF_MONTH, "Monatsletzten"));
        } else {
            for (int value = 1; value <= 7; value++) {
                days.add(new Day(value, WEEKDAYS[value - 1]));
            }
        }
        dayBox.getItems().setAll(days);
        dayBox.setValue(days.getFirst());
    }

    private void updateIbanHint(String text) {
        String iban = Ibans.normalize(text);
        ibanHint.getStyleClass().removeAll("error-text", "ok-text");
        if (iban.isEmpty()) {
            ibanHint.setText("");
        } else if (Ibans.isValid(iban)) {
            ibanHint.setText("✓ IBAN gültig");
            ibanHint.getStyleClass().add("ok-text");
        } else if (iban.length() >= 15) {
            ibanHint.setText("Prüfziffer oder Länge stimmt nicht");
            ibanHint.getStyleClass().add("error-text");
        } else {
            ibanHint.setText("");
        }
    }

    private void showStep(boolean confirm) {
        show(formPane, !confirm);
        show(confirmPane, confirm);
        show(backButton, confirm);
        show(nextButton, !confirm);
        show(confirmButton, confirm);
        nextButton.setDefaultButton(!confirm);
        // Freigabe bewusst nicht per Enter, damit nicht versehentlich bestätigt wird.
        (confirm ? confirmButton : recipientNameField).requestFocus();
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static <T> StringConverter<T> converter(java.util.function.Function<T, String> label) {
        return new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : label.apply(value);
            }

            @Override
            public T fromString(String text) {
                return null;
            }
        };
    }

    private void close() {
        ((Stage) formPane.getScene().getWindow()).close();
    }
}
