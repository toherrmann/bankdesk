package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingFilter;
import de.bankdesk.service.BookingFilter.Direction;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerAccountSuggestion;
import de.bankdesk.service.datev.DatevExportDefaults;
import de.bankdesk.service.datev.DatevExportForm;
import de.bankdesk.service.datev.DatevExportPreview;
import de.bankdesk.service.datev.DatevExportResult;
import de.bankdesk.service.datev.DatevExportService;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class DatevExportDialogControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Konto",
            "DE40123456780000123456", null, "EUR", "Erika Mustermann", BigDecimal.ONE, null, null, 5L, "SKR04");
    private static final Path FILE = Path.of(System.getProperty("java.io.tmpdir"), "bankdesk-test-fehlt",
            "EXTF_Buchungsstapel.csv");
    private static final BookingFilter FILTER = BookingFilter.NONE.withText("Miete")
            .withDirection(Direction.OUTGOING);

    private final DatevExportService service = mock(DatevExportService.class);
    private final LedgerAccountService ledgerAccounts = mock(LedgerAccountService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private DatevExportDialogController controller;

    @Start
    void start(Stage stage) throws Exception {
        when(service.defaults(7L, FILTER)).thenReturn(new DatevExportDefaults("Girokonto", 5L, "1234567", "42",
                "1800", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), FILE));
        when(ledgerAccounts.ledgerAccountName(5L, "1800")).thenReturn(Optional.of("Bank"));
        when(service.prepare(any())).thenAnswer(call -> {
            DatevExportForm form = call.getArgument(0);
            return "1800".equals(form.bankLedgerAccount())
                    ? new DatevExportPreview(2, new BigDecimal("2500.00"), new BigDecimal("-950.00"), List.of())
                    : new DatevExportPreview(2, new BigDecimal("2500.00"), new BigDecimal("-950.00"),
                            List.of("Das Sachkonto des Bankkontos muss aus 4 bis 8 Ziffern bestehen."));
        });
        controller = FxTestSupport.show(stage, "/fxml/datev-export-dialog.fxml",
                new DatevExportDialogController(service, ledgerAccounts, dialogs));
        controller.init(GIRO, FILTER);
    }

    private static String text(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(TextField.class).getText();
    }

    private static Label label(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Label.class);
    }

    @Test
    void vorbelegungAusDemKontoUndFilterHinweis(FxRobot robot) {
        assertThat(text(robot, "#consultantField")).isEqualTo("1234567");
        assertThat(text(robot, "#clientField")).isEqualTo("42");
        assertThat(text(robot, "#ledgerField")).isEqualTo("1800");
        assertThat(label(robot, "#ledgerLabel").getText()).isEqualTo("Sachkonto des Bankkontos: Bank");
        assertThat(text(robot, "#fileField")).endsWith("EXTF_Buchungsstapel.csv");
        assertThat(label(robot, "#filterLabel").getText())
                .isEqualTo("Es gilt der Umsatzfilter: Text „Miete“, nur Ausgänge.");
        assertThat(label(robot, "#summaryLabel").getText())
                .isEqualTo("2 Umsätze · Eingänge 2.500,00 € · Ausgänge -950,00 €");
        assertThat(robot.lookup("#exportButton").queryButton().isDisabled()).isFalse();
    }

    @Test
    void fehlerSperrenDenExport(FxRobot robot) {
        robot.interact(() -> robot.lookup("#ledgerField").queryAs(TextField.class).setText("18"));

        assertThat(robot.lookup("#exportButton").queryButton().isDisabled()).isTrue();
        assertThat(label(robot, "#errorLabel").isVisible()).isTrue();
        assertThat(label(robot, "#errorLabel").getText()).contains("4 bis 8 Ziffern");
        assertThat(label(robot, "#ledgerLabel").getText()).isEqualTo("Sachkonto des Bankkontos");
    }

    @Test
    void exportiertMitDenEingaben(FxRobot robot) {
        when(service.export(any())).thenReturn(new DatevExportResult(2, FILE));

        robot.interact(() -> robot.lookup("#exportButton").queryAs(Button.class).fire());

        ArgumentCaptor<DatevExportForm> form = ArgumentCaptor.forClass(DatevExportForm.class);
        verify(service).export(form.capture());
        assertThat(form.getValue().filter()).isEqualTo(FILTER);
        assertThat(form.getValue().from()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(form.getValue().file()).isEqualTo(FILE);
        assertThat(controller.getResult()).contains(new DatevExportResult(2, FILE));
        verify(dialogs, never()).confirm(any(), any(), any(), any());
    }

    @Test
    void ohneFilterKeinHinweis() {
        assertThat(DatevExportDialogController.describe(BookingFilter.NONE)).isEmpty();
        assertThat(DatevExportDialogController.describe(BookingFilter.NONE.withMinAmount(new BigDecimal("10"))
                .withMaxAmount(new BigDecimal("100")))).isEqualTo("Betrag 10,00 € bis 100,00 €");
    }

    @Test
    void vorhandeneDateiNurNachRueckfrage(FxRobot robot, @org.junit.jupiter.api.io.TempDir Path dir)
            throws Exception {
        Path existing = java.nio.file.Files.writeString(dir.resolve("EXTF_Buchungsstapel.csv"), "alt");
        when(dialogs.confirm(any(), eq("DATEV-Export"), any(), any())).thenReturn(false);
        robot.interact(() -> robot.lookup("#fileField").queryAs(TextField.class).setText(existing.toString()));

        robot.interact(() -> robot.lookup("#exportButton").queryAs(Button.class).fire());

        verify(service, never()).export(any());
        assertThat(controller.getResult()).isEmpty();
    }

    @Test
    void sachkontoDesBankkontosPerBezeichnung(FxRobot robot) {
        when(ledgerAccounts.search(5L, "Bank")).thenReturn(List.of(new LedgerAccountSuggestion("1800", "Bank", null)));
        TextField ledger = robot.lookup("#ledgerField").queryAs(TextField.class);
        robot.interact(ledger::requestFocus);

        robot.interact(() -> ledger.setText("Bank"));
        assertThat(LedgerAccountSuggest.isShowing(ledger)).isTrue();
        FxTestSupport.key(robot, ledger, KeyCode.ENTER);

        assertThat(ledger.getText()).isEqualTo("1800");
        assertThat(label(robot, "#ledgerLabel").getText()).isEqualTo("Sachkonto des Bankkontos: Bank");
    }
}
