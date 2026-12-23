package de.bankdesk.ui;

import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerAccountSuggestion;
import de.bankdesk.service.LedgerRuleForm;
import de.bankdesk.service.LedgerRuleService;
import de.bankdesk.service.LedgerRuleView;
import de.bankdesk.service.ValidationException;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;

import java.util.List;
import java.util.Optional;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Dialog „Regel“: speichert selbst, Fehler bleiben im Dialog. */
@ExtendWith(ApplicationExtension.class)
class RuleDialogControllerTest {

    private static final AccountView GIRO = new AccountView(9L, 1L, "Testbank", "Giro", null, IBAN_GIRO, null, "EUR",
            null, null, null, null, 5L, "SKR03");

    private final LedgerRuleService service = mock(LedgerRuleService.class);
    private final LedgerAccountService ledgerAccounts = mock(LedgerAccountService.class);

    private RuleDialogController open(FxRobot robot) {
        RuleDialogController[] result = new RuleDialogController[1];
        robot.interact(() -> result[0] = FxTestSupport.show(new Stage(), "/fxml/rule-dialog.fxml",
                new RuleDialogController(service, ledgerAccounts)));
        return result[0];
    }

    @Test
    void neueRegelFehlerBleibtImDialogDannSpeichern(FxRobot robot) {
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        LedgerRuleForm expected = new LedgerRuleForm("", null, RuleField.PURPOSE, RuleOperator.CONTAINS, "Miete",
                RuleDirection.ANY, "4210", true);
        when(service.save(eq(null), any())).thenAnswer(call -> {
            if (!expected.equals(call.getArgument(1))) {
                throw new ValidationException(List.of("Bitte einen Suchtext eingeben."));
            }
            return 7L;
        });

        robot.clickOn("Speichern");
        assertThat(robot.lookup("#errorLabel").queryAs(Label.class).getText()).contains("Suchtext");
        assertThat(controller.getResult()).isEmpty();

        robot.interact(() -> {
            robot.lookup("#patternField").queryAs(TextField.class).setText("Miete");
            robot.lookup("#ledgerField").queryAs(TextField.class).setText("4210");
        });
        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(7L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void bearbeitenUebernimmtWerteUndKonto(FxRobot robot) {
        RuleDialogController controller = open(robot);
        LedgerRuleView existing = new LedgerRuleView(3L, 1, "Strom", 9L, "Giro · DE40", RuleField.COUNTERPARTY,
                RuleOperator.STARTS_WITH, "Stadtwerke", RuleDirection.OUTGOING, "4240", false);
        robot.interact(() -> controller.init(List.of(GIRO), existing));
        when(service.save(3L, existing.toForm())).thenReturn(3L);

        ComboBox<RuleDialogController.AccountChoice> accounts = robot.lookup("#accountBox").queryAs(ComboBox.class);
        assertThat(accounts.getItems()).hasSize(2);
        assertThat(accounts.getValue().accountId()).isEqualTo(9L);
        assertThat(robot.lookup("#titleLabel").queryAs(Label.class).getText()).isEqualTo("Regel bearbeiten");

        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(3L);
    }

    @Test
    void zeigtBezeichnungDesSachkontosSchonWaehrendDerEingabe(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        when(ledgerAccounts.ledgerAccountName(null, "4210")).thenReturn(Optional.of("Miete (SKR03) · Raumkosten (Privat)"));
        when(ledgerAccounts.ledgerAccountName(5L, "4210")).thenReturn(Optional.of("Miete"));
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        TextField ledger = robot.lookup("#ledgerField").queryAs(TextField.class);
        Label name = robot.lookup("#ledgerNameLabel").queryAs(Label.class);

        robot.interact(() -> ledger.setText("421"));
        assertThat(name.getText()).isEmpty();
        robot.interact(() -> ledger.setText("4210"));
        assertThat(name.getText()).isEqualTo("Miete (SKR03) · Raumkosten (Privat)");

        @SuppressWarnings("unchecked")
        ComboBox<RuleDialogController.AccountChoice> accounts = robot.lookup("#accountBox").queryAs(ComboBox.class);
        robot.interact(() -> accounts.getSelectionModel().select(1));
        assertThat(name.getText()).isEqualTo("Miete");
    }

    @Test
    void sachkontoPerBezeichnungImPlanDesKontosOderAllenPlaenen(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        when(ledgerAccounts.search(null, "Miete")).thenReturn(
                List.of(new LedgerAccountSuggestion("4210", "Miete", "SKR03")));
        when(ledgerAccounts.search(5L, "Miete")).thenReturn(List.of(new LedgerAccountSuggestion("4211", "Miete", null)));
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        TextField ledger = robot.lookup("#ledgerField").queryAs(TextField.class);
        robot.interact(ledger::requestFocus);

        robot.interact(() -> ledger.setText("Miete"));
        assertThat(LedgerAccountSuggest.listOf(ledger).getItems()).extracting(LedgerAccountSuggestion::chartName)
                .containsExactly("SKR03");
        FxTestSupport.key(robot, ledger, KeyCode.ENTER);
        assertThat(ledger.getText()).isEqualTo("4210");

        @SuppressWarnings("unchecked")
        ComboBox<RuleDialogController.AccountChoice> accounts = robot.lookup("#accountBox").queryAs(ComboBox.class);
        robot.interact(() -> accounts.getSelectionModel().select(1));
        robot.interact(ledger::requestFocus);
        robot.interact(() -> ledger.setText("Miete"));
        FxTestSupport.key(robot, ledger, KeyCode.ENTER);
        assertThat(ledger.getText()).isEqualTo("4211");
    }

    @Test
    void neueRegelMitVorbelegungAusDemUmsatz(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        LedgerRuleForm preset = new LedgerRuleForm(null, 9L, RuleField.COUNTERPARTY, RuleOperator.CONTAINS,
                "Hausverwaltung Schmidt", RuleDirection.ANY, "4210", true);

        robot.interact(() -> controller.initNew(List.of(GIRO), preset));

        @SuppressWarnings("unchecked")
        ComboBox<RuleDialogController.AccountChoice> accounts = robot.lookup("#accountBox").queryAs(ComboBox.class);
        assertThat(accounts.getValue().accountId()).isEqualTo(9L);
        assertThat(robot.lookup("#patternField").queryAs(TextField.class).getText()).isEqualTo("Hausverwaltung Schmidt");
        assertThat(robot.lookup("#ledgerField").queryAs(TextField.class).getText()).isEqualTo("4210");
        assertThat(robot.lookup("#titleLabel").queryAs(Label.class).getText()).isEqualTo("Neue Regel");

        org.mockito.ArgumentCaptor<LedgerRuleForm> saved = org.mockito.ArgumentCaptor.forClass(LedgerRuleForm.class);
        when(service.save(eq(null), saved.capture())).thenReturn(11L);
        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(11L);
        assertThat(saved.getValue()).extracting(LedgerRuleForm::accountId, LedgerRuleForm::field,
                        LedgerRuleForm::operator, LedgerRuleForm::pattern, LedgerRuleForm::ledgerAccountNumber)
                .containsExactly(9L, RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "Hausverwaltung Schmidt", "4210");
    }

    @Test
    void feldlisteOhneOderZweck(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        @SuppressWarnings("unchecked")
        ComboBox<RuleField> fields = robot.lookup("#fieldBox").queryAs(ComboBox.class);
        assertThat(fields.getItems()).containsExactly(RuleField.COUNTERPARTY, RuleField.COUNTERPARTY_IBAN,
                RuleField.PURPOSE);
        assertThat(fields.getConverter().toString(RuleField.COUNTERPARTY)).isEqualTo("Empfänger/Auftraggeber");
    }

    /** Ein Dialog je Test: Die Suche über mehrere Fenster hat keine feste Reihenfolge. */
    @Test
    void alteRegelMitOderZweckBehaeltIhrFeld(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController old = open(robot);
        LedgerRuleView rule = new LedgerRuleView(4L, 1, "Alt", null, null, RuleField.ANY_TEXT, RuleOperator.CONTAINS,
                "miete", RuleDirection.ANY, "4210", true);
        robot.interact(() -> old.init(List.of(GIRO), rule));
        @SuppressWarnings("unchecked")
        ComboBox<RuleField> oldFields = robot.lookup("#fieldBox").queryAs(ComboBox.class);
        assertThat(oldFields.getValue()).isEqualTo(RuleField.ANY_TEXT);
    }
}
