package de.bankdesk.ui;

import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kordamp.ikonli.javafx.FontIcon;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** PIN-Dialog: Eingabe verdeckt, per "Auge" sichtbar umschaltbar. Testdaten sind keine echten PINs. */
@ExtendWith(ApplicationExtension.class)
class PinDialogControllerTest {

    private PinDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/pin-dialog.fxml", new PinDialogController());
        controller.init("Testbank · BLZ 123 456 78");
    }

    private static PasswordField hidden(FxRobot robot) {
        return robot.lookup("#pinField").queryAs(PasswordField.class);
    }

    private static TextField visible(FxRobot robot) {
        return robot.lookup("#pinVisibleField").queryAs(TextField.class);
    }

    @Test
    void pinIstAnfangsVerdeckt(FxRobot robot) {
        assertThat(hidden(robot).isVisible()).isTrue();
        assertThat(visible(robot).isVisible()).isFalse();
        assertThat(robot.lookup("#showPinToggle").queryAs(ToggleButton.class).isSelected()).isFalse();
    }

    @Test
    void augeZeigtUndVerbirgtDiePin(FxRobot robot) {
        robot.clickOn("#pinField").write("1234");

        robot.clickOn("#showPinToggle");

        assertThat(visible(robot).isVisible()).isTrue();
        assertThat(hidden(robot).isVisible()).isFalse();
        assertThat(visible(robot).getText()).isEqualTo("1234");
        assertThat(robot.lookup("#showPinIcon").queryAs(FontIcon.class).getIconLiteral()).isEqualTo("fas-eye-slash");

        robot.write("5");
        robot.clickOn("#showPinToggle");

        assertThat(hidden(robot).isVisible()).isTrue();
        assertThat(hidden(robot).getText()).isEqualTo("12345");
        assertThat(robot.lookup("#showPinIcon").queryAs(FontIcon.class).getIconLiteral()).isEqualTo("fas-eye");
    }

    @Test
    void liefertPinAuchBeiSichtbarerEingabeUndLeertDieFelder(FxRobot robot) {
        PasswordField hiddenField = hidden(robot);
        TextField visibleField = visible(robot);
        robot.clickOn("#showPinToggle");
        robot.clickOn("#pinVisibleField").write("1234");
        robot.clickOn("Verbinden");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(controller.getEntry()).hasValueSatisfying(entry ->
                assertThat(entry.pin()).containsExactly('1', '2', '3', '4'));
        assertThat(hiddenField.getText()).isEmpty();
        assertThat(visibleField.getText()).isEmpty();
        assertThat(stage.isShowing()).isFalse();
    }

    @Test
    void ohneSchluesselbundGibtEsKeineAuswahlUndNichtsWirdGespeichert(FxRobot robot) {
        assertThat(robot.lookup("#savePinBox").queryAs(CheckBox.class).isVisible()).isFalse();

        robot.clickOn("#pinField").write("1234");
        robot.clickOn("Verbinden");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(controller.getEntry()).hasValueSatisfying(entry -> assertThat(entry.save()).isFalse());
    }

    @Test
    void pinSpeichernIstVorausgewaehltUndAbwaehlbar(FxRobot robot) {
        robot.interact(() -> controller.init("Testbank · BLZ 123 456 78", null, true));
        CheckBox savePin = robot.lookup("#savePinBox").queryAs(CheckBox.class);
        assertThat(savePin.isVisible()).isTrue();
        assertThat(savePin.isSelected()).isTrue();

        robot.clickOn("#savePinBox");
        robot.clickOn("#pinField").write("1234");
        robot.clickOn("Verbinden");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(controller.getEntry()).hasValueSatisfying(entry -> assertThat(entry.save()).isFalse());
    }

    @Test
    void zeigtDenHinweisAufEineAbgelehntePin(FxRobot robot) {
        robot.interact(() -> controller.init("Testbank · BLZ 123 456 78",
                "Die gespeicherte PIN wurde abgelehnt und gelöscht.", true));

        Label error = robot.lookup("#errorLabel").queryAs(Label.class);
        assertThat(error.isVisible()).isTrue();
        assertThat(error.getText()).contains("abgelehnt");
    }

    /**
     * Mehrzeilige Hinweise brauchen minHeight = USE_PREF_SIZE, sonst schneidet JavaFX sie im Dialog
     * nach einer Zeile mit „…“ ab. Headless fällt das nicht auf (andere Schriftmetriken), deshalb wird
     * die Einstellung selbst geprüft.
     */
    @Test
    void mehrzeiligeHinweiseWerdenNichtAbgeschnitten(FxRobot robot) {
        for (String id : List.of("#storageHint", "#errorLabel")) {
            Label label = robot.lookup(id).queryAs(Label.class);
            assertThat(label.isWrapText()).as(id).isTrue();
            assertThat(label.getMinHeight()).as(id).isEqualTo(Region.USE_PREF_SIZE);
        }
    }
}
