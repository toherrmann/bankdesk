package de.bankdesk.ui;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Controller für {@code fxml/restart-window.fxml}: „BankDesk startet neu …“, sichtbar, bis das neue BankDesk sein
 * erstes Fenster zeigt. Keine Spring-Bean, weil der Spring-Kontext dabei schon geschlossen wird.
 */
public class RestartWindowController {

    @FXML private ProgressIndicator progress;
    @FXML private Label messageLabel;
    @FXML private Button quitButton;

    private Runnable exit = Platform::exit;

    /** Öffnet das Fenster; im FX-Thread aufrufen. */
    public static RestartWindowController open() {
        return open(new Stage(), Platform::exit);
    }

    static RestartWindowController open(Stage stage, Runnable exit) {
        FXMLLoader loader = new FXMLLoader(RestartWindowController.class.getResource("/fxml/restart-window.fxml"));
        Parent root;
        try {
            root = loader.load();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        RestartWindowController controller = loader.getController();
        controller.exit = exit;
        stage.setTitle("BankDesk");
        AppIcons.apply(stage);
        stage.setResizable(false);
        stage.setScene(new Scene(root));
        DialogSizing.fitHeightToContent(stage);
        // Erst nach einem Fehler schließbar: Vorher liefe der Neustart unsichtbar weiter
        stage.setOnCloseRequest(event -> {
            event.consume();
            if (controller.quitButton.isVisible()) {
                controller.quit();
            }
        });
        stage.show();
        return controller;
    }

    /** Das neue BankDesk hat kein Fenster geöffnet. */
    public void showFailed() {
        progress.setVisible(false);
        progress.setManaged(false);
        messageLabel.setText("Der Neustart hat nicht geklappt. Bitte BankDesk beenden und von Hand starten. "
                + "Deine Daten sind gespeichert.");
        quitButton.setVisible(true);
        quitButton.setManaged(true);
        messageLabel.getScene().getWindow().sizeToScene();
        quitButton.requestFocus();
    }

    @FXML
    private void quit() {
        exit.run();
    }
}
