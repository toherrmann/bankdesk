package de.bankdesk.ui;

import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.Schedule;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.OrdersView;
import de.bankdesk.service.ScheduledTransferRow;
import de.bankdesk.service.StandingOrderRow;
import de.bankdesk.service.StandingOrderService;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Erfundene Daueraufträge. */
@ExtendWith(ApplicationExtension.class)
class StandingOrdersControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Giro",
            "DE40123456780000123456", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null,
            Set.of(BankJobs.STANDING_ORDERS, BankJobs.STANDING_ORDER_NEW, BankJobs.STANDING_ORDER_EDIT,
                    BankJobs.STANDING_ORDER_DELETE, BankJobs.SCHEDULED_TRANSFERS));

    /** Bestand abrufbar, aber Anlegen, Ändern und Löschen nicht freigeschaltet. */
    private static final AccountView READ_ONLY = new AccountView(8L, 1L, "Testbank", "Tagesgeld", "Giro",
            "DE02500105170137075030", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null,
            Set.of(BankJobs.STANDING_ORDERS));

    private static final StandingOrderRow RENT = new StandingOrderRow(1L, "DA1", "Hausverwaltung",
            "DE02120300000000202051", null, new BigDecimal("850.00"), "EUR", "Miete", LocalDate.of(2025, 1, 1),
            new Schedule(Schedule.Unit.MONTHLY, 1, 1), null, LocalDate.of(2027, 1, 1), true, true);
    private static final StandingOrderRow LOCKED = new StandingOrderRow(2L, "DA2", "Bausparkasse",
            "DE89370400440532013000", null, new BigDecimal("50.00"), "EUR", "Vertrag", LocalDate.of(2025, 1, 1),
            new Schedule(Schedule.Unit.MONTHLY, 3, Schedule.LAST_DAY_OF_MONTH), LocalDate.of(2030, 12, 31), null,
            false, false);
    private static final ScheduledTransferRow BILL = new ScheduledTransferRow(3L, "TU1", "Stadtwerke",
            "DE89370400440532013000", null, new BigDecimal("120.50"), "EUR", "Abrechnung", LocalDate.of(2026, 12, 20),
            true);

    private final StandingOrderService service = mock(StandingOrderService.class);
    private final BankActions actions = mock(BankActions.class);

    @Start
    void start(Stage stage) {
        when(service.accounts()).thenReturn(List.of(GIRO, READ_ONLY));
        when(service.orders(7L)).thenReturn(Optional.of(new OrdersView(GIRO, LocalDateTime.of(2026, 12, 16, 9, 30),
                List.of(RENT, LOCKED), List.of(BILL))));
        when(service.orders(8L)).thenReturn(Optional.of(new OrdersView(READ_ONLY, null, List.of(), List.of())));
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        StandingOrdersController controller = FxTestSupport.show(stage, "/fxml/standingorders.fxml",
                new StandingOrdersController(service, actions, mock(StatusInfo.class)));
        controller.showAccount(7L);
    }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(TableView.class);
    }

    private static boolean disabled(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Button.class).isDisabled();
    }

    @Test
    void zeigtBestandMitStandUndTurnus(FxRobot robot) {
        assertThat(table(robot, "#standingTable").getItems()).containsExactly(RENT, LOCKED);
        assertThat(table(robot, "#scheduledTable").getItems()).containsExactly(BILL);
        assertThat(robot.lookup("#subtitle").queryAs(Label.class).getText()).endsWith("Stand 16.12.2026 09:30");
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText())
                .isEqualTo("2 Daueraufträge · 1 Terminüberweisung");
        robot.lookup("vierteljährlich am Monatsletzten").queryLabeled();
        robot.lookup("unbefristet").queryLabeled();
    }

    @Test
    void buttonsFolgenAuswahlUndFreigabenDerBank(FxRobot robot) {
        assertThat(disabled(robot, "#newButton")).isFalse();
        assertThat(disabled(robot, "#editButton")).as("ohne Auswahl").isTrue();
        assertThat(disabled(robot, "#deleteButton")).as("ohne Auswahl").isTrue();

        robot.interact(() -> table(robot, "#standingTable").getSelectionModel().select(RENT));
        assertThat(disabled(robot, "#editButton")).isFalse();
        assertThat(disabled(robot, "#deleteButton")).isFalse();

        robot.interact(() -> table(robot, "#standingTable").getSelectionModel().select(LOCKED));
        assertThat(disabled(robot, "#editButton")).as("Bank: nicht änderbar").isTrue();
        assertThat(disabled(robot, "#deleteButton")).as("Bank: nicht löschbar").isTrue();

        robot.interact(() -> table(robot, "#scheduledTable").getSelectionModel().select(BILL));
        assertThat(table(robot, "#standingTable").getSelectionModel().getSelectedItem()).isNull();
        assertThat(disabled(robot, "#deleteButton")).as("HKCSL fehlt in den UPD").isTrue();
    }

    @Test
    void ohneFreigabeKeinNeuerDauerauftrag(FxRobot robot) {
        robot.interact(() -> robot.lookup("#accountBox").queryComboBox().getSelectionModel().select(READ_ONLY));
        assertThat(disabled(robot, "#newButton")).isTrue();
        assertThat(disabled(robot, "#fetchButton")).isFalse();
        assertThat(robot.lookup("#subtitle").queryAs(Label.class).getText()).endsWith("noch nicht abgerufen");
    }

    @Test
    void aktionenGehenAnBankActions(FxRobot robot) {
        robot.clickOn("#fetchButton");
        verify(actions).fetchOrders(any(), eq(GIRO), any());

        // Beide Konten gehören zum selben Zugang: ein Aufruf mit einem Zugang
        robot.clickOn("#fetchAllButton");
        verify(actions).fetchAllOrders(any(), eq(java.util.List.of(1L)), any());

        robot.clickOn("#newButton");
        verify(actions).standingOrder(any(), eq(GIRO), eq(null), any());

        robot.interact(() -> table(robot, "#standingTable").getSelectionModel().select(RENT));
        robot.clickOn("#editButton");
        verify(actions).standingOrder(any(), eq(GIRO), eq(RENT), any());
        robot.clickOn("#deleteButton");
        verify(actions).deleteStandingOrder(any(), eq(GIRO), eq(RENT), any());
    }
}
