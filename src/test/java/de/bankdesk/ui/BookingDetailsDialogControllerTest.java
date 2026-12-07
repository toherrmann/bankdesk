package de.bankdesk.ui;

import de.bankdesk.domain.BookingSource;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingRow;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Testdaten sind erfunden. */
@ExtendWith(ApplicationExtension.class)
class BookingDetailsDialogControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", null, new BigDecimal("2246.50"), null, null, null, null);

    private BookingDetailsDialogController controller;

    @Start
    void start(Stage stage) {
        controller = FxTestSupport.show(stage, "/fxml/booking-details-dialog.fxml", new BookingDetailsDialogController());
    }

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
        assertThat(text(robot, "#ledgerAccountField")).isEqualTo("4210 – Miete");
        assertThat(text(robot, "#sourceField")).isEqualTo("Bankabruf");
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
        assertThat(robot.lookup("#purposeArea").queryAs(TextArea.class).getText()).isEqualTo("–");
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
    }
}
