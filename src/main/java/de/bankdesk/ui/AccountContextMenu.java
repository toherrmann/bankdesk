package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.StandingOrderService;
import de.bankdesk.service.StatementService;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.stage.Window;
import lombok.experimental.UtilityClass;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Kontextmenü eines Bankkontos, gleich in den Bereichen „Konten“ und „Umsätze“: Umsatzhistorie neu abrufen,
 * Daueraufträge und Kontoauszüge anzeigen (nur, wenn die Bank sie für das Konto zulässt).
 */
@UtilityClass
class AccountContextMenu {

    /**
     * @param account       Konto der Zeile beim Öffnen des Menüs ({@code null} = keins)
     * @param afterBankCall nach dem Abruf (neu laden)
     */
    static ContextMenu create(Supplier<AccountView> account, BankActions actions, Supplier<Window> window,
                              Runnable afterBankCall, LongConsumer onOpenOrders, LongConsumer onOpenStatements) {
        MenuItem refetch = new MenuItem("Gesamte Umsatzhistorie neu abrufen …", new FontIcon("fas-history"));
        refetch.setId("refetchHistoryItem");
        refetch.disableProperty().bind(actions.runningProperty());
        refetch.setOnAction(e -> actions.refetchHistory(window.get(), account.get(), afterBankCall));
        MenuItem orders = new MenuItem("Daueraufträge anzeigen", new FontIcon("fas-redo-alt"));
        orders.setId("showOrdersItem");
        orders.setOnAction(e -> onOpenOrders.accept(account.get().id()));
        MenuItem statements = new MenuItem("Kontoauszüge anzeigen", new FontIcon("fas-file-pdf"));
        statements.setId("showStatementsItem");
        statements.setOnAction(e -> onOpenStatements.accept(account.get().id()));
        ContextMenu menu = new ContextMenu(refetch, orders, statements);
        // Nur für Konten, bei denen die Bank Daueraufträge/Terminüberweisungen bzw. Kontoauszüge zulässt
        menu.setOnShowing(e -> {
            AccountView current = account.get();
            orders.setVisible(current != null && StandingOrderService.supportsOrders(current));
            statements.setVisible(current != null && StatementService.supportsStatements(current));
        });
        return menu;
    }
}
