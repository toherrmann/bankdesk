package de.bankdesk.ui;

import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.PayeeCheck;
import de.bankdesk.bank.psd2.AuthorizationWait;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BookingCsvReader;
import de.bankdesk.service.BookingImportService.BookingImportResult;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.ChartImportResult;
import de.bankdesk.service.ChartOfAccountsCsv;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountView;
import de.bankdesk.service.LedgerRuleView;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.TransferPreview;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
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
    public Optional<BankAccessForm> editAccess(Window owner, BankAccess existing) {
        FXMLLoader loader = loader("/fxml/edit-dialog.fxml");
        Parent root = load(loader);
        EditDialogController controller = loader.getController();
        controller.init(existing);

        showAndWait(owner, root, existing == null ? "Neuer Bank-Zugang" : "Bank-Zugang bearbeiten");
        return controller.getResult();
    }

    /**
     * Fragt die PIN ab. Leer = abgebrochen. Der Aufrufer muss das Array nach Gebrauch überschreiben.
     *
     * @param hint    Hinweis im Dialog (z. B. „PIN abgelehnt“) oder {@code null}
     * @param canSave Auswahl „PIN speichern“ anbieten
     */
    public Optional<PinEntry> askPin(Window owner, BankAccess access, String hint, boolean canSave) {
        FXMLLoader loader = loader("/fxml/pin-dialog.fxml");
        Parent root = load(loader);
        PinDialogController controller = loader.getController();
        controller.init(access.getName() + " · BLZ " + access.getFormattedBankCode(), hint, canSave);

        showAndWait(owner, root, "PIN-Abfrage");
        return controller.getEntry();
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

    /** Zeigt die Details eines Umsatzes an (nur Anzeige). */
    public void showBooking(Window owner, AccountView account, BookingRow booking) {
        FXMLLoader loader = loader("/fxml/booking-details-dialog.fxml");
        Parent root = load(loader);
        BookingDetailsDialogController controller = loader.getController();
        controller.init(account, booking);

        showAndWait(owner, root, "Umsatz");
    }

    /** Zeigt die Zusammenfassung eines Kontenrundrufs an (nur Anzeige). */
    public void showRoundCall(Window owner, RoundCallReport report) {
        FXMLLoader loader = loader("/fxml/roundcall-dialog.fxml");
        Parent root = load(loader);
        RoundCallDialogController controller = loader.getController();
        controller.init(report);

        showAndWait(owner, root, "Kontenrundruf");
    }

    /** Neuer Kontenplan ({@code existing == null}) oder umbenennen. Ergebnis ist die ID; leer = abgebrochen. */
    public Optional<Long> editChart(Window owner, ChartOfAccountsView existing) {
        FXMLLoader loader = loader("/fxml/chart-dialog.fxml");
        Parent root = load(loader);
        ChartDialogController controller = loader.getController();
        controller.init(existing);

        showAndWait(owner, root, existing == null ? "Neuer Kontenplan" : "Kontenplan umbenennen");
        return controller.getResult();
    }

    /**
     * Import einer gelesenen CSV-Datei in einen neuen oder vorhandenen Kontenplan. Leer = abgebrochen oder
     * Datei fehlerhaft (die Fehler zeigt der Dialog).
     */
    public Optional<ChartImportResult> importChart(Window owner, String fileName, ChartOfAccountsCsv.ParseResult parsed,
                                                   List<ChartOfAccountsView> charts, ChartOfAccountsView selected) {
        FXMLLoader loader = loader("/fxml/chart-import-dialog.fxml");
        Parent root = load(loader);
        ChartImportDialogController controller = loader.getController();
        controller.init(fileName, parsed, charts, selected);

        showAndWait(owner, root, "Kontenplan importieren");
        return controller.getResult();
    }

    /** Import von Umsätzen aus einer gelesenen CSV-Datei in das Konto. Leer = abgebrochen. */
    public Optional<BookingImportResult> importBookings(Window owner, AccountView account, BookingCsvReader.CsvTable table) {
        FXMLLoader loader = loader("/fxml/booking-import-dialog.fxml");
        Parent root = load(loader);
        BookingImportDialogController controller = loader.getController();
        controller.init(account, table);

        showAndWait(owner, root, "Umsätze importieren");
        return controller.getResult();
    }

    /** Neues Sachkonto ({@code existing == null}) oder bearbeiten. Ergebnis ist die ID; leer = abgebrochen. */
    public Optional<Long> editLedgerAccount(Window owner, ChartOfAccountsView chart, LedgerAccountView existing) {
        FXMLLoader loader = loader("/fxml/ledger-account-dialog.fxml");
        Parent root = load(loader);
        LedgerAccountDialogController controller = loader.getController();
        controller.init(chart, existing);

        showAndWait(owner, root, existing == null ? "Neues Sachkonto" : "Sachkonto bearbeiten");
        return controller.getResult();
    }

    /** Neue Sachkonten-Regel ({@code existing == null}) oder bearbeiten. Ergebnis ist die ID; leer = abgebrochen. */
    public Optional<Long> editRule(Window owner, List<AccountView> accounts, LedgerRuleView existing) {
        FXMLLoader loader = loader("/fxml/rule-dialog.fxml");
        Parent root = load(loader);
        RuleDialogController controller = loader.getController();
        controller.init(accounts, existing);

        showAndWait(owner, root, existing == null ? "Neue Regel" : "Regel bearbeiten");
        return controller.getResult();
    }

    /** Überweisung erfassen und bestätigen. Leer = abgebrochen. */
    public Optional<TransferPreview> transfer(Window owner, List<AccountView> accounts, Long preselectedAccountId) {
        FXMLLoader loader = loader("/fxml/transfer-dialog.fxml");
        Parent root = load(loader);
        TransferDialogController controller = loader.getController();
        controller.init(accounts, preselectedAccountId);

        showAndWait(owner, root, "Überweisung");
        return controller.getResult();
    }

    /** Ergebnis der Empfängerprüfung vorlegen. {@code true} = trotzdem ausführen. */
    public boolean confirmPayee(Window owner, PayeeCheck check) {
        StringBuilder text = new StringBuilder();
        if (!check.text().isBlank()) {
            text.append(check.text()).append("\n\n");
        }
        for (PayeeCheck.Item item : check.items()) {
            text.append(item.status().label());
            if (item.iban() != null) {
                text.append(" – IBAN ").append(Ibans.format(item.iban()));
            }
            text.append('\n');
            if (item.enteredName() != null) {
                text.append("Eingegeben: ").append(item.enteredName()).append('\n');
            }
            if (item.nameAtBank() != null) {
                text.append("Name laut Empfängerbank: ").append(item.nameAtBank()).append('\n');
            }
            if (item.text() != null && !item.text().isBlank()) {
                text.append(item.text()).append('\n');
            }
        }
        text.append("\nWenn du trotzdem überweist, kann das Geld an einen anderen Empfänger gehen "
                + "und ist womöglich nicht zurückzuholen.");

        ButtonType execute = new ButtonType("Trotzdem überweisen", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.WARNING, text.toString(), cancel, execute);
        alert.initOwner(owner);
        alert.setTitle("Empfängerprüfung");
        alert.setHeaderText("Der Name passt nicht zum Empfängerkonto");
        // Abbrechen ist die Vorgabe, damit Enter nicht versehentlich überweist.
        ((javafx.scene.control.Button) alert.getDialogPane().lookupButton(execute)).setDefaultButton(false);
        ((javafx.scene.control.Button) alert.getDialogPane().lookupButton(cancel)).setDefaultButton(true);
        return alert.showAndWait().filter(execute::equals).isPresent();
    }

    /** Hinweis auf Freigabe in der Banking-App. {@code true} = Benutzer hat freigegeben. */
    public boolean confirmDecoupled(Window owner, String message) {
        ButtonType done = new ButtonType("Freigegeben", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, cancel, done);
        alert.initOwner(owner);
        alert.setTitle("Freigabe in der App");
        alert.setHeaderText("Bitte in der Banking-App freigeben");
        return alert.showAndWait().filter(done::equals).isPresent();
    }

    /**
     * Wartehinweis während der PSD2-Freigabe im Browser. Schließt sich selbst, sobald {@code wait} erledigt ist.
     * „Adresse einfügen …“ nimmt die Adresse der Rückleitung aus dem Browser an, falls die automatische Rückleitung
     * nicht ankommt. {@code true} = erledigt, {@code false} = abgebrochen.
     */
    public boolean awaitBrowserAuthorization(Window owner, URI url, boolean browserOpened,
                                             AuthorizationWait wait) {
        ButtonType paste = new ButtonType("Adresse einfügen …", ButtonBar.ButtonData.LEFT);
        ButtonType cancel = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType done = new ButtonType("Fertig", ButtonBar.ButtonData.OK_DONE);
        String text = (browserOpened
                ? "Im Browser hat sich die Anmeldeseite der Bank geöffnet. Bitte dort anmelden und den Zugriff freigeben."
                : "Bitte diese Adresse im Browser öffnen, bei der Bank anmelden und den Zugriff freigeben:\n"
                + url)
                + "\n\nDer Browser warnt danach vor dem Zertifikat von localhost; bitte fortfahren. "
                + "BankDesk übernimmt die Freigabe dann selbst.";
        Alert alert = new Alert(Alert.AlertType.INFORMATION, text, paste, cancel);
        alert.initOwner(owner);
        alert.setTitle("Freigabe bei der Bank");
        alert.setHeaderText("Warte auf die Freigabe im Browser …");
        // „Adresse einfügen …“ schließt den Dialog nicht.
        alert.getDialogPane().lookupButton(paste).addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            TextInputDialog input = new TextInputDialog();
            input.initOwner(alert.getDialogPane().getScene().getWindow());
            input.setTitle("Adresse einfügen");
            input.setHeaderText("Adresse aus der Adresszeile des Browsers nach der Freigabe");
            input.setContentText("Adresse:");
            input.showAndWait().ifPresent(pasted -> {
                if (!wait.acceptPastedUrl(pasted)) {
                    Alert error = new Alert(Alert.AlertType.ERROR,
                            "Die Adresse gehört nicht zu dieser Freigabe.", ButtonType.OK);
                    error.initOwner(alert.getDialogPane().getScene().getWindow());
                    error.setHeaderText(null);
                    error.showAndWait();
                }
            });
        });
        wait.code().whenComplete((code, failure) -> Platform.runLater(() -> {
            if (alert.isShowing()) {
                alert.setResult(done);
                alert.close();
            }
        }));
        if (wait.code().isDone()) {
            return true;
        }
        return alert.showAndWait().filter(done::equals).isPresent() || wait.code().isDone();
    }

    /** Sicherheitsabfrage. {@code true} = bestätigt. */
    public boolean confirm(Window owner, String title, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(header);
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    /** Auswahl aus einer Liste (z. B. TAN-Verfahren). Leer = abgebrochen. */
    public Optional<BankInteraction.Choice> choose(Window owner, String title, String message,
                                                   List<BankInteraction.Choice> options) {
        ChoiceDialog<BankInteraction.Choice> dialog = new ChoiceDialog<>(options.getFirst(), options);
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
        stage(owner, root, title).showAndWait();
    }

    /** Fenstermodale Dialog-Stage, deren Höhe dem Inhalt folgt (siehe {@link DialogSizing}). */
    static Stage stage(Window owner, Parent root, String title) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(title);
        stage.setResizable(false);
        stage.setScene(new Scene(root));
        DialogSizing.fitHeightToContent(stage);
        return stage;
    }
}
