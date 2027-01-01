package de.bankdesk.ui;

import de.bankdesk.service.AboutInfo;
import de.bankdesk.service.AboutService;
import de.bankdesk.service.AppSettings;
import de.bankdesk.service.update.InstallKind;
import de.bankdesk.service.update.ReleaseInfo;
import de.bankdesk.service.update.UpdateCheck;
import de.bankdesk.service.update.UpdateService;
import de.bankdesk.service.update.Version;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.net.URI;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Testdaten erfunden; kein Netz, kein Prozess: {@link UpdateService} ist ein Mock. */
@ExtendWith(ApplicationExtension.class)
class AboutDialogControllerTest {

    private static final AboutInfo INFO = new AboutInfo("1.2.3", false, "27 (Test)", "27.0.1", "Linux 7 (amd64)",
            Path.of("/tmp/erika/bankdesk"));
    private static final URI PAGE = URI.create("https://github.com/toherrmann/bankdesk/releases/tag/v1.3.0");
    private static final ReleaseInfo.Asset MSI = new ReleaseInfo.Asset("BankDesk-1.3.0-windows-x64.msi",
            URI.create("https://github.com/toherrmann/bankdesk/releases/download/v1.3.0/BankDesk-1.3.0-windows-x64.msi"), 1000);

    private final BrowserOpener browser = mock(BrowserOpener.class);
    private final UpdateService updates = mock(UpdateService.class);
    private final AppSettings settings = mock(AppSettings.class);
    private final BankTaskRunner runner = mock(BankTaskRunner.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final AtomicBoolean exited = new AtomicBoolean();
    private final AtomicBoolean restarted = new AtomicBoolean();
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        when(updates.installKind()).thenReturn(InstallKind.NONE);
        when(updates.lastCheck()).thenReturn(Optional.empty());
        when(settings.checkUpdatesOnStart()).thenReturn(true);
    }

    private void show(FxRobot robot) {
        AboutService service = mock(AboutService.class);
        when(service.info()).thenReturn(INFO);
        @SuppressWarnings("unchecked")
        ObjectProvider<BrowserOpener> opener = mock(ObjectProvider.class);
        when(opener.getIfAvailable()).thenReturn(browser);
        @SuppressWarnings("unchecked")
        ObjectProvider<Restarter> restarter = mock(ObjectProvider.class);
        when(restarter.getIfAvailable(any())).thenReturn(() -> restarted.set(true));
        AboutDialogController controller = new AboutDialogController(service, updates, settings, runner, dialogs, opener,
                mock(StatusInfo.class), restarter);
        controller.setExit(() -> exited.set(true));
        robot.interact(() -> FxTestSupport.show(stage, "/fxml/about-dialog.fxml", controller));
    }

    private static UpdateCheck update(InstallKind kind, Optional<ReleaseInfo.Asset> asset) {
        ReleaseInfo release = new ReleaseInfo(new Version(1, 3, 0), "v1.3.0", LocalDate.of(2027, 2, 1),
                "- Neue Funktion", PAGE, asset.map(List::of).orElse(List.of()));
        return new UpdateCheck(Optional.of(new Version(1, 2, 3)), release, kind, asset);
    }

    private static String text(FxRobot robot, String id) {
        return robot.lookup(id).queryLabeled().getText();
    }

    @Test
    void zeigtVersionUndSystemangaben(FxRobot robot) {
        show(robot);

        assertThat(text(robot, "#versionLabel")).isEqualTo("Version 1.2.3");
        assertThat(text(robot, "#modeLabel")).isEqualTo("Testbetrieb – Test-Bank");
        assertThat(text(robot, "#osLabel")).isEqualTo("Linux 7 (amd64)");
        assertThat(text(robot, "#dataDirLink")).isEqualTo(Path.of("/tmp/erika/bankdesk").toString());
        assertThat(text(robot, "#updateStatusLabel")).isEqualTo("Entwicklungsversion – Updates über git.");
        ImageView qr = robot.lookup("#qrImage").queryAs(ImageView.class);
        assertThat(qr.getImage()).isNotNull();
        assertThat(qr.getImage().isError()).isFalse();
    }

    @Test
    void paypalLinkOeffnetBrowser(FxRobot robot) {
        show(robot);
        robot.interact(() -> robot.lookup("#paypalLink").queryAs(Hyperlink.class).fire());

        verify(browser).open(URI.create("https://www.paypal.me/TorstenBankDesk"));
    }

    @Test
    void linksOeffnenProjektseiteUndDatenordner(FxRobot robot) {
        show(robot);
        robot.interact(() -> {
            robot.lookup("#websiteLink").queryAs(Hyperlink.class).fire();
            robot.lookup("#dataDirLink").queryAs(Hyperlink.class).fire();
        });

        verify(browser).open(URI.create(AboutService.WEBSITE));
        verify(browser).open(Path.of("/tmp/erika/bankdesk").toUri());
    }

    @Test
    void kopiertSystemangaben(FxRobot robot) {
        show(robot);
        Button copy = robot.lookup("#copyButton").queryAs(Button.class);
        robot.interact(copy::fire);

        robot.interact(() -> assertThat(Clipboard.getSystemClipboard().getString()).isEqualTo(INFO.asText()));
        assertThat(copy.getText()).isEqualTo("Systemangaben kopiert");
    }

    @Test
    void schliessen(FxRobot robot) {
        show(robot);
        robot.interact(() -> robot.lookup("#closeButton").queryAs(Button.class).fire());

        assertThat(stage.isShowing()).isFalse();
    }

    @Test
    void checkboxSpeichertEinstellung(FxRobot robot) {
        show(robot);
        CheckBox box = robot.lookup("#checkOnStartBox").queryAs(CheckBox.class);
        assertThat(box.isSelected()).isTrue();

        robot.interact(box::fire);

        verify(settings).setCheckUpdatesOnStart(false);
    }

    @Test
    void suchtAufKnopfdruck(FxRobot robot) throws Exception {
        ReleaseInfo release = new ReleaseInfo(new Version(1, 2, 3), "v1.2.3", null, "", PAGE, List.of());
        when(updates.check()).thenReturn(new UpdateCheck(Optional.of(new Version(1, 2, 3)), release, InstallKind.MSI,
                Optional.empty()));
        show(robot);

        robot.interact(() -> robot.lookup("#checkButton").queryButton().fire());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS,
                () -> text(robot, "#updateStatusLabel").startsWith("BankDesk ist aktuell"));

        assertThat(text(robot, "#updateStatusLabel")).isEqualTo("BankDesk ist aktuell (neueste Version 1.2.3).");
        assertThat(robot.lookup("#updatePane").query().isVisible()).isFalse();
    }

    @Test
    void zeigtVorhandenesUpdateMitAenderungen(FxRobot robot) {
        when(updates.lastCheck()).thenReturn(Optional.of(update(InstallKind.MSI, Optional.of(MSI))));
        show(robot);

        assertThat(text(robot, "#updateStatusLabel")).isEqualTo("Version 1.3.0 vom 01.02.2027 ist verfügbar (installiert: 1.2.3).");
        assertThat(robot.lookup("#notesArea").queryAs(TextArea.class).getText()).isEqualTo("- Neue Funktion");
        assertThat(text(robot, "#installButton")).isEqualTo("Update installieren");
        assertThat(robot.lookup("#updatePane").query().isVisible()).isTrue();
    }

    @Test
    void portabelOeffnetDieDownloadSeite(FxRobot robot) {
        when(updates.lastCheck()).thenReturn(Optional.of(update(InstallKind.PORTABLE, Optional.empty())));
        show(robot);
        assertThat(text(robot, "#installButton")).isEqualTo("Download-Seite öffnen");

        robot.interact(() -> robot.lookup("#installButton").queryButton().fire());

        verify(browser).open(PAGE);
    }

    @Test
    void installiertNachRueckfrageUndBeendet(FxRobot robot) throws Exception {
        UpdateCheck check = update(InstallKind.MSI, Optional.of(MSI));
        Path file = Path.of("/tmp/erika/updates/BankDesk-1.3.0-windows-x64.msi");
        List<String> command = List.of("msiexec", "/i", file.toString());
        when(updates.lastCheck()).thenReturn(Optional.of(check));
        when(dialogs.ask(any(), anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        when(updates.download(any(), any(), any())).thenReturn(file);
        when(updates.installCommand(file)).thenReturn(command);
        show(robot);

        robot.interact(() -> robot.lookup("#installButton").queryButton().fire());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, exited::get);

        verify(updates).startInstaller(command);
    }

    @Test
    void linuxInstalliertUndStartetNachRueckfrageNeu(FxRobot robot) throws Exception {
        Path file = Path.of("/tmp/erika/updates/BankDesk-1.3.0-linux-x64.rpm");
        List<String> command = List.of("pkexec", "dnf", "install", "-y", file.toString());
        when(updates.lastCheck()).thenReturn(Optional.of(update(InstallKind.RPM, Optional.of(MSI))));
        when(dialogs.ask(any(), anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        when(updates.download(any(), any(), any())).thenReturn(file);
        when(updates.installCommand(file)).thenReturn(command);
        when(updates.runInstaller(command)).thenReturn(0);
        show(robot);

        robot.interact(() -> robot.lookup("#installButton").queryButton().fire());
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, restarted::get);

        assertThat(exited).isFalse(); // beendet sich erst, wenn das neue BankDesk sein Fenster zeigt
    }

    @Test
    void ohneBestaetigungKeinDownload(FxRobot robot) throws Exception {
        when(updates.lastCheck()).thenReturn(Optional.of(update(InstallKind.MSI, Optional.of(MSI))));
        show(robot);

        robot.interact(() -> robot.lookup("#installButton").queryButton().fire());

        verify(updates, never()).download(any(), any(), any());
        assertThat(exited).isFalse();
    }

    @Test
    void waehrendEinesBankabrufsKeineInstallation(FxRobot robot) throws Exception {
        when(updates.lastCheck()).thenReturn(Optional.of(update(InstallKind.MSI, Optional.of(MSI))));
        when(runner.isRunning()).thenReturn(true);
        show(robot);

        robot.interact(() -> robot.lookup("#installButton").queryButton().fire());

        verify(dialogs, never()).ask(any(), anyString(), anyString(), anyString(), anyString(), anyString());
        verify(updates, never()).download(any(), any(), any());
        assertThat(text(robot, "#updateStatusLabel")).startsWith("Gerade läuft ein Bankabruf");
    }
}
