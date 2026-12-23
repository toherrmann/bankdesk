package de.bankdesk.ui;

import javafx.event.Event;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;
import org.testfx.api.FxRobot;
import org.testfx.util.WaitForAsyncUtils;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Lädt eine FXML-Datei mit einem vorgegebenen Controller (statt aus dem Spring-Kontext). */
@UtilityClass
class FxTestSupport {

    static <C> C show(Stage stage, String fxml, Object controller) {
        FXMLLoader loader = new FXMLLoader(FxTestSupport.class.getResource(fxml));
        loader.setControllerFactory(type -> controller);
        try {
            Parent root = loader.load();
            stage.setScene(new Scene(root));
            stage.show();
            @SuppressWarnings("unchecked")
            C result = (C) loader.getController();
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Drückt eine Taste auf einem Knoten (Drücken und Loslassen, durch Filter und Handler des Knotens). */
    static void key(FxRobot robot, Node target, KeyCode code) {
        robot.interact(() -> {
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, false, false, false, false));
        });
        WaitForAsyncUtils.waitForFxEvents();
    }
}
