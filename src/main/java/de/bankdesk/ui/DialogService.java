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
import de.bankdesk.service.BookingFilter;
import de.bankdesk.service.ChartImportResult;
import de.bankdesk.service.backup.BackupResult;
import de.bankdesk.service.datev.DatevExportResult;
import de.bankdesk.service.ChartOfAccountsCsv;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountView;
import de.bankdesk.service.LedgerRuleForm;
import de.bankdesk.service.LedgerRuleView;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.StandingOrderPreview;
import de.bankdesk.service.StandingOrderRow;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.layout.Region;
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
        controller.discardKey();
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
    public Optional<String> askTan(Window owner, TanTarget target, String challenge) {
        FXMLLoader loader = loader("/fxml/tan-dialog.fxml");
        Parent root = load(loader);
        TanDialogController controller = loader.getController();
        controller.init(target, challenge);

        showAndWait(owner, root, target.windowTitle("TAN-Abfrage"));
        return controller.getTan();
    }

    /** Fragt eine TAN zu einer photoTAN- oder QR-Grafik ab. Leer = abgebrochen. */
    public Optional<String> askPhotoTan(Window owner, TanTarget target, String challenge, byte[] image) {
        FXMLLoader loader = loader("/fxml/phototan-dialog.fxml");
        Parent root = load(loader);
        PhotoTanDialogController controller = loader.getController();
        controller.init(target, challenge, image);

        showAndWait(owner, root, target.windowTitle("TAN-Abfrage"));
        return controller.getTan();
    }

    /** Details eines Umsatzes; Verwendungszweck und Sachkonto bearbeitbar. Ergebnis ist der gespeicherte Umsatz, leer = nichts gespeichert. */
    public Optional<BookingRow> showBooking(Window owner, AccountView account, BookingRow booking) {
        FXMLLoader loader = loader("/fxml/booking-details-dialog.fxml");
        Parent root = load(loader);
        BookingDetailsDialogController controller = loader.getController();
        controller.init(account, booking);

        showAndWait(owner, root, "Umsatz");
        return controller.getResult();
    }

    /** Zusammenfassung mit Fehlern (z. B. „Alle abrufen“) als Hinweisdialog; lange Texte werden nicht gekürzt. */
    public void showReport(Window owner, String title, String text) {
        Alert alert = new Alert(Alert.AlertType.WARNING, text, ButtonType.OK);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        alert.showAndWait();
    }

    /** Zeigt die Zusammenfassung eines Kontenrundrufs an (nur Anzeige). */
    public void showRoundCall(Window owner, RoundCallReport report) {
        FXMLLoader loader = loader("/fxml/roundcall-dialog.fxml");
        Parent root = load(loader);
        RoundCallDialogController controller = loader.getController();
        controller.init(report);

        showAndWait(owner, root, "Kontenrundruf");
    }

    /** „Über BankDesk“ (Klick auf das Logo in der Kopfzeile, nur Anzeige). */
    public void showAbout(Window owner) {
        FXMLLoader loader = loader("/fxml/about-dialog.fxml");
        showAndWait(owner, load(loader), "Über BankDesk");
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

    /**
     * DATEV-Export der Umsätze des Kontos; der Umsatzfilter gilt zusätzlich zum Zeitraum im Dialog. Leer =
     * abgebrochen.
     */
    public Optional<DatevExportResult> datevExport(Window owner, AccountView account, BookingFilter filter) {
        FXMLLoader loader = loader("/fxml/datev-export-dialog.fxml");
        Parent root = load(loader);
        DatevExportDialogController controller = loader.getController();
        controller.init(account, filter);

        showAndWait(owner, root, "DATEV-Export");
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

    /**
     * Neue Regel ({@code existing == null}) oder bearbeiten; nach dem Speichern fragt der Dialog, ob sie jetzt angewendet
     * wird. Leer = abgebrochen.
     */
    public Optional<RuleDialogController.RuleSaved> editRule(Window owner, List<AccountView> accounts, LedgerRuleView existing) {
        FXMLLoader loader = loader("/fxml/rule-dialog.fxml");
        Parent root = load(loader);
        RuleDialogController controller = loader.getController();
        controller.init(accounts, existing);

        showAndWait(owner, root, existing == null ? "Neue Regel" : "Regel bearbeiten");
        return controller.getResult();
    }

    /** Neue Regel mit Vorbelegung (z. B. aus einem Umsatz), sonst wie {@link #editRule}. Leer = abgebrochen. */
    public Optional<RuleDialogController.RuleSaved> newRule(Window owner, List<AccountView> accounts, LedgerRuleForm preset) {
        return newRule(owner, accounts, preset, null);
    }

    /** Wie {@link #newRule(Window, List, LedgerRuleForm)}, mit Beispiel für Suchen und Ersetzen im Zweck. */
    public Optional<RuleDialogController.RuleSaved> newRule(Window owner, List<AccountView> accounts, LedgerRuleForm preset,
                                                             String sample) {
        FXMLLoader loader = loader("/fxml/rule-dialog.fxml");
        Parent root = load(loader);
        RuleDialogController controller = loader.getController();
        controller.initNew(accounts, preset, sample);

        showAndWait(owner, root, "Neue Regel");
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

    /**
     * Dauerauftrag erfassen bzw. ändern und bestätigen. Leer = abgebrochen.
     *
     * @param existing zu ändernder Dauerauftrag oder {@code null} für einen neuen
     */
    public Optional<StandingOrderPreview> standingOrder(Window owner, AccountView account,
                                                        StandingOrderRow existing) {
        FXMLLoader loader = loader("/fxml/standing-order-dialog.fxml");
        Parent root = load(loader);
        StandingOrderDialogController controller = loader.getController();
        controller.init(account, existing);

        showAndWait(owner, root, existing == null ? "Neuer Dauerauftrag" : "Dauerauftrag ändern");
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
    public boolean confirmDecoupled(Window owner, TanTarget target, String message) {
        FXMLLoader loader = loader("/fxml/decoupled-dialog.fxml");
        Parent root = load(loader);
        DecoupledDialogController controller = loader.getController();
        controller.init(target, message);

        showAndWait(owner, root, target.windowTitle("Freigabe in der App"));
        return controller.isConfirmed();
    }

    /**
     * Wartedialog während der PSD2-Freigabe im Browser; schließt sich selbst, sobald {@code wait} erledigt ist.
     * {@code true} = erledigt (auch mit Fehler), {@code false} = abgebrochen.
     *
     * @param reopen öffnet die Anmeldeseite erneut im Browser
     */
    public boolean awaitBrowserAuthorization(Window owner, URI url, boolean browserOpened, boolean automaticReturn,
                                             AuthorizationWait wait, Runnable reopen) {
        FXMLLoader loader = loader("/fxml/browser-auth-dialog.fxml");
        Parent root = load(loader);
        BrowserAuthDialogController controller = loader.getController();
        controller.init(url, browserOpened, automaticReturn, wait, reopen);
        if (wait.code().isDone()) {
            return true;
        }
        showAndWait(owner, root, "Freigabe bei der Bank");
        return controller.isDone();
    }

    /** Ja/Nein-Frage mit eigenen Button-Texten. {@code true} = {@code yes} gewählt. */
    public boolean ask(Window owner, String title, String header, String message, String yes, String no) {
        FXMLLoader loader = loader("/fxml/question-dialog.fxml");
        Parent root = load(loader);
        QuestionDialogController controller = loader.getController();
        controller.init(header, message, yes, no);

        showAndWait(owner, root, title);
        return controller.isYes();
    }

    /** Sicherheitsabfrage. {@code true} = bestätigt. */
    public boolean confirm(Window owner, String title, String header, String message) {
        return ask(owner, title, header, message, "OK", "Abbrechen");
    }

    /** Wie {@link #ask}, aber Enter wählt „Nein“ (für Schritte, die Daten ersetzen oder löschen). */
    public boolean confirmCarefully(Window owner, String title, String header, String message, String yes, String no) {
        FXMLLoader loader = loader("/fxml/question-dialog.fxml");
        Parent root = load(loader);
        QuestionDialogController controller = loader.getController();
        controller.init(header, message, yes, no);
        controller.preferNo();

        showAndWait(owner, root, title);
        return controller.isYes();
    }

    /** Hinweis, der bestätigt werden muss. */
    public void showInfo(Window owner, String title, String header, String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, text, ButtonType.OK);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        alert.showAndWait();
    }

    /** Datensicherung (Feature 45). Ergebnis ist eine fertige Sicherung; nach dem Zurückspielen beendet sich BankDesk. */
    public Optional<BackupResult> showBackup(Window owner) {
        FXMLLoader loader = loader("/fxml/backup-dialog.fxml");
        Parent root = load(loader);
        BackupDialogController controller = loader.getController();

        showAndWait(owner, root, "Datensicherung");
        return controller.getResult();
    }

    /** Auswahl aus einer Liste (z. B. TAN-Verfahren). Leer = abgebrochen. */
    public Optional<BankInteraction.Choice> choose(Window owner, TanTarget target, String title, String message,
                                                   List<BankInteraction.Choice> options) {
        ChoiceDialog<BankInteraction.Choice> dialog = new ChoiceDialog<>(options.getFirst(), options);
        dialog.initOwner(owner);
        dialog.setTitle(target.windowTitle(title));
        dialog.setHeaderText(title + ": " + target.heading()
                + (target.detail().isEmpty() ? "" : "\n" + target.detail()));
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

    /** Zeigt den Dialog; Spaltenbreiten seiner Tabellen wie zuletzt (Feature 43), gezogene werden übernommen. */
    private void showAndWait(Window owner, Parent root, String title) {
        Stage stage = stage(owner, root, title);
        Runnable capture = UiStateBinder.bind(root, context.getBean(UiState.class));
        stage.showAndWait();
        capture.run();
    }

    /** Fenstermodale Dialog-Stage, deren Höhe dem Inhalt folgt (siehe {@link DialogSizing}). */
    static Stage stage(Window owner, Parent root, String title) {
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(title);
        AppIcons.apply(stage);
        stage.setResizable(false);
        stage.setScene(new Scene(root));
        DialogSizing.fitHeightToContent(stage);
        return stage;
    }
}
