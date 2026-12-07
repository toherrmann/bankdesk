package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingRow;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** Controller für {@code fxml/booking-details-dialog.fxml}: zeigt alle Daten eines Umsatzes an. */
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
    @FXML private TextArea purposeArea;
    @FXML private TextField categoryField;
    @FXML private TextField bankReferenceField;
    @FXML private TextField sourceField;
    @FXML private TextField ledgerAccountField;

    /** @param account Bankkonto des Umsatzes oder {@code null}, falls nicht mehr vorhanden */
    void init(AccountView account, BookingRow booking) {
        accountLabel.setText(account == null ? "" : account.displayName() + " · " + Ibans.format(account.iban()));
        amountLabel.setText(booking.amount() == null ? EMPTY : Amounts.format(booking.amount(), booking.currency()));
        amountLabel.getStyleClass().removeAll("negative", "positive");
        if (booking.amount() != null) {
            amountLabel.getStyleClass().add(booking.amount().signum() < 0 ? "negative" : "positive");
        }
        set(bookingDateField, date(booking.bookingDate()));
        set(valueDateField, date(booking.valueDate()));
        set(counterpartyField, booking.counterparty());
        set(counterpartyIbanField, booking.counterpartyIban() == null || booking.counterpartyIban().isBlank()
                ? null : Ibans.format(booking.counterpartyIban()));
        set(purposeArea, booking.purpose());
        set(categoryField, booking.category());
        set(bankReferenceField, booking.bankReference());
        set(sourceField, booking.pending() ? PENDING_SOURCE
                : booking.source() == null ? null : booking.source().label());
        set(ledgerAccountField, ledgerAccount(booking));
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
}
