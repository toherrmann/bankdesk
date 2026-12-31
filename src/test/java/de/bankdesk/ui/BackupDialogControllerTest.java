package de.bankdesk.ui;

import de.bankdesk.service.backup.BackupException;
import de.bankdesk.service.backup.BackupPreview;
import de.bankdesk.service.backup.BackupResult;
import de.bankdesk.service.backup.BackupService;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class BackupDialogControllerTest {

    @TempDir private static Path dir;

    private final BackupService service = mock(BackupService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final AtomicBoolean exited = new AtomicBoolean();
    private BackupDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        when(service.defaultTarget(anyBoolean()))
                .thenAnswer(call -> dir.resolve(call.<Boolean>getArgument(0) ? "s.zip.enc" : "s.zip"));
        controller = FxTestSupport.show(stage, "/fxml/backup-dialog.fxml", new BackupDialogController(service,
                new BankTaskRunner(), dialogs, () -> true, () -> exited.set(true)));
    }

    @Test
    void sichertVerschluesseltNurMitGleichemLangemPasswort(FxRobot robot) throws Exception {
        AtomicReference<String> used = new AtomicReference<>();
        BackupResult result = new BackupResult(dir.resolve("s.zip.enc"), 1, 2, 3, 0);
        when(service.create(any(), any())).thenAnswer(call -> {
            used.set(new String(call.<char[]>getArgument(1)));
            return result;
        });

        enter(robot, "kurz", "kurz");
        fire(robot);
        assertThat(text(robot, "#errorLabel")).contains("mindestens 8 Zeichen");
        enter(robot, "langes-passwort", "anderes-passwort");
        fire(robot);
        assertThat(text(robot, "#errorLabel")).contains("stimmen nicht überein");
        verify(service, never()).create(any(), any());

        enter(robot, "langes-passwort", "langes-passwort");
        fire(robot);
        await(() -> !stage.isShowing());

        assertThat(used).hasValue("langes-passwort");
        assertThat(controller.getResult()).contains(result);
    }

    @Test
    void ohneVerschluesselungWarntDerDialogUndAendertDieEndung(FxRobot robot) throws Exception {
        assertThat(visible(robot, "#plainWarning")).isFalse();

        robot.interact(() -> robot.lookup("#encryptBox").queryAs(CheckBox.class).setSelected(false));

        assertThat(visible(robot, "#plainWarning")).isTrue();
        assertThat(visible(robot, "#passwordBox")).isFalse();
        assertThat(robot.lookup("#fileField").queryAs(TextField.class).getText()).endsWith("s.zip");
        when(service.create(any(), isNull())).thenReturn(new BackupResult(dir.resolve("s.zip"), 1, 0, 0, 0));
        fire(robot);
        await(() -> !stage.isShowing());
        verify(service).create(any(), isNull());
    }

    @Test
    void stelltNachPruefungUndRueckfrageWiederHer(FxRobot robot) throws Exception {
        Path file = Files.writeString(dir.resolve("vorhanden.zip.enc"), "x");
        when(service.needsPassword(file)).thenReturn(true);
        BackupPreview preview = new BackupPreview(LocalDateTime.of(2026, 12, 31, 14, 30), "1.3.0", 1, 2, 345, 6);
        when(service.inspect(eq(file), any()))
                .thenThrow(new BackupException.WrongPassword("Das Passwort passt nicht zu dieser Sicherung."))
                .thenReturn(preview);
        when(service.restore(eq(file), any())).thenReturn(preview);

        robot.interact(() -> {
            robot.lookup("#restoreRadio").queryAs(RadioButton.class).setSelected(true);
            robot.lookup("#fileField").queryAs(TextField.class).setText(file.toString());
        });
        assertThat(visible(robot, "#passwordBox")).isTrue();
        assertThat(visible(robot, "#repeatBox")).isFalse();
        fire(robot);
        await(() -> visible(robot, "#errorLabel"));
        assertThat(text(robot, "#errorLabel")).contains("passt nicht");

        fire(robot);
        await(() -> visible(robot, "#previewBox"));
        assertThat(text(robot, "#previewLabel")).contains("31.12.2026 um 14:30 Uhr");
        assertThat(text(robot, "#previewDetails")).contains("Umsätze: 345");

        // Rückfrage verneint (Vorgabe des Mocks): nichts passiert
        fire(robot);
        verify(service, never()).restore(any(), any());

        when(dialogs.confirmCarefully(any(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        fire(robot);
        await(exited::get);
        verify(service).restore(eq(file), any());
    }

    @Test
    void andereDateiVerwirftDieVorschau(FxRobot robot) throws Exception {
        Path file = Files.writeString(dir.resolve("a.zip"), "x");
        when(service.inspect(eq(file), isNull()))
                .thenReturn(new BackupPreview(LocalDateTime.of(2026, 1, 1, 1, 1), "1", 1, 1, 1, 1));
        robot.interact(() -> {
            robot.lookup("#restoreRadio").queryAs(RadioButton.class).setSelected(true);
            robot.lookup("#fileField").queryAs(TextField.class).setText(file.toString());
        });
        fire(robot);
        await(() -> visible(robot, "#previewBox"));

        robot.interact(() -> robot.lookup("#fileField").queryAs(TextField.class).setText(dir.resolve("b.zip").toString()));

        assertThat(visible(robot, "#previewBox")).isFalse();
        assertThat(robot.lookup("#actionButton").queryAs(Button.class).getText()).isEqualTo("Sicherung prüfen");
    }

    private static void enter(FxRobot robot, String password, String repeat) {
        robot.interact(() -> {
            robot.lookup("#passwordField").queryAs(PasswordField.class).setText(password);
            robot.lookup("#repeatField").queryAs(PasswordField.class).setText(repeat);
        });
    }

    private static void fire(FxRobot robot) {
        robot.interact(() -> robot.lookup("#actionButton").queryAs(Button.class).fire());
    }

    private static void await(java.util.concurrent.Callable<Boolean> condition) throws Exception {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, condition);
        WaitForAsyncUtils.waitForFxEvents();
    }

    private static boolean visible(FxRobot robot, String query) {
        return robot.lookup(query).queryAs(Node.class).isVisible();
    }

    private static String text(FxRobot robot, String query) {
        return robot.lookup(query).queryAs(Label.class).getText();
    }
}
