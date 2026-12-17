package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.RunningBalance;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Saldo nach der Buchung: rechtsbündig, negativ rot; gerechnete Werte gedämpft und kursiv, eine Lücke (Saldo der Bank
 * passt nicht zum Vorgänger) mit Warnzeichen und Erklärung im Tooltip.
 */
final class BalanceCell extends TableCell<BookingRow, RunningBalance.Value> {

    static final String CALCULATED = "balance-calculated";
    static final String GAP = "balance-gap";

    BalanceCell() {
        getStyleClass().add("amount");
        setContentDisplay(ContentDisplay.LEFT);
    }

    @Override
    protected void updateItem(RunningBalance.Value value, boolean empty) {
        super.updateItem(value, empty);
        getStyleClass().removeAll("amount-negative", CALCULATED, GAP);
        setGraphic(null);
        setTooltip(null);
        if (empty || value == null || getTableRow() == null || getTableRow().getItem() == null) {
            setText(null);
            return;
        }
        String currency = getTableRow().getItem().currency();
        setText(Amounts.format(value.amount(), currency));
        if (value.amount().signum() < 0) {
            getStyleClass().add("amount-negative");
        }
        switch (value.source()) {
            case BANK -> setTooltip(new Tooltip("Saldo laut Bank"));
            case CALCULATED -> {
                getStyleClass().add(CALCULATED);
                setTooltip(new Tooltip("Saldo gerechnet (die Bank hat keinen geliefert)"));
            }
            case GAP -> {
                getStyleClass().add(GAP);
                FontIcon icon = new FontIcon("fas-exclamation-triangle");
                icon.getStyleClass().add("balance-gap-icon");
                setGraphic(icon);
                setTooltip(new Tooltip("Laut Bank " + Amounts.format(value.amount(), currency) + ", gerechnet "
                        + Amounts.format(value.calculated(), currency)
                        + " – zwischen diesem und dem vorigen Umsatz fehlen Umsätze."));
            }
        }
    }
}
