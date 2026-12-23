package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.LedgerAccountService;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Depots öffnen aus dem Bereich "Konten" den Bereich "Depot" statt der Umsätze. */
@ExtendWith(ApplicationExtension.class)
class AccountsControllerDepotTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Konto",
            "DE40123456780000123456", null, "EUR", null, new BigDecimal("10.00"), null, null, null, null,
            Set.of("HKSAL", "HKKAZ"), null);
    private static final AccountView DEPOT = new AccountView(9L, 1L, "Testbank", "Wertpapierdepot", "30", null, null,
            "EUR", null, new BigDecimal("1500.00"), null, null, null, null, Set.of("HKWPD", "HKWDU"), "0123456789");

    private final List<Long> openedAccounts = new ArrayList<>();
    private final List<Long> openedDepots = new ArrayList<>();

    @Start
    void start(Stage stage) {
        BankAccessService accessService = mock(BankAccessService.class);
        AccountService accountService = mock(AccountService.class);
        BankActions actions = mock(BankActions.class);
        BankAccess access = new BankAccess();
        access.setId(1L);
        access.setName("Testbank");
        when(accessService.findAll()).thenReturn(List.of(access));
        when(accountService.allAccounts()).thenReturn(List.of(GIRO, DEPOT));
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        AccountsController controller = FxTestSupport.show(stage, "/fxml/accounts.fxml", new AccountsController(
                accessService, accountService, mock(ChartOfAccountsService.class), mock(LedgerAccountService.class), actions,
                new StatusInfo()));
        controller.setOnOpenAccount(openedAccounts::add);
        controller.setOnOpenDepot(openedDepots::add);
    }

    @Test
    void depotOeffnetDenDepotBereichUndDerButtonHeisstDepotAnzeigen(FxRobot robot) {
        robot.clickOn("Wertpapierdepot");
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(robot.lookup("#showBookingsButton").queryAs(Button.class).getText()).isEqualTo("Depot anzeigen");
        robot.clickOn("#showBookingsButton");

        robot.doubleClickOn("Girokonto");
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(robot.lookup("#showBookingsButton").queryAs(Button.class).getText())
                .isEqualTo("Umsätze anzeigen");
        robot.doubleClickOn("Wertpapierdepot");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(openedDepots).containsExactly(9L, 9L);
        assertThat(openedAccounts).containsExactly(7L);
    }
}
