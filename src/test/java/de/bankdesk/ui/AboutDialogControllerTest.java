package de.bankdesk.ui;

import de.bankdesk.service.AboutInfo;
import de.bankdesk.service.AboutService;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.net.URI;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class AboutDialogControllerTest {

    private static final AboutInfo INFO = new AboutInfo("1.2.3", false, "27 (Test)", "27.0.1", "Linux 7 (amd64)",
            Path.of("/tmp/erika/bankdesk"));

    private final BrowserOpener browser = mock(BrowserOpener.class);
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        AboutService service = mock(AboutService.class);
        when(service.info()).thenReturn(INFO);
        @SuppressWarnings("unchecked")
        ObjectProvider<BrowserOpener> opener = mock(ObjectProvider.class);
        when(opener.getIfAvailable()).thenReturn(browser);
        FxTestSupport.show(stage, "/fxml/about-dialog.fxml",
                new AboutDialogController(service, opener, mock(StatusInfo.class)));
    }

    @Test
    void zeigtVersionUndSystemangaben(FxRobot robot) {
        assertThat(robot.lookup("#versionLabel").queryAs(Label.class).getText()).isEqualTo("Version 1.2.3");
        assertThat(robot.lookup("#modeLabel").queryAs(Label.class).getText()).isEqualTo("Testbetrieb – Test-Bank");
        assertThat(robot.lookup("#osLabel").queryAs(Label.class).getText()).isEqualTo("Linux 7 (amd64)");
        assertThat(robot.lookup("#dataDirLink").queryAs(Hyperlink.class).getText())
                .isEqualTo(Path.of("/tmp/erika/bankdesk").toString());
        ImageView qr = robot.lookup("#qrImage").queryAs(ImageView.class);
        assertThat(qr.getImage()).isNotNull();
        assertThat(qr.getImage().isError()).isFalse();
    }

    @Test
    void paypalLinkOeffnetBrowser(FxRobot robot) {
        robot.interact(() -> robot.lookup("#paypalLink").queryAs(Hyperlink.class).fire());

        verify(browser).open(URI.create("https://www.paypal.me/TorstenBankDesk"));
    }

    @Test
    void linksOeffnenProjektseiteUndDatenordner(FxRobot robot) {
        robot.interact(() -> {
            robot.lookup("#websiteLink").queryAs(Hyperlink.class).fire();
            robot.lookup("#dataDirLink").queryAs(Hyperlink.class).fire();
        });

        verify(browser).open(URI.create(AboutService.WEBSITE));
        verify(browser).open(Path.of("/tmp/erika/bankdesk").toUri());
    }

    @Test
    void kopiertSystemangaben(FxRobot robot) {
        Button copy = robot.lookup("#copyButton").queryAs(Button.class);
        robot.interact(copy::fire);

        robot.interact(() -> assertThat(Clipboard.getSystemClipboard().getString()).isEqualTo(INFO.asText()));
        assertThat(copy.getText()).isEqualTo("Systemangaben kopiert");
    }

    @Test
    void schliessen(FxRobot robot) {
        robot.interact(() -> robot.lookup("#closeButton").queryAs(Button.class).fire());

        assertThat(stage.isShowing()).isFalse();
    }
}
