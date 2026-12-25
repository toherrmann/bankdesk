package de.bankdesk.ui;

import de.bankdesk.domain.Psd2PsuType;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BankDirectory;
import de.bankdesk.service.BankDirectoryEntry;
import de.speedbanking.iban.IbanRegistry;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class EditDialogControllerTest {

    private static final BankDirectoryEntry TESTBANK = new BankDirectoryEntry("12345678", "Testbank", "Teststadt",
            "TESTDEFFXXX", "https://fints.testbank.invalid/fints");
    private static final BankDirectoryEntry ANDERE_BANK = new BankDirectoryEntry("23456789", "Andere Bank", null,
            null, "https://fints.andere.invalid");
    private static final BankDirectoryEntry OHNE_URL = new BankDirectoryEntry("34567890", "Bank ohne FinTS", "Ort",
            null, null);

    private final BankAccessService service = mock(BankAccessService.class);
    private final BankDirectory directory = mock(BankDirectory.class);
    private EditDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        Map<String, BankDirectoryEntry> banks = Map.of(TESTBANK.bankCode(), TESTBANK, ANDERE_BANK.bankCode(), ANDERE_BANK, OHNE_URL.bankCode(), OHNE_URL);
        when(directory.findByBankCode(any())).thenAnswer(call -> {
            String text = call.getArgument(0);
            return Optional.ofNullable(text == null ? null : banks.get(text.replaceAll("\\s", "")));
        });
        controller = FxTestSupport.show(stage, "/fxml/edit-dialog.fxml", new EditDialogController(service, directory, new BankTaskRunner()));
        controller.init(null);
    }

    private static String text(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(TextField.class).getText();
    }

    private static Label hint(FxRobot robot) {
        return robot.lookup("#bankHint").queryAs(Label.class);
    }

    @Test
    void schlaegtUrlUndNamenZurBlzVor(FxRobot robot) {
        robot.clickOn("#bankCodeField").write("12345678");

        assertThat(text(robot, "#fintsUrlField")).isEqualTo("https://fints.testbank.invalid/fints");
        assertThat(text(robot, "#nameField")).isEqualTo("Testbank");
        assertThat(hint(robot).isVisible()).isTrue();
        assertThat(hint(robot).getText()).isEqualTo("Testbank, Teststadt · BIC TESTDEFFXXX");
    }

    @Test
    void ueberschreibtEigeneEingabenNicht(FxRobot robot) {
        robot.clickOn("#nameField").write("Mein Girokonto");
        robot.clickOn("#fintsUrlField").write("https://eigene.invalid");
        robot.clickOn("#bankCodeField").write("12345678");

        assertThat(text(robot, "#nameField")).isEqualTo("Mein Girokonto");
        assertThat(text(robot, "#fintsUrlField")).isEqualTo("https://eigene.invalid");
        assertThat(hint(robot).getText()).contains("Laut Bankliste: https://fints.testbank.invalid/fints");
    }

    @Test
    void ersetztVorschlagBeiAndererBlz(FxRobot robot) {
        robot.clickOn("#bankCodeField").write("12345678");
        robot.interact(() -> robot.lookup("#bankCodeField").queryAs(TextField.class).setText("23456789"));

        assertThat(text(robot, "#fintsUrlField")).isEqualTo("https://fints.andere.invalid");
        assertThat(text(robot, "#nameField")).isEqualTo("Andere Bank");
    }

    @Test
    void uebernimmtBlzAusIban(FxRobot robot) {
        String iban = IbanRegistry.DE.builder().bankCode("12345678").accountNumber("1234567890").build().toString();

        robot.interact(() -> robot.lookup("#bankCodeField").queryAs(TextField.class).setText(iban));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(text(robot, "#bankCodeField")).isEqualTo("123 456 78");
        assertThat(text(robot, "#fintsUrlField")).isEqualTo("https://fints.testbank.invalid/fints");
    }

    @Test
    void meldetBankOhneUrlUndUnbekannteBlz(FxRobot robot) {
        robot.clickOn("#bankCodeField").write("34567890");

        assertThat(text(robot, "#fintsUrlField")).isEmpty();
        assertThat(hint(robot).getText()).contains("keine FinTS-URL bekannt");

        robot.interact(() -> robot.lookup("#bankCodeField").queryAs(TextField.class).setText("99999999"));
        assertThat(hint(robot).getText()).isEqualTo("BLZ nicht in der Bankliste.");
    }

    @Test
    void zeigtFehlerDesServicesUndBleibtOffen(FxRobot robot) {
        when(service.validate(any(), any())).thenReturn(List.of("Bitte einen Namen eingeben."));

        robot.clickOn("#saveButton");

        Label error = robot.lookup("#errorLabel").queryAs(Label.class);
        assertThat(error.isVisible()).isTrue();
        assertThat(error.getText()).isEqualTo("Bitte einen Namen eingeben.");
        assertThat(controller.getResult()).isEmpty();
        assertThat(stage.isShowing()).isTrue();
    }

    @Test
    void liefertEingabenAlsFormular(FxRobot robot) {
        when(service.validate(any(), any())).thenReturn(List.of());

        robot.clickOn("#nameField").write("Testbank");
        robot.clickOn("#bankCodeField").write("11223344"); // nicht in der Bankliste, kein Vorschlag
        robot.clickOn("#userIdField").write("kunde");
        robot.clickOn("#fintsUrlField").write("https://fints.example.invalid");
        robot.clickOn("#saveButton");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(controller.getResult()).contains(
                new BankAccessForm("Testbank", "11223344", "kunde", "https://fints.example.invalid"));
        assertThat(stage.isShowing()).isFalse();
    }

    @Test
    void psd2ZeigtEigeneFelderUndLiefertPsd2Formular(FxRobot robot) {
        when(service.validate(any(), any())).thenReturn(List.of());

        robot.clickOn("#psd2Radio");
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(robot.lookup("#psd2Box").query().isVisible()).isTrue();
        assertThat(robot.lookup("#fintsBox").query().isVisible()).isFalse();
        assertThat(text(robot, "#redirectUrlField")).isEqualTo(BankAccessForm.DEFAULT_REDIRECT_URL);

        robot.clickOn("#nameField").write("ING Geschäft");
        robot.clickOn("#applicationIdField").write("app-123");
        robot.interact(() -> robot.lookup("#aspspBox").queryAs(javafx.scene.control.ComboBox.class)
                .getEditor().setText("ING"));
        // Das Testfenster wächst nicht mit; der Knopf liegt unterhalb des sichtbaren Bereichs.
        robot.interact(() -> robot.lookup("#saveButton").queryButton().fire());
        WaitForAsyncUtils.waitForFxEvents();

        BankAccessForm form = controller.getResult().orElseThrow();
        assertThat(form.isPsd2()).isTrue();
        assertThat(form.name()).isEqualTo("ING Geschäft");
        assertThat(form.applicationId()).isEqualTo("app-123");
        assertThat(form.aspspName()).isEqualTo("ING");
        // Vorgaben für neue Zugänge: Deutschland, Privatkonto
        assertThat(form.aspspCountry()).isEqualTo("DE");
        assertThat(form.psuType()).isEqualTo(Psd2PsuType.PERSONAL);
        assertThat(form.redirectUrl()).isEqualTo(BankAccessForm.DEFAULT_REDIRECT_URL);
        assertThat(form.privateKeyPem()).isNull();
        assertThat(form.toString()).doesNotContain("app-123");
    }

    @Test
    void bestehenderPsd2ZugangOhneWahlDerZugangsart(FxRobot robot) {
        de.bankdesk.domain.BankAccess access = new de.bankdesk.domain.BankAccess();
        access.setId(5L);
        access.setName("ING Geschäft");
        access.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        access.setPsd2ApplicationId("app-123");
        access.setPsd2AspspName("ING");
        access.setPsd2RedirectUrl("https://localhost:9999/cb");

        robot.interact(() -> controller.init(access));

        assertThat(robot.lookup("#typeBox").query().isVisible()).isFalse();
        assertThat(robot.lookup("#psd2Box").query().isVisible()).isTrue();
        assertThat(text(robot, "#applicationIdField")).isEqualTo("app-123");
        assertThat(text(robot, "#redirectUrlField")).isEqualTo("https://localhost:9999/cb");
        assertThat(robot.lookup("#keyStatus").queryAs(Label.class).getText()).contains("Schlüsselbund");
        // Zugänge von vor der Auswahl: Deutschland, Geschäftskonto
        assertThat(country(robot).getValue().code()).isEqualTo("DE");
        assertThat(psuType(robot).getValue()).isEqualTo(Psd2PsuType.BUSINESS);
    }

    @Test
    void bestehenderZugangZeigtLandUndKontoart(FxRobot robot) {
        robot.interact(() -> controller.init(psd2Access("AT", Psd2PsuType.PERSONAL)));

        assertThat(country(robot).getValue().toString()).isEqualTo("Österreich (AT)");
        assertThat(psuType(robot).getValue()).isEqualTo(Psd2PsuType.PERSONAL);
    }

    @Test
    void bankenlisteDesLandesBelegtKontoartVorUndLandwechselLeertSie(FxRobot robot) {
        when(service.psd2Banks("app-123", null, "AT")).thenReturn(List.of(
                new BankAccessService.Psd2Bank("PayPal", Set.of(Psd2PsuType.PERSONAL)),
                new BankAccessService.Psd2Bank("Testbank", Set.of(Psd2PsuType.PERSONAL, Psd2PsuType.BUSINESS))));
        robot.interact(() -> controller.init(psd2Access("AT", Psd2PsuType.BUSINESS)));

        robot.interact(() -> robot.lookup("#loadBanksButton").queryButton().fire());
        await(() -> !aspsps(robot).getItems().isEmpty());
        robot.interact(() -> aspsps(robot).hide());
        assertThat(aspsps(robot).getItems()).containsExactly("PayPal", "Testbank");

        // Die eingetragene Bank (PayPal) bietet nur Privatkonten an: gleich vorbelegt.
        assertThat(psuType(robot).getValue()).isEqualTo(Psd2PsuType.PERSONAL);
        // Bietet eine Bank beides an, bleibt die Wahl.
        robot.interact(() -> psuType(robot).setValue(Psd2PsuType.BUSINESS));
        robot.interact(() -> aspsps(robot).setValue("Testbank"));
        assertThat(psuType(robot).getValue()).isEqualTo(Psd2PsuType.BUSINESS);
        robot.interact(() -> aspsps(robot).setValue("PayPal"));
        assertThat(psuType(robot).getValue()).isEqualTo(Psd2PsuType.PERSONAL);

        robot.interact(() -> country(robot).setValue(Psd2Country.of("DE")));
        assertThat(aspsps(robot).getItems()).isEmpty();
    }

    private static de.bankdesk.domain.BankAccess psd2Access(String country, Psd2PsuType psuType) {
        de.bankdesk.domain.BankAccess access = new de.bankdesk.domain.BankAccess();
        access.setId(6L);
        access.setName("PayPal");
        access.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        access.setPsd2ApplicationId("app-123");
        access.setPsd2AspspName("PayPal");
        access.setPsd2AspspCountry(country);
        access.setPsd2PsuType(psuType);
        access.setPsd2RedirectUrl(BankAccessForm.DEFAULT_REDIRECT_URL);
        return access;
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Psd2Country> country(FxRobot robot) {
        return robot.lookup("#countryBox").queryAs(ComboBox.class);
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Psd2PsuType> psuType(FxRobot robot) {
        return robot.lookup("#psuTypeBox").queryAs(ComboBox.class);
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<String> aspsps(FxRobot robot) {
        return robot.lookup("#aspspBox").queryAs(ComboBox.class);
    }

    private static void await(java.util.function.BooleanSupplier condition) {
        try {
            WaitForAsyncUtils.waitFor(5, java.util.concurrent.TimeUnit.SECONDS, condition::getAsBoolean);
        } catch (java.util.concurrent.TimeoutException e) {
            throw new AssertionError("Bedingung nicht erfüllt", e);
        }
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void amazonZugangNurMitNamen(FxRobot robot) {
        robot.clickOn("#amazonRadio");

        assertThat(robot.lookup("#fintsBox").query().isVisible()).isFalse();
        assertThat(robot.lookup("#psd2Box").query().isVisible()).isFalse();
        assertThat(robot.lookup("#amazonHint").query().isVisible()).isTrue();

        robot.clickOn("#nameField").write("Amazon");
        robot.clickOn("#saveButton");

        assertThat(controller.getResult()).contains(BankAccessForm.amazon("Amazon"));
    }
}
