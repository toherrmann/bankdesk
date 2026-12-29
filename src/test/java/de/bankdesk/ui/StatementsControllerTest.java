package de.bankdesk.ui;

import de.bankdesk.bank.BankJobs;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.StatementRow;
import de.bankdesk.service.StatementService;
import de.bankdesk.service.StatementsView;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Erfundene Kontoauszüge; Öffnen über einen Mock von {@link BrowserOpener}. */
@ExtendWith(ApplicationExtension.class)
class StatementsControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Giro",
            "DE40123456780000123456", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null,
            Set.of(BankJobs.STATEMENT_PDF));
    private static final AccountView NEVER = new AccountView(8L, 1L, "Testbank", "Tagesgeld", "Giro",
            "DE02500105170137075030", null, "EUR", "Erika Mustermann", BigDecimal.ZERO, null, null, null, null,
            Set.of(BankJobs.STATEMENT, BankJobs.RECEIPT));

    private static final StatementRow NOVEMBER = new StatementRow(2L, 2026, 11, LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1), LocalDateTime.of(2026, 12, 16, 9, 30), 48_000,
            "DE40123456780000123456/2026/Kontoauszug_DE40123456780000123456_2026-011.pdf", true);
    private static final StatementRow OCTOBER = new StatementRow(1L, 2026, 10, LocalDate.of(2026, 10, 1),
            LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 1), LocalDateTime.of(2026, 11, 2, 8, 0), 812,
            "DE40123456780000123456/2026/Kontoauszug_DE40123456780000123456_2026-010.pdf", false);

    private final StatementService service = mock(StatementService.class);
    private final BankActions actions = mock(BankActions.class);
    private final StatusInfo statusInfo = mock(StatusInfo.class);
    private final BrowserOpener opener = mock(BrowserOpener.class);

    @Start
    @SuppressWarnings("unchecked")
    void start(Stage stage) {
        when(service.accounts()).thenReturn(List.of(GIRO, NEVER));
        when(service.statements(7L)).thenReturn(Optional.of(new StatementsView(GIRO,
                LocalDateTime.of(2026, 12, 16, 9, 30), List.of(NOVEMBER, OCTOBER))));
        when(service.statements(8L)).thenReturn(Optional.of(new StatementsView(NEVER, null, List.of())));
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        ObjectProvider<BrowserOpener> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(opener);
        StatementsController controller = FxTestSupport.show(stage, "/fxml/statements.fxml",
                new StatementsController(service, actions, statusInfo, provider));
        controller.showAccount(7L);
    }

    @SuppressWarnings("unchecked")
    private static TableView<StatementRow> table(FxRobot robot) {
        return robot.lookup("#statementTable").queryAs(TableView.class);
    }

    private static boolean disabled(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Button.class).isDisabled();
    }

    @Test
    void zeigtAuszuegeMitStandUndOffenerQuittung(FxRobot robot) {
        assertThat(table(robot).getItems()).containsExactly(NOVEMBER, OCTOBER);
        assertThat(robot.lookup("#subtitle").queryAs(Label.class).getText()).endsWith("Stand 16.12.2026 09:30");
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText())
                .isEqualTo("2 Kontoauszüge · 1 Quittung beim nächsten Abruf");
        robot.lookup("11/2026").queryLabeled();
        robot.lookup("01.11.2026 – 30.11.2026").queryLabeled();
        robot.lookup("Kontoauszug_DE40123456780000123456_2026-011.pdf").queryLabeled();
        robot.lookup("47 KB").queryLabeled();
        robot.lookup("812 B").queryLabeled();
    }

    @Test
    void doppelklickAufDenSpaltenkopfOeffnetNichtsAufDieZeileSchon(FxRobot robot) {
        Path file = Path.of("/tmp/auszug.pdf");
        when(service.file(2L)).thenReturn(file);
        robot.interact(() -> table(robot).getSelectionModel().select(NOVEMBER));

        // Spaltenkopf (dort liegt auch die Spaltengrenze, deren Doppelklick die Breite anpasst)
        robot.doubleClickOn(robot.lookup("#statementTable .column-header").nth(1).queryAs(javafx.scene.Node.class));
        verify(opener, never()).open(any());

        robot.doubleClickOn(robot.lookup("#statementTable .table-row-cell").nth(table(robot).getItems().indexOf(NOVEMBER))
                .queryAs(javafx.scene.Node.class));
        verify(opener).open(file.toUri());
    }

    @Test
    void oeffnenErstMitAuswahlUndUeberDenBrowserOpener(FxRobot robot) {
        Path file = Path.of("/tmp/auszug.pdf");
        when(service.file(2L)).thenReturn(file);
        assertThat(disabled(robot, "#openButton")).isTrue();

        robot.interact(() -> table(robot).getSelectionModel().select(NOVEMBER));
        assertThat(disabled(robot, "#openButton")).isFalse();
        robot.clickOn("#openButton");

        verify(opener).open(file.toUri());
    }

    @Test
    void fehlendeDateiWirdGemeldet(FxRobot robot) {
        when(service.file(1L)).thenThrow(new IllegalStateException("Die Datei des Kontoauszugs fehlt."));

        robot.interact(() -> table(robot).getSelectionModel().select(OCTOBER));
        robot.clickOn("#openButton");

        verify(statusInfo).warn("Kontoauszug nicht gefunden", "Die Datei des Kontoauszugs fehlt.");
    }

    @Test
    void abrufenGiltDemGewaehltenKonto(FxRobot robot) {
        robot.clickOn("#fetchButton");

        verify(actions).fetchStatements(any(), eq(GIRO), any());
    }

    @Test
    void alleAbrufenGiltAllenZugaengenDerListe(FxRobot robot) {
        robot.clickOn("#fetchAllButton");

        verify(actions).fetchAllStatements(any(), eq(java.util.List.of(1L)), any());
    }

    @Test
    void nochNichtAbgerufenesKontoZeigtHinweis(FxRobot robot) {
        robot.interact(() -> robot.lookup("#accountBox").queryComboBox().getSelectionModel().select(NEVER));

        assertThat(robot.lookup("#subtitle").queryAs(Label.class).getText()).endsWith("noch nicht abgerufen");
        assertThat(robot.lookup("#placeholder").queryAs(Label.class).getText()).startsWith("Noch nicht abgerufen");
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText()).isEqualTo("0 Kontoauszüge");
    }
}
