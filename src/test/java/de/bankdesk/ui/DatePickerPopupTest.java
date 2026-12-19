package de.bankdesk.ui;

import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.DatePicker;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Der Kalender des DatePickers mit bankdesk.css: Blättern darf seine Größe nicht ändern. */
@ExtendWith(ApplicationExtension.class)
class DatePickerPopupTest {

    private DatePicker picker;

    @Start
    void start(Stage stage) {
        picker = new DatePicker(LocalDate.of(2026, 12, 19));
        Scene scene = new Scene(new StackPane(picker), 400, 300);
        scene.getStylesheets().add(getClass().getResource("/css/bankdesk.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    @Test
    void blaetternAendertDieGroesseNicht(FxRobot robot) {
        robot.interact(picker::show);
        WaitForAsyncUtils.waitForFxEvents();
        Node popup = robot.lookup(".date-picker-popup").query();
        List<Node> buttons = List.copyOf(popup.lookupAll(".spinner > .button"));
        assertThat(buttons).hasSize(4);
        Bounds before = popup.getLayoutBounds();

        // Jahr vor (bekommt den Fokus), dann Monat zurück
        robot.clickOn(buttons.get(3));
        robot.clickOn(buttons.get(0));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(popup.getLayoutBounds()).isEqualTo(before);
        assertThat(picker.getValue()).isEqualTo(LocalDate.of(2026, 12, 19));
        robot.interact(picker::hide);
    }
}
