package de.bankdesk.ui;

import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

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
}
