package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.TransferForm;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.TransferService;
import de.bankdesk.service.ValidationException;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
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

    /** Konto ohne Überweisungsrecht laut UPD (wie das flatex-Konto). */
    private static final AccountView NO_TRANSFER = new AccountView(8L, 1L, "Testbank", "Verrechnung", "Giro",
            "DE02120300000000202051", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null,
            java.util.Set.of("HKSAL", "HKKAZ"));

    /** Konto mit Überweisung, aber ohne Echtzeit. */
    private static final AccountView NO_INSTANT = new AccountView(9L, 1L, "Testbank", "Tagesgeld", "Giro",
            "DE02500105170137075030", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null,
            java.util.Set.of("HKSAL", "HKKAZ", "HKCCS"));

    private final TransferService service = mock(TransferService.class);
    private TransferDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/transfer-dialog.fxml", new TransferDialogController(service));
        controller.init(List.of(GIRO, NO_TRANSFER, NO_INSTANT), 7L);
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

    private void select(FxRobot robot, AccountView account) {
        @SuppressWarnings("unchecked")
        javafx.scene.control.ComboBox<AccountView> box = robot.lookup("#accountBox").query();
        robot.interact(() -> box.getSelectionModel().select(account));
    }

    private boolean visible(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Node.class).isVisible();
    }

    @Test
    void echtzeitNurBeiFreigeschaltetemKontoUndStandardmaessigAus(FxRobot robot) {
        CheckBox instant = robot.lookup("#instantCheck").queryAs(CheckBox.class);
        assertThat(visible(robot, "#instantCheck")).as("Freigaben unbekannt").isTrue();
        assertThat(instant.isSelected()).isFalse();

        select(robot, NO_INSTANT);
        assertThat(visible(robot, "#instantCheck")).isFalse();
        assertThat(visible(robot, "#accountHint")).isFalse();
        assertThat(robot.lookup("#nextButton").queryAs(Node.class).isDisabled()).isFalse();
    }

    @Test
    void kontoOhneUeberweisungsrechtSperrtWeiter(FxRobot robot) {
        select(robot, NO_TRANSFER);

        assertThat(visible(robot, "#accountHint")).isTrue();
        assertThat(robot.lookup("#accountHint").queryAs(Label.class).getText()).isEqualTo(TransferService.NO_TRANSFER);
        assertThat(robot.lookup("#nextButton").queryAs(Node.class).isDisabled()).isTrue();
        assertThat(visible(robot, "#instantCheck")).isFalse();

        select(robot, GIRO);
        assertThat(robot.lookup("#nextButton").queryAs(Node.class).isDisabled()).isFalse();
    }

    @Test
    void terminUndEchtzeitSchliessenSichAus(FxRobot robot) {
        CheckBox instant = robot.lookup("#instantCheck").queryAs(CheckBox.class);
        DatePicker date = robot.lookup("#executionDatePicker").queryAs(DatePicker.class);

        robot.interact(() -> instant.setSelected(true));
        assertThat(date.isDisabled()).isTrue();
        robot.interact(() -> instant.setSelected(false));
        robot.interact(() -> date.setValue(java.time.LocalDate.of(2027, 1, 15)));
        assertThat(instant.isDisabled()).isTrue();
    }

    @Test
    void bestaetigungZeigtEchtzeitDeutlich(FxRobot robot) {
        TransferPreview instantPreview = new TransferPreview(7L, "Girokonto", "DE40123456780000123456",
                "Erika Mustermann", "Max Mustermann", "DE89370400440532013000", null, new BigDecimal("10.00"),
                "EUR", "Test", null, true);
        when(service.prepare(any())).thenReturn(instantPreview);
        fillForm(robot);
        robot.clickOn("#instantCheck");

        robot.clickOn("#nextButton");

        ArgumentCaptor<TransferForm> form = ArgumentCaptor.forClass(TransferForm.class);
        verify(service).prepare(form.capture());
        assertThat(form.getValue().instant()).isTrue();
        Label confirmDate = robot.lookup("#confirmDate").queryAs(Label.class);
        assertThat(confirmDate.getText()).isEqualTo("Echtzeit – sofort und unwiderruflich");
        assertThat(confirmDate.getStyleClass()).contains("confirm-instant");
        assertThat(robot.lookup("#confirmButton").queryAs(javafx.scene.control.Button.class).getText())
                .isEqualTo("Echtzeitüberweisung freigeben");
    }

    /**
     * Bug 6: Bei Echtzeit wurden die Button-Texte im Schritt „Überweisung prüfen“ mit „…“ gekürzt. Eigene Stage
     * wie im echten Dialog ({@link DialogService#stage}), nicht die von TestFX geteilte Primär-Stage.
     */
    @Test
    void buttonsImPruefschrittNichtAbgeschnittenBeiEchtzeit(FxRobot robot) {
        TransferPreview instantPreview = new TransferPreview(7L, "Girokonto", "DE40123456780000123456",
                "Erika Mustermann", "Max Mustermann", "DE89370400440532013000", null, new BigDecimal("10.00"),
                "EUR", "Test", null, true);
        when(service.prepare(any())).thenReturn(instantPreview);
        Stage[] dialog = new Stage[1];
        robot.interact(() -> {
            javafx.fxml.FXMLLoader loader = new javafx.fxml.FXMLLoader(getClass().getResource("/fxml/transfer-dialog.fxml"));
            loader.setControllerFactory(type -> new TransferDialogController(service));
            try {
                javafx.scene.Parent root = loader.load();
                ((TransferDialogController) loader.getController()).init(List.of(GIRO), 7L);
                dialog[0] = DialogService.stage(null, root, "Überweisung");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            dialog[0].show();
        });
        WaitForAsyncUtils.waitForFxEvents();
        javafx.scene.Parent root = dialog[0].getScene().getRoot();

        robot.interact(() -> {
            ((javafx.scene.control.TextField) root.lookup("#recipientNameField")).setText("Max Mustermann");
            ((javafx.scene.control.TextField) root.lookup("#ibanField")).setText("DE89370400440532013000");
            ((javafx.scene.control.TextField) root.lookup("#amountField")).setText("10,00");
            ((CheckBox) root.lookup("#instantCheck")).setSelected(true);
            ((javafx.scene.control.Button) root.lookup("#nextButton")).fire();
        });
        WaitForAsyncUtils.waitForFxEvents();

        javafx.scene.control.Button confirm = (javafx.scene.control.Button) root.lookup("#confirmButton");
        assertThat(confirm.isVisible()).isTrue();
        assertThat(confirm.getText()).isEqualTo("Echtzeitüberweisung freigeben");
        double sceneWidth = dialog[0].getScene().getWidth();
        root.lookupAll(".dialog-buttons .button").stream()
                .map(javafx.scene.control.Button.class::cast)
                .filter(Node::isVisible)
                .forEach(button -> {
                    assertThat(button.getWidth()).as(button.getText())
                            .isGreaterThanOrEqualTo(button.prefWidth(-1) - 0.5);
                    assertThat(button.localToScene(button.getLayoutBounds()).getMaxX()).as(button.getText())
                            .isLessThanOrEqualTo(sceneWidth + 0.5);
                });

        robot.interact(dialog[0]::close);
    }
}
