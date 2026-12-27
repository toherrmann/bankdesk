package de.bankdesk.ui;

import javafx.scene.Node;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/** Masterpasswort-Dialog beim Start. Testdaten sind keine echten Passwörter. */
@ExtendWith(ApplicationExtension.class)
class MasterPasswordDialogControllerTest {

    private final List<String> submitted = new ArrayList<>();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private MasterPasswordDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/master-password-dialog.fxml", new MasterPasswordDialogController());
    }

    private void init(FxRobot robot, boolean newDatabase) {
        robot.interact(() -> controller.init(newDatabase,
                password -> submitted.add(new String(password)), () -> cancelled.set(true)));
    }

    private static boolean visible(FxRobot robot, String query) {
        return robot.lookup(query).queryAs(Node.class).isVisible();
    }

    private static String text(FxRobot robot, String query) {
        return robot.lookup(query).queryAs(Label.class).getText();
    }

    @Test
    void vorhandeneDatenbankFragtNurDasPasswortAb(FxRobot robot) {
        init(robot, false);

        assertThat(text(robot, "#titleLabel")).isEqualTo("Masterpasswort eingeben");
        assertThat(visible(robot, "#repeatBox")).isFalse();

        robot.clickOn("#passwordField").write("change-me");
        robot.clickOn("#openButton");

        assertThat(submitted).containsExactly("change-me");
        assertThat(robot.lookup("#passwordField").queryAs(PasswordField.class).getText()).isEmpty();
    }

    @Test
    void leeresPasswortWirdNichtAbgeschickt(FxRobot robot) {
        init(robot, false);

        robot.clickOn("#openButton");

        assertThat(submitted).isEmpty();
        assertThat(text(robot, "#errorLabel")).isEqualTo("Bitte das Masterpasswort eingeben.");
    }

    @Test
    void neueDatenbankVerlangtWiederholungUndMindestlaenge(FxRobot robot) {
        init(robot, true);
        assertThat(text(robot, "#titleLabel")).isEqualTo("Masterpasswort festlegen");
        assertThat(visible(robot, "#repeatBox")).isTrue();

        robot.clickOn("#passwordField").write("kurz");
        robot.clickOn("#repeatField").write("kurz");
        robot.clickOn("#openButton");
        assertThat(submitted).isEmpty();
        assertThat(text(robot, "#errorLabel")).contains("mindestens 8 Zeichen");

        robot.clickOn("#passwordField").write("-und-lang");
        robot.clickOn("#openButton");
        assertThat(submitted).isEmpty();
        assertThat(text(robot, "#errorLabel")).contains("stimmen nicht überein");

        robot.clickOn("#repeatField").write("-und-lang");
        robot.clickOn("#openButton");
        assertThat(submitted).containsExactly("kurz-und-lang");
    }

    @Test
    void sperrtEingabeWaehrendDesOeffnensUndZeigtFehler(FxRobot robot) {
        init(robot, false);
        robot.interact(() -> controller.showBusy());

        assertThat(visible(robot, "#busyBox")).isTrue();
        assertThat(robot.lookup("#passwordField").queryAs(Node.class).isDisabled()).isTrue();
        assertThat(robot.lookup("#openButton").queryAs(Node.class).isDisabled()).isTrue();
        assertThat(robot.lookup("#cancelButton").queryAs(Node.class).isDisabled()).isTrue();
        assertThat(controller.isBusy()).isTrue();

        robot.interact(() -> controller.showError("Das Masterpasswort ist falsch."));

        assertThat(visible(robot, "#busyBox")).isFalse();
        assertThat(controller.isBusy()).isFalse();
        assertThat(robot.lookup("#passwordField").queryAs(Node.class).isDisabled()).isFalse();
        assertThat(text(robot, "#errorLabel")).isEqualTo("Das Masterpasswort ist falsch.");
        assertThat(visible(robot, "#errorLabel")).isTrue();
    }

    @Test
    void zeigtTextWaehrendDerVerschluesselung(FxRobot robot) {
        init(robot, false);
        robot.interact(() -> controller.showBusy("Datenbank wird verschlüsselt (einmalig) …"));

        assertThat(text(robot, "#busyLabel")).isEqualTo("Datenbank wird verschlüsselt (einmalig) …");
        assertThat(controller.isBusy()).isTrue();
    }

    @Test
    void passwortIstAnfangsVerdeckt(FxRobot robot) {
        init(robot, true);

        assertThat(visible(robot, "#passwordField")).isTrue();
        assertThat(visible(robot, "#passwordVisibleField")).isFalse();
        assertThat(visible(robot, "#repeatField")).isTrue();
        assertThat(visible(robot, "#repeatVisibleField")).isFalse();
        assertThat(robot.lookup("#showPasswordToggle").queryAs(ToggleButton.class).isSelected()).isFalse();
    }

    @Test
    void augeZeigtUndVerbirgtPasswortUndWiederholung(FxRobot robot) {
        init(robot, true);
        robot.clickOn("#passwordField").write("geheim12");
        robot.clickOn("#repeatField").write("geheim12");

        robot.clickOn("#showPasswordToggle");

        assertThat(visible(robot, "#passwordVisibleField")).isTrue();
        assertThat(visible(robot, "#passwordField")).isFalse();
        assertThat(visible(robot, "#repeatVisibleField")).isTrue();
        assertThat(visible(robot, "#repeatField")).isFalse();
        assertThat(robot.lookup("#passwordVisibleField").queryAs(TextField.class).getText()).isEqualTo("geheim12");
        assertThat(robot.lookup("#repeatVisibleField").queryAs(TextField.class).getText()).isEqualTo("geheim12");
        assertThat(robot.lookup("#showPasswordIcon").queryAs(FontIcon.class).getIconLiteral()).isEqualTo("fas-eye-slash");

        robot.write("3"); // Fokus liegt nach dem Umschalten im sichtbaren Passwortfeld
        robot.clickOn("#showPasswordToggle");

        assertThat(visible(robot, "#passwordField")).isTrue();
        assertThat(visible(robot, "#repeatField")).isTrue();
        assertThat(robot.lookup("#passwordField").queryAs(PasswordField.class).getText()).isEqualTo("geheim123");
        assertThat(robot.lookup("#showPasswordIcon").queryAs(FontIcon.class).getIconLiteral()).isEqualTo("fas-eye");
    }

    @Test
    void liefertPasswortAuchBeiSichtbarerEingabeUndLeertDieFelder(FxRobot robot) {
        init(robot, true);
        robot.clickOn("#showPasswordToggle");
        robot.clickOn("#passwordVisibleField").write("geheim12");
        robot.clickOn("#repeatVisibleField").write("geheim12");

        robot.clickOn("#openButton");

        assertThat(submitted).containsExactly("geheim12");
        assertThat(robot.lookup("#passwordVisibleField").queryAs(TextField.class).getText()).isEmpty();
        assertThat(robot.lookup("#repeatVisibleField").queryAs(TextField.class).getText()).isEmpty();
    }

    @Test
    void sperrtAuchSichtbareEingabeUndAugeWaehrendDesOeffnens(FxRobot robot) {
        init(robot, false);
        robot.clickOn("#showPasswordToggle");
        robot.interact(() -> controller.showBusy());

        assertThat(robot.lookup("#passwordVisibleField").queryAs(Node.class).isDisabled()).isTrue();
        assertThat(robot.lookup("#showPasswordToggle").queryAs(Node.class).isDisabled()).isTrue();
    }

    @Test
    void beendenRuftAbbruchAuf(FxRobot robot) {
        init(robot, false);

        robot.clickOn("#cancelButton");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(cancelled).isTrue();
        assertThat(submitted).isEmpty();
        assertThat(stage.isShowing()).isTrue(); // Schließen übernimmt der Aufrufer (FxApplication)
    }

    /**
     * Mehrzeilige Hinweise brauchen minHeight = USE_PREF_SIZE, sonst schneidet JavaFX sie im Dialog
     * nach einer Zeile mit „…“ ab. Headless fällt das nicht auf (andere Schriftmetriken), deshalb wird
     * die Einstellung selbst geprüft.
     */
    @Test
    void mehrzeiligeHinweiseWerdenNichtAbgeschnitten(FxRobot robot) {
        for (String id : List.of("#repeatHint", "#storageHint", "#errorLabel")) {
            Label label = robot.lookup(id).queryAs(Label.class);
            assertThat(label.isWrapText()).as(id).isTrue();
            assertThat(label.getMinHeight()).as(id).isEqualTo(Region.USE_PREF_SIZE);
        }
    }
}
