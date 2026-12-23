package de.bankdesk.ui;

import javafx.scene.Node;
import javafx.scene.control.Skin;
import javafx.scene.control.TableRow;
import javafx.scene.control.skin.TableRowSkin;

import java.util.List;

/**
 * Zeile der Kontenliste: Ein Bank-Zugang (Gruppenkopf) überspannt alle Spalten, seine erste Zelle wird über die
 * ganze Zeile gezogen und die übrigen ausgeblendet. TableView kennt keine verbundenen Zellen.
 */
final class AccountListRow extends TableRow<AccountListEntry> {

    static final String ACCESS_STYLE = "account-group";

    @Override
    protected void updateItem(AccountListEntry item, boolean empty) {
        super.updateItem(item, empty);
        getStyleClass().remove(ACCESS_STYLE);
        if (!empty && item != null && item.isAccess()) {
            getStyleClass().add(ACCESS_STYLE);
        }
        requestLayout();
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new TableRowSkin<>(this) {
            @Override
            protected void layoutChildren(double x, double y, double w, double h) {
                super.layoutChildren(x, y, w, h);
                AccountListEntry item = getSkinnable().getItem();
                boolean access = !getSkinnable().isEmpty() && item != null && item.isAccess();
                List<Node> cells = getChildren();
                for (int i = 0; i < cells.size(); i++) {
                    Node cell = cells.get(i);
                    if (i == 0) {
                        if (access) {
                            cell.resize(x + w - cell.getLayoutX(), cell.getLayoutBounds().getHeight());
                        }
                    } else {
                        cell.setVisible(!access);
                    }
                }
            }
        };
    }
}
