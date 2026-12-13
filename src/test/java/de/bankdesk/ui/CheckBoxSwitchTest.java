package de.bankdesk.ui;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import static org.assertj.core.api.Assertions.assertThat;

/** Mit {@code bankdesk.css} erscheint jede CheckBox als Schieberegler: breite Schiene, Knopf wandert nach rechts. */
@ExtendWith(ApplicationExtension.class)
class CheckBoxSwitchTest {

    private final CheckBox check = new CheckBox("Regel aktiv");

    @Start
    void start(Stage stage) {
        Scene scene = new Scene(new StackPane(check), 300, 100);
        scene.getStylesheets().add(getClass().getResource("/css/bankdesk.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void schieneIstBreiterAlsHochUndKnopfWandertNachRechts(FxRobot robot) {
        Region box = (Region) check.lookup(".box");
        Node mark = check.lookup(".mark");
        assertThat(box.getWidth()).isGreaterThan(box.getHeight() * 1.5);
        double offX = mark.getBoundsInParent().getMinX();

        robot.clickOn(check);
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(check.isSelected()).isTrue();
        assertThat(mark.getBoundsInParent().getMinX()).isGreaterThan(offX + 10);
    }

    @Test
    void schieneBehaeltImFokusIhreGroesse(FxRobot robot) {
        Region box = (Region) check.lookup(".box");
        robot.interact(() -> check.getParent().requestFocus());
        WaitForAsyncUtils.waitForFxEvents();
        double width = box.getWidth();
        double height = box.getHeight();

        robot.interact(check::requestFocus);
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(check.isFocused()).isTrue();
        assertThat(box.getWidth()).isEqualTo(width);
        assertThat(box.getHeight()).isEqualTo(height);
    }
}
