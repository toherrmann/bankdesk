package de.bankdesk.ui;

import de.bankdesk.bank.Schedule;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.StandingOrderForm;
import de.bankdesk.service.StandingOrderPreview;
import de.bankdesk.service.StandingOrderRow;
import de.bankdesk.service.StandingOrderService;
import de.bankdesk.service.ValidationException;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Eigene Stage wie im echten Dialog ({@link DialogService#stage}), nicht die von TestFX geteilte Primär-Stage
 * (siehe Bug 6).
 */
@ExtendWith(ApplicationExtension.class)
class StandingOrderDialogControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Giro",
            "DE40123456780000123456", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null);
    private static final LocalDate FIRST = LocalDate.of(2027, 1, 1);
    private static final StandingOrderRow RENT = new StandingOrderRow(1L, "DA1", "Hausverwaltung",
            "DE02120300000000202051", null, new BigDecimal("850.00"), "EUR", "Miete", LocalDate.of(2025, 1, 1),
            new Schedule(Schedule.Unit.MONTHLY, 4, 15), null, FIRST, true, true);

    private final StandingOrderService service = mock(StandingOrderService.class);
    private Stage stage;
    private StandingOrderDialogController controller;
    private Parent root;

    private void open(FxRobot robot, StandingOrderRow existing) {
        robot.interact(() -> {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/standing-order-dialog.fxml"));
            loader.setControllerFactory(type -> new StandingOrderDialogController(service));
            try {
                root = loader.load();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            controller = loader.getController();
            controller.init(GIRO, existing);
            stage = DialogService.stage(null, root, "Dauerauftrag");
            stage.show();
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private <T extends Node> T node(String id) {
        @SuppressWarnings("unchecked")
        T found = (T) root.lookup(id);
        return found;
    }

    private static StandingOrderPreview preview(Long id) {
        return new StandingOrderPreview(7L, id, id == null ? null : "DA1", "Girokonto", "DE40123456780000123456",
                "Erika Mustermann", "Hausverwaltung", "DE02120300000000202051", null, new BigDecimal("850.00"),
                "EUR", "Miete", FIRST, new Schedule(Schedule.Unit.MONTHLY, 1, Schedule.LAST_DAY_OF_MONTH), null);
    }

    @Test
    void neuerDauerauftragUeberPruefschritt(FxRobot robot) {
        when(service.prepare(any())).thenReturn(preview(null));
        open(robot, null);
        robot.interact(() -> {
            this.<TextField>node("#recipientNameField").setText("Hausverwaltung");
            this.<TextField>node("#ibanField").setText("DE02120300000000202051");
            this.<TextField>node("#amountField").setText("850,00");
            this.<DatePicker>node("#firstDatePicker").setValue(FIRST);
            this.<ComboBox<StandingOrderDialogController.Day>>node("#dayBox").getSelectionModel().selectLast();
            this.<Button>node("#nextButton").fire();
        });
        WaitForAsyncUtils.waitForFxEvents();

        ArgumentCaptor<StandingOrderForm> form = ArgumentCaptor.forClass(StandingOrderForm.class);
        verify(service).prepare(form.capture());
        assertThat(form.getValue().standingOrderId()).isNull();
        assertThat(form.getValue().unit()).isEqualTo(Schedule.Unit.MONTHLY);
        assertThat(form.getValue().interval()).isEqualTo(1);
        assertThat(form.getValue().executionDay()).isEqualTo(Schedule.LAST_DAY_OF_MONTH);
        assertThat(this.<Label>node("#confirmSchedule").getText()).isEqualTo("monatlich am Monatsletzten");
        assertThat(this.<Label>node("#confirmPeriod").getText()).isEqualTo("ab 01.01.2027, unbefristet");
        assertButtonsComplete();

        robot.interact(() -> this.<Button>node("#confirmButton").fire());
        assertThat(controller.getResult()).contains(preview(null));
    }

    @Test
    void wochentageBeiWoechentlichemTurnus(FxRobot robot) {
        open(robot, null);
        ComboBox<StandingOrderDialogController.Interval> intervals = node("#intervalBox");
        ComboBox<StandingOrderDialogController.Day> days = node("#dayBox");
        assertThat(days.getItems()).hasSize(31);

        robot.interact(() -> intervals.setValue(new StandingOrderDialogController.Interval(Schedule.Unit.WEEKLY, 2)));
        assertThat(days.getItems()).extracting(StandingOrderDialogController.Day::label)
                .containsExactly("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag");
        assertThat(intervals.getConverter().toString(intervals.getValue())).isEqualTo("alle 2 Wochen");
        robot.interact(stage::close);
    }

    @Test
    void aendernIstVorbelegtAuchMitUnueblichemTurnus(FxRobot robot) {
        open(robot, RENT);
        assertThat(this.<TextField>node("#recipientNameField").getText()).isEqualTo("Hausverwaltung");
        assertThat(this.<TextField>node("#ibanField").getText()).isEqualTo("DE02 1203 0000 0000 2020 51");
        assertThat(this.<TextField>node("#amountField").getText()).isEqualTo("850,00");
        ComboBox<StandingOrderDialogController.Interval> intervals = node("#intervalBox");
        assertThat(intervals.getValue()).isEqualTo(new StandingOrderDialogController.Interval(Schedule.Unit.MONTHLY, 4));
        assertThat(this.<ComboBox<StandingOrderDialogController.Day>>node("#dayBox").getValue().value()).isEqualTo(15);
        assertThat(this.<Label>node("#formTitle").getText()).isEqualTo("Dauerauftrag ändern");
        robot.interact(stage::close);
    }

    @Test
    void zeigtFehlerUndBleibtImFormular(FxRobot robot) {
        when(service.prepare(any())).thenThrow(new ValidationException(List.of("Bitte die erste Ausführung angeben.")));
        open(robot, null);
        robot.interact(() -> this.<Button>node("#nextButton").fire());

        assertThat(this.<Label>node("#errorLabel").getText()).isEqualTo("Bitte die erste Ausführung angeben.");
        assertThat(node("#formPane").isVisible()).isTrue();
        assertThat(controller.getResult()).isEmpty();
        robot.interact(stage::close);
    }

    private void assertButtonsComplete() {
        double sceneWidth = stage.getScene().getWidth();
        root.lookupAll(".dialog-buttons .button").stream()
                .map(Button.class::cast)
                .filter(Node::isVisible)
                .forEach(button -> {
                    assertThat(button.getWidth()).as(button.getText())
                            .isGreaterThanOrEqualTo(button.prefWidth(-1) - 0.5);
                    assertThat(button.localToScene(button.getLayoutBounds()).getMaxX()).as(button.getText())
                            .isLessThanOrEqualTo(sceneWidth + 0.5);
                });
    }
}
