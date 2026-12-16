package de.bankdesk.ui;

import javafx.geometry.Bounds;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;

import static org.assertj.core.api.Assertions.assertThat;

/** Dialoge wachsen mit ihrem Inhalt, damit die Button-Zeile nie abgeschnitten wird. */
@ExtendWith(ApplicationExtension.class)
class DialogSizingTest {

    private static final String LONG_TEXT = "Adresse des FinTS-Servers deiner Bank (PIN/TAN). ".repeat(8);

    private Label wrapping(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Label.USE_PREF_SIZE);
        return label;
    }

    @Test
    void buttonZeileBleibtSichtbarAuchNachEingeblendetemHinweis(FxRobot robot) {
        Label hint = wrapping(LONG_TEXT);
        hint.setVisible(false);
        hint.setManaged(false);
        Button save = new Button("Speichern");
        BorderPane root = new BorderPane(new VBox(12, wrapping(LONG_TEXT), hint), null, null, new HBox(save), null);
        root.setPrefWidth(400);
        Stage[] stage = new Stage[1];
        robot.interact(() -> {
            stage[0] = DialogService.stage(null, root, "Test");
            stage[0].show();
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertButtonVisible(stage[0], save);

        robot.interact(() -> {
            hint.setVisible(true);
            hint.setManaged(true);
        });
        WaitForAsyncUtils.waitForFxEvents();
        assertButtonVisible(stage[0], save);

        robot.interact(stage[0]::close);
    }

    @Test
    void hoechstensSoHochWieDerBildschirm(FxRobot robot) {
        double screenHeight = javafx.stage.Screen.getPrimary().getVisualBounds().getHeight();
        javafx.scene.control.ListView<String> list = new javafx.scene.control.ListView<>();
        list.setPrefHeight(100);
        Button save = new Button("Speichern");
        BorderPane root = new BorderPane(new VBox(12, wrapping(LONG_TEXT), list), null, null, new HBox(save), null);
        root.setPrefWidth(400);
        Stage[] stage = new Stage[1];
        robot.interact(() -> {
            stage[0] = DialogService.stage(null, root, "Test");
            stage[0].show();
        });
        WaitForAsyncUtils.waitForFxEvents();

        // Inhalt wächst nach dem Öffnen über den Bildschirm hinaus (z. B. eingeblendete Fehlerliste)
        robot.interact(() -> list.setPrefHeight(screenHeight * 2));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(stage[0].getHeight()).isLessThanOrEqualTo(screenHeight + 0.5);
        assertThat(stage[0].getY() + stage[0].getHeight())
                .isLessThanOrEqualTo(javafx.stage.Screen.getPrimary().getVisualBounds().getMaxY() + 0.5);
        assertButtonVisible(stage[0], save);

        robot.interact(stage[0]::close);
    }

    @Test
    void wirdBreiterWennEinButtonLaengerenTextBekommt(FxRobot robot) {
        Button cancel = new Button("Abbrechen");
        Button confirm = new Button("OK");
        for (Button button : new Button[] {cancel, confirm}) {
            button.setMinWidth(Button.USE_PREF_SIZE);
        }
        BorderPane root = new BorderPane(new Label("Inhalt"), null, null, new HBox(10, cancel, confirm), null);
        root.setPrefWidth(200);
        Stage[] stage = new Stage[1];
        robot.interact(() -> {
            stage[0] = DialogService.stage(null, root, "Test");
            stage[0].show();
        });
        WaitForAsyncUtils.waitForFxEvents();

        robot.interact(() -> confirm.setText("Echtzeitüberweisung freigeben ".repeat(2)));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(confirm.getWidth()).isGreaterThanOrEqualTo(confirm.prefWidth(-1) - 0.5);
        Bounds bounds = confirm.localToScene(confirm.getLayoutBounds());
        assertThat(bounds.getMaxX()).isLessThanOrEqualTo(stage[0].getScene().getWidth() + 0.5);

        robot.interact(stage[0]::close);
    }

    private static void assertButtonVisible(Stage stage, Button button) {
        // Layout-Grenzen: die sichtbaren Grenzen enthalten den Schatten des Buttons.
        Bounds bounds = button.localToScene(button.getLayoutBounds());
        assertThat(bounds.getMaxY()).isLessThanOrEqualTo(stage.getScene().getHeight() + 0.5);
    }
}
