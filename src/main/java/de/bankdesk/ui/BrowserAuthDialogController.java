package de.bankdesk.ui;

import de.bankdesk.bank.psd2.AuthorizationWait;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Wartedialog während der PSD2-Freigabe im Browser. Schließt sich selbst, sobald die Freigabe erledigt ist
 * (Rückleitung, eingefügte Adresse, Ablehnung, Zeitlimit). Zeigt die Adresse der Anmeldeseite immer an, damit sie sich
 * auch ohne automatisch geöffneten Browser nutzen lässt.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class BrowserAuthDialogController {

    @FXML private Label statusLabel;
    @FXML private Label infoLabel;
    @FXML private TextField urlField;
    @FXML private Label pasteLabel;
    @FXML private TextField pasteField;
    @FXML private Label errorLabel;

    private URI url;
    private AuthorizationWait wait;
    private Runnable reopen;
    private boolean cancelled;

    void init(URI url, boolean browserOpened, boolean automaticReturn, AuthorizationWait wait, Runnable reopen) {
        this.url = url;
        this.wait = wait;
        this.reopen = reopen;
        urlField.setText(url.toString());
        statusLabel.setText("Warte auf die Freigabe im Browser …");
        StringBuilder info = new StringBuilder(browserOpened
                ? "Im Browser hat sich die Anmeldeseite der Bank geöffnet. "
                : "Bitte die Adresse unten im Browser öffnen. ")
                .append("Dort anmelden und den Zugriff für BankDesk freigeben.");
        if (automaticReturn) {
            info.append("\n\nDanach warnt der Browser vor dem Zertifikat von localhost; bitte fortfahren. "
                    + "BankDesk übernimmt die Freigabe dann selbst.");
            pasteLabel.setText("Nur falls das nicht klappt: Adresse aus der Adresszeile des Browsers einfügen");
        } else {
            info.append("\n\nDie automatische Rückleitung ist nicht verfügbar (z. B. Port belegt). Nach der Freigabe "
                    + "zeigt der Browser eine Fehlerseite; deren Adresse bitte unten einfügen.");
            pasteLabel.setText("Adresse aus der Adresszeile des Browsers nach der Freigabe");
        }
        infoLabel.setText(info.toString());
        wait.code().whenComplete((code, failure) -> Platform.runLater(this::close));
    }

    /** {@code true}, wenn die Freigabe erledigt ist (auch mit Fehler); {@code false} = abgebrochen. */
    boolean isDone() {
        return !cancelled && wait.code().isDone();
    }

    @FXML
    private void onCopy() {
        ClipboardContent content = new ClipboardContent();
        content.putString(url.toString());
        Clipboard.getSystemClipboard().setContent(content);
    }

    @FXML
    private void onOpen() {
        reopen.run();
    }

    @FXML
    private void onPaste() {
        if (!wait.acceptPastedUrl(pasteField.getText())) {
            errorLabel.setText("Die Adresse gehört nicht zu dieser Freigabe. Bitte die vollständige Adresse nach der "
                    + "Freigabe einfügen (mit code und state).");
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
        }
    }

    @FXML
    private void onCancel() {
        cancelled = !wait.code().isDone();
        close();
    }

    private void close() {
        if (urlField.getScene() != null && urlField.getScene().getWindow() instanceof Stage stage) {
            stage.close();
        }
    }
}
