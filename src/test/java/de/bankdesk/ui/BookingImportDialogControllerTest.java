package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingCsvField;
import de.bankdesk.service.BookingCsvReader.CsvTable;
import de.bankdesk.service.BookingImportService;
import de.bankdesk.service.BookingImportService.BookingImportResult;
import de.bankdesk.service.BookingImportService.ImportPreview;
import de.bankdesk.service.BookingImportService.ImportStatus;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Testdaten sind erfunden. */
@ExtendWith(ApplicationExtension.class)
class BookingImportDialogControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", null, null, null, null, null, null);

    private final BookingImportService service = mock(BookingImportService.class);
    private BookingImportDialogController controller;

    @Start
    void start(Stage stage) {
        controller = FxTestSupport.show(stage, "/fxml/booking-import-dialog.fxml",
                new BookingImportDialogController(service));
    }

    private static CsvTable table(String text) {
        return new CsvTable("export.csv", text);
    }

    private void init(FxRobot robot, CsvTable table) {
        robot.interact(() -> controller.init(GIRO, table));
    }

    private static Label label(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Label.class);
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<BookingImportDialogController.ColumnChoice> column(FxRobot robot, BookingCsvField field) {
        return robot.lookup("#column-" + field.name()).queryAs(ComboBox.class);
    }

    @Test
    void erkanntesFormatMitVorschauUndImport(FxRobot robot) {
        when(service.preview(eq(7L), anyList()))
                .thenReturn(new ImportPreview(List.of(ImportStatus.NEW, ImportStatus.DAY_EXISTS), 1, 1));
        when(service.importBookings(eq(7L), anyList())).thenReturn(new BookingImportResult(1, 1));
        init(robot, table("Buchungstag;Betrag;Verwendungszweck\n02.11.2026;-5,00;Kauf\n01.11.2026;12,00;Zins\n"));

        assertThat(label(robot, "#fileLabel").getText()).isEqualTo("export.csv");
        assertThat(label(robot, "#summaryLabel").getText()).startsWith("2 Umsätze: 1 neu, 1 übersprungen");
        assertThat(column(robot, BookingCsvField.PURPOSE).getValue().index()).isEqualTo(2);
        assertThat(column(robot, BookingCsvField.COUNTERPARTY).getValue().index()).isNull();
        assertThat(robot.lookup("#bookingPreviewTable").queryAs(TableView.class).getItems()).hasSize(2);
        robot.clickOn("#importButton");

        verify(service).importBookings(eq(7L), anyList());
        assertThat(controller.getResult()).contains(new BookingImportResult(1, 1));
    }

    @Test
    void geaenderteZuordnungLiestNeuEin(FxRobot robot) {
        when(service.preview(eq(7L), anyList())).thenReturn(new ImportPreview(List.of(ImportStatus.NEW), 1, 0));
        init(robot, table("Datum der Buchung;Wert\n02.11.2026;-5,00\n"));

        assertThat(robot.lookup("#errorList").queryAs(ListView.class).getItems())
                .contains("Bitte eine Spalte für „Buchungstag“ zuordnen.");
        assertThat(robot.lookup("#importButton").queryAs(Button.class).isDisabled()).isTrue();

        robot.interact(() -> {
            column(robot, BookingCsvField.BOOKING_DATE).getSelectionModel().select(1);
            column(robot, BookingCsvField.AMOUNT).getSelectionModel().select(2);
        });

        assertThat(robot.lookup("#errorBox").query().isVisible()).isFalse();
        assertThat(label(robot, "#summaryLabel").getText()).startsWith("1 Umsatz: 1 neu");
        assertThat(robot.lookup("#importButton").queryAs(Button.class).isDisabled()).isFalse();
        @SuppressWarnings("unchecked")
        TableView<BookingImportDialogController.PreviewRow> preview = robot.lookup("#bookingPreviewTable").queryAs(TableView.class);
        assertThat(preview.getItems().getFirst().booking().amount()).isEqualByComparingTo(new BigDecimal("-5.00"));
    }

    @Test
    void fehlerSperrenDenImport(FxRobot robot) {
        init(robot, table("Buchungstag;Betrag\n02.11.2026;abc\n"));

        assertThat(robot.lookup("#errorList").queryAs(ListView.class).getItems())
                .containsExactly("Zeile 2: Der Betrag „abc“ ist ungültig.");
        assertThat(label(robot, "#summaryLabel").getText()).isEqualTo("1 Fehler");
        assertThat(robot.lookup("#importButton").queryAs(Button.class).isDisabled()).isTrue();
        assertThat(robot.lookup("#bookingPreviewTable").query().isManaged()).isFalse();
        verify(service, never()).preview(anyLong(), anyList());
    }

    @Test
    void ohneNeueUmsaetzeIstImportGesperrtUndAbbrechenOhneErgebnis(FxRobot robot) {
        when(service.preview(eq(7L), anyList())).thenReturn(new ImportPreview(List.of(ImportStatus.NOT_YET), 0, 1));
        init(robot, table("Buchungstag;Betrag\n26.11.2026;-5,00\n"));

        assertThat(robot.lookup("#importButton").queryAs(Button.class).isDisabled()).isTrue();
        robot.clickOn("Abbrechen");

        assertThat(controller.getResult()).isEmpty();
        verify(service, never()).importBookings(anyLong(), anyList());
    }
}
