package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import javafx.scene.control.TableCell;

import java.math.BigDecimal;
import java.util.function.Function;

/** Tabellenzelle für Geldbeträge: rechtsbündig, negative Beträge rot. */
final class AmountCell<S> extends TableCell<S, BigDecimal> {

    private final Function<S, String> currency;

    AmountCell(Function<S, String> currency) {
        this.currency = currency;
        getStyleClass().add("amount");
    }

    @Override
    protected void updateItem(BigDecimal amount, boolean empty) {
        super.updateItem(amount, empty);
        getStyleClass().removeAll("amount-negative", "amount-positive");
        if (empty || amount == null || getTableRow() == null || getTableRow().getItem() == null) {
            setText(null);
            return;
        }
        setText(Amounts.format(amount, currency.apply(getTableRow().getItem())));
        getStyleClass().add(amount.signum() < 0 ? "amount-negative" : "amount-positive");
    }
}
