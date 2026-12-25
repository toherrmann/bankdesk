package de.bankdesk.ui;

import de.bankdesk.domain.BookingSource;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.AmazonOrderQueryService;
import de.bankdesk.service.BookingEditService;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.ValidationException;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import de.bankdesk.service.filter.SepaPurpose;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Testdaten sind erfunden. */
@ExtendWith(ApplicationExtension.class)
class BookingDetailsDialogControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", null, new BigDecimal("2246.50"), null, null, null, null);

    private final BookingEditService editService = mock(BookingEditService.class);
    private final LedgerAccountService ledgerAccounts = mock(LedgerAccountService.class);
    private final AmazonOrderQueryService amazonOrders = mock(AmazonOrderQueryService.class);
    private BookingDetailsDialogController controller;

    @Start
    void start(Stage stage) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        when(ledgerAccounts.ledgerAccountName(1L, "4210")).thenReturn(Optional.of("Miete"));
        controller = FxTestSupport.show(stage, "/fxml/booking-details-dialog.fxml",
                new BookingDetailsDialogController(editService, ledgerAccounts, amazonOrders));
    }

    private static final AccountView GIRO_SKR03 = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", null, new BigDecimal("2246.50"), null, null, 1L, "SKR03", null);

    private String text(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(TextField.class).getText();
    }

    @Test
    void zeigtAlleDatenDesUmsatzes(FxRobot robot) {
        BookingRow row = new BookingRow(2L, LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 4),
                new BigDecimal("-950.00"), "EUR", "Hausverwaltung Schmidt", "DE89370400440532013000",
                "Miete 12/2026\nWohnung 3. OG", "Wohnen", "REF-4711", "4210", "Miete", BookingSource.BANK);

        robot.interact(() -> controller.init(GIRO, row));

        assertThat(robot.lookup("#accountLabel").queryAs(Label.class).getText())
                .isEqualTo("Girokonto · DE40 1234 5678 0000 1234 56");
        Label amount = robot.lookup("#amountLabel").queryAs(Label.class);
        assertThat(amount.getText()).isEqualTo("-950,00 €");
        assertThat(amount.getStyleClass()).contains("negative");
        assertThat(text(robot, "#bookingDateField")).isEqualTo("03.12.2026");
        assertThat(text(robot, "#valueDateField")).isEqualTo("04.12.2026");
        assertThat(text(robot, "#counterpartyField")).isEqualTo("Hausverwaltung Schmidt");
        assertThat(text(robot, "#counterpartyIbanField")).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(robot.lookup("#purposeArea").queryAs(TextArea.class).getText())
                .isEqualTo("Miete 12/2026\nWohnung 3. OG");
        assertThat(text(robot, "#categoryField")).isEqualTo("Wohnen");
        assertThat(text(robot, "#bankReferenceField")).isEqualTo("REF-4711");
        assertThat(text(robot, "#ledgerAccountField")).isEqualTo("4210");
        assertThat(text(robot, "#sourceField")).isEqualTo("Bankabruf");
    }

    @Test
    void amazonBestellungMitArtikelnNurWennBekannt(FxRobot robot) {
        BookingRow debit = new BookingRow(8L, LocalDate.of(2026, 11, 3), null, new BigDecimal("-41.98"), "EUR",
                "AMAZON PAYMENTS EUROPE S.C.A.", null, "302-1234567-1234567 AMZN Mktp DE", null, null, null, null,
                BookingSource.BANK);
        when(amazonOrders.ordersFor(8L)).thenReturn(List.of(new AmazonOrderQueryService.AmazonOrderView(
                "302-1234567-1234567", LocalDate.of(2026, 11, 2), new BigDecimal("41.98"), "EUR",
                List.of("2× USB-C-Ladekabel", "Bürolampe LED"))));

        robot.interact(() -> controller.init(GIRO, debit));

        assertThat(robot.lookup("#amazonOrderArea").queryAs(TextArea.class).getText()).isEqualTo(
                "Bestellnr. 302-1234567-1234567 vom 02.11.2026 · 41,98 €\n  2× USB-C-Ladekabel\n  Bürolampe LED");

        BookingRow rent = new BookingRow(9L, LocalDate.of(2026, 12, 3), null, new BigDecimal("-950.00"), "EUR",
                "Hausverwaltung Schmidt", null, "Miete", null, null, null, null, BookingSource.BANK);
        robot.interact(() -> controller.init(GIRO, rent));
        assertThat(robot.lookup("#amazonOrderArea").tryQuery()).isEmpty();
    }

    @Test
    void emailDerGegenparteiNurWennGeliefert(FxRobot robot) {
        BookingRow plain = new BookingRow(2L, LocalDate.of(2026, 12, 3), null, new BigDecimal("-950.00"), "EUR",
                "Hausverwaltung Schmidt", null, "Miete", null, null, null, null, BookingSource.BANK);
        robot.interact(() -> controller.init(GIRO, plain));
        assertThat(robot.lookup("#counterpartyEmailField").queryAs(TextField.class).isVisible()).isFalse();

        BookingRow shop = new BookingRow(5L, LocalDate.of(2026, 12, 10), null, new BigDecimal("-9.99"), "USD",
                "示例商店", null, null, null, null, null, null, BookingSource.BANK, false, null, null,
                "billing@musterdienst.example");
        robot.interact(() -> controller.init(GIRO, shop));
        assertThat(robot.lookup("#counterpartyEmailField").queryAs(TextField.class).isVisible()).isTrue();
        assertThat(text(robot, "#counterpartyEmailField")).isEqualTo("billing@musterdienst.example");
    }

    @Test
    void fehlendeWerteAlsStrich(FxRobot robot) {
        BookingRow row = new BookingRow(3L, LocalDate.of(2026, 12, 1), null, new BigDecimal("3200.00"), "EUR",
                null, null, " ", null, null, "9999", null, BookingSource.IMPORT);

        robot.interact(() -> controller.init(null, row));

        assertThat(robot.lookup("#amountLabel").queryAs(Label.class).getStyleClass()).contains("positive");
        assertThat(text(robot, "#valueDateField")).isEqualTo("–");
        assertThat(text(robot, "#counterpartyField")).isEqualTo("–");
        assertThat(text(robot, "#counterpartyIbanField")).isEqualTo("–");
        assertThat(robot.lookup("#purposeArea").queryAs(TextArea.class).getText()).isBlank();
        assertThat(text(robot, "#bankReferenceField")).isEqualTo("–");
        assertThat(text(robot, "#ledgerAccountField")).isEqualTo("9999");
        assertThat(text(robot, "#sourceField")).isEqualTo("CSV-Import");
    }

    @Test
    void vormerkungAlsQuelle(FxRobot robot) {
        BookingRow row = new BookingRow(0, LocalDate.of(2026, 12, 7), null, new BigDecimal("-12.80"), "EUR",
                "Bäckerei Korn", null, "Kartenzahlung", null, null, null, null, BookingSource.BANK, true);

        robot.interact(() -> controller.init(null, row));

        assertThat(text(robot, "#sourceField")).isEqualTo("Bankabruf, vorgemerkt (nicht gespeichert)");
        assertThat(robot.lookup("#purposeArea").queryAs(TextArea.class).isEditable()).isFalse();
        assertThat(robot.lookup("#ledgerAccountField").queryAs(TextField.class).isEditable()).isFalse();
        assertThat(robot.lookup("#saveButton").queryAs(Button.class).isVisible()).isFalse();
        assertThat(robot.lookup("#closeButton").queryAs(Button.class).getText()).isEqualTo("Schließen");
    }

    @Test
    void zweckUndSachkontoBearbeitenUndSpeichern(FxRobot robot) {
        BookingRow row = new BookingRow(2L, LocalDate.of(2026, 12, 3), null, new BigDecimal("-950.00"), "EUR",
                "Hausverwaltung Schmidt", null, "Miete 12/2026", null, null, null, null, BookingSource.BANK);
        BookingRow updated = new BookingRow(2L, LocalDate.of(2026, 12, 3), null, new BigDecimal("-950.00"), "EUR",
                "Hausverwaltung Schmidt", null, "Miete 12/2026", null, null, "4210", "Miete", BookingSource.BANK);
        when(editService.update(2L, "Miete Dezember", "4210")).thenReturn(updated);
        robot.interact(() -> controller.init(GIRO_SKR03, row));
        assertThat(robot.lookup("#closeButton").queryAs(Button.class).getText()).isEqualTo("Abbrechen");

        robot.interact(() -> {
            robot.lookup("#purposeArea").queryAs(TextArea.class).setText("Miete Dezember");
            robot.lookup("#ledgerAccountField").queryAs(TextField.class).setText("4210");
        });
        assertThat(robot.lookup("#ledgerNameLabel").queryAs(Label.class).getText()).isEqualTo("Miete");
        robot.clickOn("#saveButton");

        verify(editService).update(2L, "Miete Dezember", "4210");
        assertThat(controller.getResult()).contains(updated);
    }

    @Test
    void ungueltigesSachkontoZeigtFehlerUndBleibtOffen(FxRobot robot) {
        BookingRow row = new BookingRow(2L, LocalDate.of(2026, 12, 3), null, new BigDecimal("-950.00"), "EUR",
                "X", null, "Miete", null, null, null, null, BookingSource.BANK);
        when(editService.update(eq(2L), any(), eq("42x"))).thenThrow(
                new ValidationException(List.of("Ungültige Kontonummer „42x“.")));
        robot.interact(() -> controller.init(GIRO_SKR03, row));

        robot.interact(() -> robot.lookup("#ledgerAccountField").queryAs(TextField.class).setText("42x"));
        robot.clickOn("#saveButton");

        Label error = robot.lookup("#errorLabel").queryAs(Label.class);
        assertThat(error.isVisible()).isTrue();
        assertThat(error.getText()).contains("42x");
        assertThat(controller.getResult()).isEmpty();
    }

    @Test
    void aufbereiteterZweckMitSepaAngabenUndOriginaltext(FxRobot robot) {
        BookingRow row = new BookingRow(4L, LocalDate.of(2026, 12, 2), null, new BigDecimal("-29.90"), "EUR",
                "Stadtwerke", null, "EREF+NOTPROVIDED MREF+M-1 CRED+DE98ZZZ09999999999 SVWZ+Strom 12/2026", null, null,
                null, null, BookingSource.BANK, false,
                new SepaPurpose("Strom 12/2026", null, null, "M-1", "DE98ZZZ09999999999", null, null));

        robot.interact(() -> controller.init(null, row));

        assertThat(robot.lookup("#purposeArea").queryAs(TextArea.class).getText()).isEqualTo("Strom 12/2026");
        GridPane sepa = robot.lookup("#sepaGrid").queryAs(GridPane.class);
        assertThat(sepa.isVisible()).isTrue();
        assertThat(sepa.getChildren()).filteredOn(Label.class::isInstance).extracting(n -> ((Label) n).getText())
                .containsExactly("Mandatsreferenz", "Gläubiger-ID", "Originaltext");
        assertThat(robot.lookup("#originalPurposeArea").queryAs(TextArea.class).getText())
                .startsWith("EREF+NOTPROVIDED");
    }

    @Test
    void ohneAufbereitungKeineSepaZeilen(FxRobot robot) {
        BookingRow row = new BookingRow(5L, LocalDate.of(2026, 12, 2), null, new BigDecimal("-1.00"), "EUR",
                null, null, "Kaffee", null, null, null, null, BookingSource.BANK);

        robot.interact(() -> controller.init(null, row));

        assertThat(robot.lookup("#sepaGrid").queryAs(GridPane.class).isManaged()).isFalse();
    }
}
