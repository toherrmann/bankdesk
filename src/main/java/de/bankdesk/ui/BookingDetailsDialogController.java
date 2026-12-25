package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingEditService;
import de.bankdesk.service.AmazonOrderQueryService;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.ValidationException;
import de.bankdesk.service.RunningBalance;
import de.bankdesk.service.filter.SepaPurpose;
import javafx.fxml.FXML;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.GridPane;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Controller für {@code fxml/booking-details-dialog.fxml}: zeigt alle Daten eines Umsatzes an; Verwendungszweck
 * (aufbereitet) und Sachkonto lassen sich bearbeiten und speichern (nicht bei Vormerkungen, die sind nicht gespeichert).
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class BookingDetailsDialogController {

    /** Anzeige für fehlende Werte. */
    static final String EMPTY = "–";

    @FXML private Label accountLabel;
    @FXML private Label amountLabel;
    @FXML private TextField bookingDateField;
    @FXML private TextField valueDateField;
    @FXML private TextField counterpartyField;
    @FXML private TextField counterpartyIbanField;
    @FXML private Label counterpartyEmailLabel;
    @FXML private TextField counterpartyEmailField;
    @FXML private TextArea purposeArea;
    @FXML private GridPane sepaGrid;
    @FXML private TextField categoryField;
    @FXML private TextField bankReferenceField;
    @FXML private TextField sourceField;
    @FXML private TextField balanceField;
    @FXML private TextField ledgerAccountField;
    @FXML private Label ledgerNameLabel;
    @FXML private Label errorLabel;
    @FXML private Button saveButton;
    @FXML private Button closeButton;

    private final BookingEditService editService;
    private final LedgerAccountService ledgerAccountService;
    private final AmazonOrderQueryService amazonOrders;

    private BookingRow booking;
    private Long chartId;
    private BookingRow saved;

    public BookingDetailsDialogController(BookingEditService editService, LedgerAccountService ledgerAccountService,
                                          AmazonOrderQueryService amazonOrders) {
        this.editService = editService;
        this.ledgerAccountService = ledgerAccountService;
        this.amazonOrders = amazonOrders;
    }

    /** @param account Bankkonto des Umsatzes oder {@code null}, falls nicht mehr vorhanden */
    void init(AccountView account, BookingRow booking) {
        this.booking = booking;
        this.chartId = account == null ? null : account.chartOfAccountsId();
        accountLabel.setText(account == null ? "" : account.toString());
        amountLabel.setText(booking.amount() == null ? EMPTY : Amounts.format(booking.amount(), booking.currency()));
        amountLabel.getStyleClass().removeAll("negative", "positive");
        if (booking.amount() != null) {
            amountLabel.getStyleClass().add(booking.amount().signum() < 0 ? "negative" : "positive");
        }
        set(bookingDateField, date(booking.bookingDate()));
        set(valueDateField, date(booking.valueDate()));
        set(balanceField, balance(booking));
        set(counterpartyField, booking.counterparty());
        set(counterpartyIbanField, booking.counterpartyIban() == null || booking.counterpartyIban().isBlank()
                ? null : Ibans.format(booking.counterpartyIban()));
        boolean hasEmail = booking.counterpartyEmail() != null && !booking.counterpartyEmail().isBlank();
        counterpartyEmailField.setText(hasEmail ? booking.counterpartyEmail() : "");
        for (Node node : List.of(counterpartyEmailLabel, counterpartyEmailField)) {
            node.setVisible(hasEmail);
            node.setManaged(hasEmail);
        }
        boolean editable = !booking.pending();
        if (editable) {
            purposeArea.setText(booking.displayPurpose() == null ? "" : booking.displayPurpose());
        } else {
            set(purposeArea, booking.displayPurpose());
        }
        showSepaDetails(booking);
        showAmazonOrders(booking);
        set(categoryField, booking.category());
        set(bankReferenceField, booking.bankReference());
        set(sourceField, booking.pending() ? PENDING_SOURCE
                : booking.source() == null ? null : booking.source().label());
        if (editable) {
            ledgerAccountField.setText(booking.ledgerAccountNumber());
            ledgerAccountField.textProperty().addListener((o, old, text) -> showLedgerAccountName());
            LedgerAccountSuggest.attach(ledgerAccountField, text -> ledgerAccountService.search(chartId, text));
            showLedgerAccountName();
        } else {
            set(ledgerAccountField, ledgerAccount(booking));
        }
        setEditable(purposeArea, editable);
        setEditable(ledgerAccountField, editable);
        saveButton.setVisible(editable);
        saveButton.setManaged(editable);
        saveButton.setDefaultButton(editable);
        closeButton.setDefaultButton(!editable);
        closeButton.setText(editable ? "Abbrechen" : "Schließen");
    }

    /** Gespeicherter Umsatz mit den neuen Werten; leer = nicht gespeichert. */
    Optional<BookingRow> getResult() {
        return Optional.ofNullable(saved);
    }

    private static void setEditable(TextInputControl field, boolean editable) {
        field.setEditable(editable);
        field.getStyleClass().remove("readonly");
        if (!editable) {
            field.getStyleClass().add("readonly");
        }
    }

    /** Bezeichnung zur eingegebenen Nummer aus dem Kontenplan des Bankkontos (ohne Plan keine, wie in der Tabelle). */
    private void showLedgerAccountName() {
        ledgerNameLabel.setText(chartId == null ? ""
                : ledgerAccountService.ledgerAccountName(chartId, ledgerAccountField.getText()).orElse(""));
    }

    @FXML
    private void onSave() {
        try {
            saved = editService.update(booking.id(), purposeArea.getText(), ledgerAccountField.getText())
                    .withBalance(booking.balance());
            onClose();
        } catch (ValidationException e) {
            errorLabel.setText(String.join("\n", e.errors()));
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
        }
    }

    /**
     * Angaben des strukturierten SEPA-Verwendungszwecks, nur gefüllte, und der Originaltext, wenn er vom
     * aufbereiteten abweicht.
     */
    private void showSepaDetails(BookingRow booking) {
        sepaGrid.getChildren().clear();
        SepaPurpose details = booking.purposeDetails();
        if (details != null) {
            addRow("Ende-zu-Ende-Referenz", details.endToEndRef());
            addRow("Kundenreferenz", details.customerRef());
            addRow("Mandatsreferenz", details.mandateRef());
            addRow("Gläubiger-ID", details.creditorId());
            addRow("Abweichender Auftraggeber", details.ultimateDebtor());
            addRow("Abweichender Empfänger", details.ultimateCreditor());
            if (booking.purpose() != null && !booking.purpose().equals(details.text())) {
                TextArea original = new TextArea(booking.purpose());
                original.setId("originalPurposeArea");
                original.setEditable(false);
                original.setWrapText(true);
                original.setPrefRowCount(3);
                original.getStyleClass().add("readonly");
                addRow("Originaltext", original);
            }
        }
        boolean any = !sepaGrid.getChildren().isEmpty();
        sepaGrid.setVisible(any);
        sepaGrid.setManaged(any);
    }

    /** Bestellungen mit Artikeln, wenn der Umsatz eine bekannte Amazon-Bestellnummer hat (Feature 29b). */
    private void showAmazonOrders(BookingRow booking) {
        if (booking.pending()) {
            return;
        }
        List<AmazonOrderQueryService.AmazonOrderView> orders = amazonOrders.ordersFor(booking.id());
        if (orders.isEmpty()) {
            return;
        }
        TextArea area = new TextArea(amazonText(orders));
        area.setId("amazonOrderArea");
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(Math.min(8, (int) area.getText().lines().count()));
        area.getStyleClass().add("readonly");
        addRow(orders.size() == 1 ? "Amazon-Bestellung" : "Amazon-Bestellungen", area);
        sepaGrid.setVisible(true);
        sepaGrid.setManaged(true);
    }

    /** „Bestellnr. … vom 03.03.2024 · 23,45 €“, darunter je Artikel eine eingerückte Zeile. */
    static String amazonText(List<AmazonOrderQueryService.AmazonOrderView> orders) {
        StringBuilder text = new StringBuilder();
        for (AmazonOrderQueryService.AmazonOrderView order : orders) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append("Bestellnr. ").append(order.orderId());
            if (order.orderDate() != null) {
                text.append(" vom ").append(date(order.orderDate()));
            }
            if (order.total() != null) {
                text.append(" · ").append(Amounts.format(order.total(),
                        order.currency() == null ? "EUR" : order.currency()));
            }
            order.articles().forEach(article -> text.append("\n  ").append(article));
        }
        return text.toString();
    }

    private void addRow(String label, String value) {
        if (value != null && !value.isBlank()) {
            TextField field = new TextField(value);
            field.setEditable(false);
            field.getStyleClass().add("readonly");
            addRow(label, field);
        }
    }

    private void addRow(String label, TextInputControl field) {
        int row = sepaGrid.getChildren().size() / 2;
        Label name = new Label(label);
        name.getStyleClass().add("field-label");
        GridPane.setValignment(name, VPos.TOP);
        sepaGrid.add(name, 0, row);
        sepaGrid.add(field, 1, row);
    }

    /** Quelle einer Vormerkung (siehe {@link BookingRow#pending()}). */
    static final String PENDING_SOURCE = "Bankabruf, vorgemerkt (nicht gespeichert)";

    @FXML
    private void onClose() {
        ((Stage) amountLabel.getScene().getWindow()).close();
    }

    private static String ledgerAccount(BookingRow booking) {
        if (booking.ledgerAccountNumber() == null) {
            return null;
        }
        return booking.ledgerAccountName() == null ? booking.ledgerAccountNumber()
                : booking.ledgerAccountNumber() + " – " + booking.ledgerAccountName();
    }

    private static String date(LocalDate date) {
        return date == null ? null : BookingsController.DATE.format(date);
    }

    private static void set(TextInputControl field, String value) {
        field.setText(value == null || value.isBlank() ? EMPTY : value);
    }

    /** Saldo nach der Buchung mit Herkunft, {@code null} ohne Saldo (Vormerkung). */
    static String balance(BookingRow booking) {
        RunningBalance.Value value = booking.balance();
        if (value == null) {
            return null;
        }
        String amount = Amounts.format(value.amount(), booking.currency());
        return switch (value.source()) {
            case BANK -> amount + " (laut Bank)";
            case CALCULATED -> amount + " (gerechnet)";
            case GAP -> amount + " (laut Bank; gerechnet " + Amounts.format(value.calculated(), booking.currency())
                    + ", davor fehlen Umsätze)";
        };
    }
}
