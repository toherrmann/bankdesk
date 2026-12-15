package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.DepotPositionRow;
import de.bankdesk.service.DepotService;
import de.bankdesk.service.DepotTransactionRow;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Erfundene Depotdaten. */
@ExtendWith(ApplicationExtension.class)
class DepotControllerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
    private static final AccountView DEPOT = new AccountView(9L, 3L, "Testbank", "Wertpapierdepot", "30", null, null,
            "EUR", null, new BigDecimal("1500.00"), null, null, null, null, Set.of("HKWPD", "HKWDU"), "0123456789");

    private final DepotService depotService = mock(DepotService.class);
    private final BankActions actions = mock(BankActions.class);

    private static DepotPositionRow position(long id, String name, String quantity, boolean nominal, String price,
                                             boolean percent, String value) {
        return new DepotPositionRow(id, name, "XX000000000" + id, null, new BigDecimal(quantity), nominal,
                new BigDecimal(price), percent, "EUR", null, new BigDecimal(value), "EUR", null);
    }

    @Start
    void start(Stage stage) {
        when(depotService.depots()).thenReturn(List.of(DEPOT));
        when(depotService.snapshotDates(9L)).thenReturn(List.of(TODAY, TODAY.minusDays(1)));
        when(depotService.positions(9L, TODAY)).thenReturn(List.of(
                position(1, "Fonds A", "12.5", false, "80.00", false, "1000.00"),
                position(2, "Anleihe B", "500", true, "100.00", true, "500.00")));
        when(depotService.positions(9L, TODAY.minusDays(1))).thenReturn(List.of(
                position(1, "Fonds A", "10", false, "80.00", false, "800.00")));
        when(depotService.transactions(9L)).thenReturn(List.of(
                new DepotTransactionRow(1L, TODAY.minusDays(1), null, "Fonds A", "XX0000000001", null,
                        new BigDecimal("2.5"), new BigDecimal("-200.00"), "EUR", "Sparplan", false),
                new DepotTransactionRow(2L, TODAY.minusDays(5), null, "Fonds A", "XX0000000001", null,
                        new BigDecimal("-1"), new BigDecimal("80.00"), "EUR", null, true)));
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        DepotController controller = FxTestSupport.show(stage, "/fxml/depot.fxml",
                new DepotController(depotService, actions));
        controller.showDepot(9L);
    }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(TableView.class);
    }

    @Test
    void zeigtNeuestenStichtagMitSummeUndUmsaetze(FxRobot robot) {
        assertThat(table(robot, "#positionTable").getItems()).hasSize(2);
        assertThat(robot.lookup("#totalsLabel").queryAs(Label.class).getText())
                .isEqualTo("2 Positionen · Kurswert 1.500,00 €");
        assertThat(table(robot, "#transactionTable").getItems()).hasSize(2);
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText()).isEqualTo("2 Wertpapierumsätze");
        assertThat(robot.lookup("12,5").tryQuery()).isPresent();
        assertThat(robot.lookup("500,00 € nom.").tryQuery()).isPresent();
        assertThat(robot.lookup("100,00 %").tryQuery()).isPresent();
        assertThat(robot.lookup("+2,5").tryQuery()).isPresent();
        assertThat(robot.lookup("Storno").tryQuery()).isPresent();
        // Ohne Kursdatum der Bank (flatex) keine leere Spalte
        assertThat(table(robot, "#positionTable").getColumns()).filteredOn(c -> "Kursdatum".equals(c.getText()))
                .singleElement().satisfies(c -> assertThat(c.isVisible()).isFalse());
    }

    @Test
    @SuppressWarnings("unchecked")
    void andererStichtagZeigtDessenBestand(FxRobot robot) {
        ComboBox<LocalDate> dateBox = robot.lookup("#dateBox").queryAs(ComboBox.class);
        robot.interact(() -> dateBox.setValue(TODAY.minusDays(1)));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(table(robot, "#positionTable").getItems()).hasSize(1);
        assertThat(robot.lookup("#totalsLabel").queryAs(Label.class).getText())
                .isEqualTo("1 Positionen · Kurswert 800,00 €");
    }

    @Test
    void depotAbrufenRuftDenZugangMitUmsaetzenAb(FxRobot robot) {
        assertThat(robot.lookup("#fetchButton").queryAs(Button.class).isDisabled()).isFalse();
        robot.clickOn("#fetchButton");

        verify(actions).synchronize(any(), eq(3L), eq(true), any());
    }
}
