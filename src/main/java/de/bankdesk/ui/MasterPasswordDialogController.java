package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Controller für {@code fxml/master-password-dialog.fxml}. Ausnahme vom üblichen Dialog-Muster:
 * Der Dialog erscheint vor dem Start von Spring, deshalb ist der Controller keine Spring-Bean und
 * wird nicht über {@link DialogService} geöffnet, sondern von {@code FxApplication}. Er prüft nur
 * die Eingabe und gibt das Passwort als char[] weiter; Öffnen der Datenbank, Fehlerauswertung
 * und Schließen übernimmt der Aufrufer. Wie beim PIN-Dialog hält das {@link PasswordField} den
 * Text intern als String; die Felder werden nach jeder Übergabe geleert. Das "Auge" zeigt das
 * Passwort (und die Wiederholung) im Klartext, wie die PIN im PIN-Dialog.
 */
public class MasterPasswordDialogController {

    static final int MIN_LENGTH = 8;

    @FXML private Label titleLabel;
    @FXML private PasswordField passwordField;
    @FXML private VBox repeatBox;
    @FXML private PasswordField repeatField;
    @FXML private TextField passwordVisibleField;
    @FXML private TextField repeatVisibleField;
    @FXML private ToggleButton showPasswordToggle;
    @FXML private FontIcon showPasswordIcon;
    @FXML private Tooltip showPasswordTooltip;
    @FXML private HBox busyBox;
    @FXML private Label busyLabel;
    @FXML private Label errorLabel;
    @FXML private Button openButton;
    @FXML private Button cancelButton;

    private boolean newDatabase;
    private Consumer<char[]> onSubmit = password -> { };
    private Runnable onCancel = () -> { };

    @FXML
    private void initialize() {
        passwordVisibleField.textProperty().bindBidirectional(passwordField.textProperty());
        repeatVisibleField.textProperty().bindBidirectional(repeatField.textProperty());
        showPasswordToggle.selectedProperty().addListener((obs, wasShown, show) -> showPassword(show));
    }

    /**
     * @param newDatabase {@code true}: noch keine Datenbank, Passwort wird mit Wiederholung festgelegt
     * @param onSubmit    bekommt das Passwort; das Array gilt nur während des Aufrufs und wird danach überschrieben
     * @param onCancel    "Beenden" bzw. Schließen des Fensters
     */
    public void init(boolean newDatabase, Consumer<char[]> onSubmit, Runnable onCancel) {
        this.newDatabase = newDatabase;
        this.onSubmit = onSubmit;
        this.onCancel = onCancel;
        titleLabel.setText(newDatabase ? "Masterpasswort festlegen" : "Masterpasswort eingeben");
        show(repeatBox, newDatabase);
    }

    /** Während die Datenbank geöffnet wird: Eingaben sperren, Fortschritt zeigen. */
    public void showBusy() {
        showBusy("Datenbank wird geöffnet …");
    }

    /** Wie {@link #showBusy()} mit eigenem Text, z. B. während der einmaligen Verschlüsselung. */
    public void showBusy(String message) {
        busyLabel.setText(message);
        show(errorLabel, false);
        show(busyBox, true);
        setInputDisabled(true);
    }

    /** Wird die Datenbank gerade geöffnet? Dann darf der Dialog nicht geschlossen werden. */
    public boolean isBusy() {
        return busyBox.isVisible();
    }

    /** Öffnen ist gescheitert: Meldung zeigen und erneute Eingabe ermöglichen. */
    public void showError(String message) {
        show(busyBox, false);
        setInputDisabled(false);
        clearFields();
        errorLabel.setText(message);
        show(errorLabel, true);
        activePasswordField().requestFocus();
    }

    @FXML
    private void onConfirm() {
        String password = passwordField.getText();
        if (password == null || password.isEmpty()) {
            showValidationError("Bitte das Masterpasswort eingeben.");
            return;
        }
        if (newDatabase) {
            if (password.length() < MIN_LENGTH) {
                showValidationError("Das Masterpasswort muss mindestens " + MIN_LENGTH + " Zeichen lang sein.");
                return;
            }
            if (!password.equals(repeatField.getText())) {
                showValidationError("Die beiden Eingaben stimmen nicht überein.");
                return;
            }
        }
        char[] result = password.toCharArray();
        clearFields();
        try {
            onSubmit.accept(result);
        } finally {
            Arrays.fill(result, '\0');
        }
    }

    @FXML
    private void onCancel() {
        clearFields();
        onCancel.run();
    }

    private void showValidationError(String message) {
        errorLabel.setText(message);
        show(errorLabel, true);
    }

    private void setInputDisabled(boolean disabled) {
        passwordField.setDisable(disabled);
        passwordVisibleField.setDisable(disabled);
        repeatField.setDisable(disabled);
        repeatVisibleField.setDisable(disabled);
        showPasswordToggle.setDisable(disabled);
        openButton.setDisable(disabled);
        cancelButton.setDisable(disabled);
    }

    private void clearFields() {
        passwordField.clear();
        repeatField.clear();
    }

    /** Schaltet beide Felder zwischen verdeckter und sichtbarer Eingabe um; Fokus und Cursor bleiben im Passwortfeld. */
    private void showPassword(boolean show) {
        swap(passwordField, passwordVisibleField, show);
        swap(repeatField, repeatVisibleField, show);
        showPasswordIcon.setIconLiteral(show ? "fas-eye-slash" : "fas-eye");
        showPasswordTooltip.setText(show ? "Passwort verbergen" : "Passwort anzeigen");
        TextField active = activePasswordField();
        active.requestFocus();
        active.positionCaret(active.getText() == null ? 0 : active.getText().length());
    }

    private TextField activePasswordField() {
        return showPasswordToggle.isSelected() ? passwordVisibleField : passwordField;
    }

    private static void swap(TextField hidden, TextField plain, boolean showPlain) {
        hidden.setVisible(!showPlain);
        hidden.setManaged(!showPlain);
        plain.setVisible(showPlain);
        plain.setManaged(showPlain);
    }

    /** Blendet ein und passt die Fenstergröße an, damit die Buttons sichtbar bleiben. */
    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
        if (node.getScene() != null && node.getScene().getWindow() != null) {
            node.getScene().getWindow().sizeToScene();
        }
    }
}
