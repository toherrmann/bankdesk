package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.fints.TanPrompter;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ChoiceDialog;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

/**
 * Öffnet die modalen Dialoge. Die Dialog-Controller kommen aus dem Spring-Kontext
 * (Scope "prototype", also pro Dialog eine neue Instanz).
 */
@Service
public class DialogService {

    private final ApplicationContext context;

    public DialogService(ApplicationContext context) {
        this.context = context;
    }

    /** Neuer Zugang ({@code existing == null}) oder bestehenden bearbeiten. Leer = abgebrochen. */
    public Optional<BankAccess> editAccess(Window owner, BankAccess existing) {
        FXMLLoader loader = loader("/fxml/edit-dialog.fxml");
        Parent root = load(loader);
        EditDialogController controller = loader.getController();
        controller.init(existing);

        showAndWait(owner, root, existing == null ? "Neuer Bank-Zugang" : "Bank-Zugang bearbeiten");
        return controller.getResult();
    }

    /** Fragt die PIN ab. Leer = abgebrochen. Der Aufrufer muss das Array nach Gebrauch überschreiben. */
    public Optional<char[]> askPin(Window owner, BankAccess access) {
        FXMLLoader loader = loader("/fxml/pin-dialog.fxml");
        Parent root = load(loader);
        PinDialogController controller = loader.getController();
        controller.init(access);

        showAndWait(owner, root, "PIN-Abfrage");
        return controller.getPin();
    }

    /** Fragt eine TAN ab. Leer = abgebrochen. */
    public Optional<String> askTan(Window owner, String challenge) {
        FXMLLoader loader = loader("/fxml/tan-dialog.fxml");
        Parent root = load(loader);
        TanDialogController controller = loader.getController();
        controller.init(challenge);

        showAndWait(owner, root, "TAN-Abfrage");
        return controller.getTan();
    }

    /** Fragt eine TAN zu einer photoTAN- oder QR-Grafik ab. Leer = abgebrochen. */
    public Optional<String> askPhotoTan(Window owner, String challenge, byte[] image) {
        FXMLLoader loader = loader("/fxml/phototan-dialog.fxml");
        Parent root = load(loader);
        PhotoTanDialogController controller = loader.getController();
        controller.init(challenge, image);

        showAndWait(owner, root, "TAN-Abfrage");
        return controller.getTan();
    }

    /** Auswahl aus einer Liste (z. B. TAN-Verfahren). Leer = abgebrochen. */
    public Optional<TanPrompter.Choice> choose(Window owner, String title, String message,
                                               List<TanPrompter.Choice> options) {
        ChoiceDialog<TanPrompter.Choice> dialog = new ChoiceDialog<>(options.get(0), options);
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(title);
        dialog.setContentText(message);
        return dialog.showAndWait();
    }

    private FXMLLoader loader(String resource) {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(resource));
        loader.setControllerFactory(context::getBean);
        return loader;
    }

    private static Parent load(FXMLLoader loader) {
        try {
            return loader.load();
        } catch (IOException e) {
            throw new UncheckedIOException("FXML konnte nicht geladen werden", e);
        }
    }

    private static void showAndWait(Window owner, Parent root, String title) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(title);
        stage.setResizable(false);
        stage.setScene(new Scene(root));
        stage.showAndWait();
    }
}
