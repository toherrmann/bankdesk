package de.bankdesk.ui;

import de.bankdesk.service.AboutInfo;
import de.bankdesk.service.AboutService;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Stage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Controller für {@code fxml/about-dialog.fxml}: „Über BankDesk“ mit Version, Systemangaben, Lizenz und Links,
 * dazu Unterstützung per PayPal (QR-Code und Link). Nur Anzeige; Links öffnet der Standard-Browser über
 * {@link BrowserOpener}.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class AboutDialogController {

    private final AboutService service;
    private final ObjectProvider<BrowserOpener> opener;
    private final StatusInfo statusInfo;

    @FXML private Label versionLabel;
    @FXML private Label modeLabel;
    @FXML private Label javaLabel;
    @FXML private Label javaFxLabel;
    @FXML private Label osLabel;
    @FXML private Hyperlink dataDirLink;
    @FXML private Button copyButton;
    @FXML private Button closeButton;

    private AboutInfo info;

    public AboutDialogController(AboutService service, ObjectProvider<BrowserOpener> opener, StatusInfo statusInfo) {
        this.service = service;
        this.opener = opener;
        this.statusInfo = statusInfo;
    }

    @FXML
    private void initialize() {
        info = service.info();
        versionLabel.setText("Version " + info.version());
        modeLabel.setText(info.mode());
        javaLabel.setText(info.java());
        javaFxLabel.setText(info.javaFx());
        osLabel.setText(info.os());
        dataDirLink.setText(info.dataDir().toString());
        // Fokus auf „Schließen“ statt auf den ersten Link
        Platform.runLater(closeButton::requestFocus);
    }

    @FXML
    private void onWebsite() {
        open(URI.create(AboutService.WEBSITE));
    }

    @FXML
    private void onRepository() {
        open(URI.create(AboutService.REPOSITORY));
    }

    @FXML
    private void onIssues() {
        open(URI.create(AboutService.ISSUES));
    }

    @FXML
    private void onLicenses() {
        open(URI.create(AboutService.LICENSES));
    }

    @FXML
    private void onPaypal() {
        open(URI.create(AboutService.PAYPAL));
    }

    @FXML
    private void onDataDir() {
        open(info.dataDir().toUri());
    }

    @FXML
    private void onCopy() {
        ClipboardContent content = new ClipboardContent();
        content.putString(info.asText());
        Clipboard.getSystemClipboard().setContent(content);
        // Rückmeldung im Dialog selbst, die Statusleiste des Hauptfensters liegt dahinter
        copyButton.setText("Systemangaben kopiert");
    }

    @FXML
    private void onClose() {
        ((Stage) versionLabel.getScene().getWindow()).close();
    }

    private void open(URI uri) {
        BrowserOpener browser = opener.getIfAvailable();
        if (browser == null) {
            statusInfo.warn("Öffnen nicht möglich", uri.toString());
            return;
        }
        browser.open(uri);
    }
}
