package de.bankdesk.ui;

import de.bankdesk.service.AccountService;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BookingImportService;
import de.bankdesk.service.BookingQueryService;
import de.bankdesk.service.LedgerAccountService;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Breite des Kontenbaums im Bereich "Umsätze" wie im Hauptfenster: 1600 px breit, der Bereich ist beim
 * Start ausgeblendet (unmanaged) und wird erst über die Navigation eingeblendet.
 */
@ExtendWith(ApplicationExtension.class)
class BookingsLayoutTest {

    private Parent bookings;
    private Label other;

    @Start
    void start(Stage stage) throws IOException {
        BankAccessService accessService = mock(BankAccessService.class);
        when(accessService.findAll()).thenReturn(List.of());
        BankActions actions = mock(BankActions.class);
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        BookingsController controller = new BookingsController(accessService, mock(AccountService.class),
                mock(BookingQueryService.class), mock(LedgerAccountService.class), actions, mock(DialogService.class),
                mock(BookingImportService.class), new StatusInfo());

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/bookings.fxml"));
        loader.setControllerFactory(type -> controller);
        bookings = loader.load();
        bookings.setVisible(false);
        bookings.setManaged(false);
        other = new Label("Bank-Zugänge");
        StackPane root = new StackPane(other, bookings);
        root.setPrefSize(1600, 900);
        stage.setScene(new Scene(root));
        stage.show();
    }

    private double treeWidth(FxRobot robot) {
        return robot.lookup("#accountList").queryAs(TableView.class).getWidth();
    }

    @Test
    void kontenbaumHatNachDemEinblendenDieVorgeseheneBreite(FxRobot robot) {
        robot.interact(() -> {
            other.setVisible(false);
            other.setManaged(false);
            bookings.setVisible(true);
            bookings.setManaged(true);
        });
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(treeWidth(robot)).isBetween(380.0, 440.0);
    }

    @Test
    void fuellspalteNimmtDenUebrigenPlatz(FxRobot robot) {
        robot.interact(() -> {
            other.setVisible(false);
            other.setManaged(false);
            bookings.setVisible(true);
            bookings.setManaged(true);
        });
        WaitForAsyncUtils.waitForFxEvents();
        TableView<?> list = robot.lookup("#accountList").queryAs(TableView.class);
        double name = list.getColumns().get(0).getWidth();
        assertThat(list.getColumns()).hasSize(3);
        assertThat(list.getColumns().get(1).getWidth()).isEqualTo(125);

        // Kontenbaum breiter ziehen: nur die Füllspalte wächst
        SplitPane split = robot.lookup(".split-pane").queryAs(SplitPane.class);
        robot.interact(() -> split.setDividerPositions(0.45));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(list.getColumns().get(0).getWidth()).isCloseTo(name, org.assertj.core.data.Offset.offset(1.0));
        assertThat(list.getColumns().get(1).getWidth()).isEqualTo(125);
        assertThat(list.getColumns().get(2).getWidth()).isGreaterThan(200);
    }

    @Test
    void saldoSpalteLaesstSichVerbreitern(FxRobot robot) {
        robot.interact(() -> {
            other.setVisible(false);
            other.setManaged(false);
            bookings.setVisible(true);
            bookings.setManaged(true);
        });
        WaitForAsyncUtils.waitForFxEvents();
        @SuppressWarnings("unchecked")
        TableView<Object> list = robot.lookup("#accountList").queryAs(TableView.class);
        SplitPane split = robot.lookup(".split-pane").queryAs(SplitPane.class);
        robot.interact(() -> split.setDividerPositions(0.45));
        WaitForAsyncUtils.waitForFxEvents();
        double filler = list.getColumns().get(2).getWidth();

        // wie Ziehen am Spaltenkopf: Saldo breiter, die Füllspalte gibt den Platz ab
        robot.interact(() -> list.resizeColumn(list.getColumns().get(1), 60));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(list.getColumns().get(1).getWidth()).isCloseTo(185, org.assertj.core.data.Offset.offset(1.0));
        assertThat(list.getColumns().get(2).getWidth()).isCloseTo(filler - 60, org.assertj.core.data.Offset.offset(1.0));
    }
}
