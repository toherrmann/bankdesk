package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BookingQueryService;
import de.bankdesk.service.BookingRow;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class BookingsControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", null, new BigDecimal("2246.50"), null, null);

    private final AccountService accountService = mock(AccountService.class);
    private final BookingQueryService bookingQueryService = mock(BookingQueryService.class);
    private final BankAccessService accessService = mock(BankAccessService.class);

    private static BookingRow row(long id, String date, String amount, String counterparty, String purpose) {
        LocalDate day = LocalDate.parse(date);
        return new BookingRow(id, day, day, new BigDecimal(amount), "EUR", counterparty, null, purpose, null);
    }

    @Start
    void start(Stage stage) {
        BankAccess access = new BankAccess();
        access.setId(1L);
        access.setName("Testbank");
        when(accessService.findAll()).thenReturn(List.of(access));
        when(accountService.accounts(1L)).thenReturn(List.of(GIRO));
        when(accountService.account(7L)).thenReturn(Optional.of(GIRO));
        when(bookingQueryService.bookings(7L)).thenReturn(List.of(
                row(3, "2026-11-10", "-3.50", "Café Bohne", "Kartenzahlung"),
                row(2, "2026-11-03", "-950.00", "Hausverwaltung Schmidt", "Miete"),
                row(1, "2026-11-01", "3200.00", "Arbeitgeber GmbH", "Gehalt")));

        BankActions actions = mock(BankActions.class);
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        BookingsController controller = new BookingsController(accessService, accountService, bookingQueryService,
                actions);
        FxTestSupport.show(stage, "/fxml/bookings.fxml", controller);
        controller.showAccount(7L);
    }

    @SuppressWarnings("unchecked")
    private TableView<BookingRow> table(FxRobot robot) {
        return robot.lookup("#bookingTable").queryAs(TableView.class);
    }

    private String totals(FxRobot robot) {
        return robot.lookup("#totalsLabel").queryAs(Label.class).getText();
    }

    @Test
    void zeigtUmsaetzeUndSummen(FxRobot robot) {
        assertThat(table(robot).getItems()).hasSize(3);
        assertThat(robot.lookup("#accountTitle").queryAs(Label.class).getText()).isEqualTo("Girokonto");
        assertThat(totals(robot)).contains("3 Umsätze", "3.200,00 €", "-953,50 €", "2.246,50 €");
    }

    @Test
    void suchtextFiltertTabelleUndSummen(FxRobot robot) {
        robot.clickOn("#searchField").write("miete");

        assertThat(table(robot).getItems()).extracting(BookingRow::id).containsExactly(2L);
        assertThat(totals(robot)).contains("1 Umsatz", "-950,00 €");
    }

    @Test
    void richtungUndZuruecksetzen(FxRobot robot) {
        ComboBox<?> direction = robot.lookup("#directionBox").queryAs(ComboBox.class);
        robot.interact(() -> direction.getSelectionModel().select(1)); // Eingänge

        assertThat(table(robot).getItems()).extracting(BookingRow::id).containsExactly(1L);

        robot.clickOn("#resetFilterButton");
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(table(robot).getItems()).hasSize(3);
    }

    @Test
    void ungueltigerBetragImFilterWirdMarkiert(FxRobot robot) {
        robot.clickOn("#minAmountField").write("abc");

        assertThat(robot.lookup("#minAmountField").query().getStyleClass()).contains("invalid");
        assertThat(table(robot).getItems()).hasSize(3);

        TextField field = robot.lookup("#minAmountField").queryAs(TextField.class);
        robot.interact(field::clear);
        robot.clickOn(field).write("100");
        assertThat(robot.lookup("#minAmountField").query().getStyleClass()).doesNotContain("invalid");
        assertThat(table(robot).getItems()).extracting(BookingRow::id).containsExactly(2L, 1L);
    }
}
