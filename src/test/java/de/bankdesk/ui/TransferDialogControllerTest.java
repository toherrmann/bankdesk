package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.TransferForm;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.TransferService;
import de.bankdesk.service.ValidationException;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class TransferDialogControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", "Erika Mustermann", new BigDecimal("100.00"), null, null, null, null);

    private static final TransferPreview PREVIEW = new TransferPreview(7L, "Girokonto", "DE40123456780000123456",
            "Erika Mustermann", "Max Mustermann", "DE89370400440532013000", null, new BigDecimal("1234.50"), "EUR",
            "Rechnung 4711", null);

    private final TransferService service = mock(TransferService.class);
    private TransferDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/transfer-dialog.fxml", new TransferDialogController(service));
        controller.init(List.of(GIRO), 7L);
    }

    private void fillForm(FxRobot robot) {
        robot.clickOn("#recipientNameField").write("Max Mustermann");
        robot.clickOn("#ibanField").write("DE89 3704 0044 0532 0130 00");
        robot.clickOn("#amountField").write("1.234,50");
        robot.clickOn("#purposeField").write("Rechnung 4711");
    }

    @Test
    void zeigtIbanPruefungSchonBeimTippen(FxRobot robot) {
        robot.clickOn("#ibanField").write("DE88 3704 0044 0532 0130 00");
        assertThat(robot.lookup("#ibanHint").queryAs(Label.class).getText()).contains("Prüfziffer");

        javafx.scene.control.TextField field = robot.lookup("#ibanField").queryAs(javafx.scene.control.TextField.class);
        robot.interact(field::clear);
        robot.clickOn(field).write("DE89370400440532013000");
        assertThat(robot.lookup("#ibanHint").queryAs(Label.class).getText()).contains("gültig");
    }

    @Test
    void zeigtValidierungsfehlerUndBleibtImFormular(FxRobot robot) {
        when(service.prepare(any())).thenThrow(new ValidationException(List.of("Die IBAN ist ungültig.")));

        robot.clickOn("#nextButton");

        assertThat(robot.lookup("#errorLabel").queryAs(Label.class).getText()).isEqualTo("Die IBAN ist ungültig.");
        assertThat(robot.lookup("#confirmPane").queryAs(Node.class).isVisible()).isFalse();
    }

    @Test
    void bestaetigungsansichtZeigtAlleDatenUndLiefertDenAuftrag(FxRobot robot) {
        when(service.prepare(any())).thenReturn(PREVIEW);
        fillForm(robot);

        robot.clickOn("#nextButton");

        ArgumentCaptor<TransferForm> form = ArgumentCaptor.forClass(TransferForm.class);
        verify(service).prepare(form.capture());
        assertThat(form.getValue().accountId()).isEqualTo(7L);
        assertThat(form.getValue().recipientIban()).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(form.getValue().amountText()).isEqualTo("1.234,50");

        assertThat(robot.lookup("#confirmPane").queryAs(Node.class).isVisible()).isTrue();
        assertThat(robot.lookup("#confirmRecipient").queryAs(Label.class).getText()).isEqualTo("Max Mustermann");
        assertThat(robot.lookup("#confirmIban").queryAs(Label.class).getText()).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(robot.lookup("#confirmAmount").queryAs(Label.class).getText()).isEqualTo("1.234,50 €");
        assertThat(robot.lookup("#confirmPurpose").queryAs(Label.class).getText()).isEqualTo("Rechnung 4711");
        assertThat(robot.lookup("#confirmSource").queryAs(Label.class).getText()).contains("DE40 1234 5678 0000 1234 56");
        assertThat(robot.lookup("#confirmDate").queryAs(Label.class).getText()).isEqualTo("sofort");

        robot.clickOn("#confirmButton");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(controller.getResult()).contains(PREVIEW);
        assertThat(stage.isShowing()).isFalse();
    }

    @Test
    void zurueckFuehrtOhneErgebnisInsFormular(FxRobot robot) {
        when(service.prepare(any())).thenReturn(PREVIEW);
        fillForm(robot);
        robot.clickOn("#nextButton");

        robot.clickOn("#backButton");

        assertThat(robot.lookup("#formPane").queryAs(Node.class).isVisible()).isTrue();
        assertThat(robot.lookup("#confirmPane").queryAs(Node.class).isVisible()).isFalse();
        assertThat(controller.getResult()).isEmpty();
    }
}
