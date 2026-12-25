package de.bankdesk.ui;

import de.bankdesk.domain.RuleCondition;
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
import javafx.scene.control.ScrollPane;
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
import static org.mockito.ArgumentMatchers.anyLong;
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
    private final DialogService dialogs = mock(DialogService.class);

    private RuleDialogController open(FxRobot robot) {
        // Vorschau ohne Datenbank: echte Logik des Services
        when(service.previewPurpose(any(), any(), any())).thenCallRealMethod();
        RuleDialogController[] result = new RuleDialogController[1];
        robot.interact(() -> {
            Stage stage = new Stage();
            result[0] = FxTestSupport.show(stage, "/fxml/rule-dialog.fxml",
                    new RuleDialogController(service, ledgerAccounts, dialogs));
            // wie DialogService: Größe folgt dem Inhalt (mehr Bedingungen, breitere Zeilen)
            DialogSizing.fitHeightToContent(stage);
        });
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
            robot.lookup(".condition-pattern").queryAs(TextField.class).setText("Miete");
            robot.lookup("#ledgerField").queryAs(TextField.class).setText("4210");
        });
        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(7L, null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void bearbeitenUebernimmtWerteUndKonto(FxRobot robot) {
        RuleDialogController controller = open(robot);
        LedgerRuleView existing = new LedgerRuleView(3L, 1, "Strom", 9L, "Giro · DE40", List.of(new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "Stadtwerke")), RuleDirection.OUTGOING, "4240", false, null);
        robot.interact(() -> controller.init(List.of(GIRO), existing));
        when(service.save(3L, existing.toForm())).thenReturn(3L);

        ComboBox<RuleDialogController.AccountChoice> accounts = robot.lookup("#accountBox").queryAs(ComboBox.class);
        assertThat(accounts.getItems()).hasSize(2);
        assertThat(accounts.getValue().accountId()).isEqualTo(9L);
        assertThat(robot.lookup("#titleLabel").queryAs(Label.class).getText()).isEqualTo("Regel bearbeiten");

        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(3L, null));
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
        assertThat(robot.lookup(".condition-pattern").queryAs(TextField.class).getText()).isEqualTo("Hausverwaltung Schmidt");
        assertThat(robot.lookup("#ledgerField").queryAs(TextField.class).getText()).isEqualTo("4210");
        assertThat(robot.lookup("#titleLabel").queryAs(Label.class).getText()).isEqualTo("Neue Regel");

        org.mockito.ArgumentCaptor<LedgerRuleForm> saved = org.mockito.ArgumentCaptor.forClass(LedgerRuleForm.class);
        when(service.save(eq(null), saved.capture())).thenReturn(11L);
        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(11L, null));
        assertThat(saved.getValue()).extracting(LedgerRuleForm::accountId, LedgerRuleForm::conditions,
                        LedgerRuleForm::ledgerAccountNumber)
                .containsExactly(9L, List.of(new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS,
                        "Hausverwaltung Schmidt")), "4210");
    }

    @Test
    void feldlisteOhneOderZweck(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        @SuppressWarnings("unchecked")
        ComboBox<RuleField> fields = robot.lookup(".condition-field").queryAs(ComboBox.class);
        assertThat(fields.getItems()).containsExactly(RuleField.COUNTERPARTY, RuleField.COUNTERPARTY_IBAN,
                RuleField.COUNTERPARTY_EMAIL, RuleField.PURPOSE);
        assertThat(fields.getConverter().toString(RuleField.COUNTERPARTY)).isEqualTo("Empfänger/Auftraggeber");
    }

    /** Ein Dialog je Test: Die Suche über mehrere Fenster hat keine feste Reihenfolge. */
    @Test
    void alteRegelMitOderZweckBehaeltIhrFeld(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController old = open(robot);
        LedgerRuleView rule = new LedgerRuleView(4L, 1, "Alt", null, null, List.of(new RuleCondition(RuleField.ANY_TEXT, RuleOperator.CONTAINS, "miete")), RuleDirection.ANY, "4210", true, null);
        robot.interact(() -> old.init(List.of(GIRO), rule));
        @SuppressWarnings("unchecked")
        ComboBox<RuleField> oldFields = robot.lookup(".condition-field").queryAs(ComboBox.class);
        assertThat(oldFields.getValue()).isEqualTo(RuleField.ANY_TEXT);
    }

    private static List<javafx.scene.layout.VBox> conditionRows(FxRobot robot) {
        return robot.lookup(".rule-condition").queryAllAs(javafx.scene.layout.VBox.class).stream()
                .sorted(java.util.Comparator.comparingDouble(r -> r.localToScene(0, 0).getY())).toList();
    }

    private static <T extends javafx.scene.Node> T in(javafx.scene.layout.VBox row, String styleClass, Class<T> type) {
        return type.cast(row.lookup("." + styleClass));
    }

    private static String pattern(javafx.scene.layout.VBox row) {
        return in(row, "condition-pattern", TextField.class).getText();
    }

    @Test
    void plusFuegtHinterDerZeileEinXEntferntDieErsteHatKeins(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        assertThat(conditionRows(robot)).hasSize(1);
        assertThat(in(conditionRows(robot).getFirst(), "condition-remove", javafx.scene.control.Button.class)).isNull();

        robot.interact(() -> {
            in(conditionRows(robot).getFirst(), "condition-pattern", TextField.class).setText("A");
            in(conditionRows(robot).getFirst(), "condition-add", javafx.scene.control.Button.class).fire();
        });
        robot.interact(() -> in(conditionRows(robot).get(1), "condition-pattern", TextField.class).setText("C"));
        // „+“ der ersten Zeile: neue Zeile zwischen A und C
        robot.interact(() -> in(conditionRows(robot).getFirst(), "condition-add", javafx.scene.control.Button.class).fire());
        robot.interact(() -> in(conditionRows(robot).get(1), "condition-pattern", TextField.class).setText("B"));
        assertThat(conditionRows(robot)).extracting(RuleDialogControllerTest::pattern).containsExactly("A", "B", "C");
        assertThat(in(conditionRows(robot).get(1), "condition-remove", javafx.scene.control.Button.class)).isNotNull();

        robot.interact(() -> in(conditionRows(robot).get(1), "condition-remove", javafx.scene.control.Button.class).fire());

        assertThat(conditionRows(robot)).extracting(RuleDialogControllerTest::pattern).containsExactly("A", "C");
    }

    @Test
    void speichertAlleBedingungenInIhrerReihenfolge(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        robot.interact(() -> {
            javafx.scene.layout.VBox first = conditionRows(robot).getFirst();
            in(first, "condition-field", ComboBox.class).setValue(RuleField.COUNTERPARTY);
            in(first, "condition-pattern", TextField.class).setText("Stadtwerke");
            in(first, "condition-add", javafx.scene.control.Button.class).fire();
        });
        robot.interact(() -> {
            in(conditionRows(robot).get(1), "condition-pattern", TextField.class).setText("Strom");
            robot.lookup("#ledgerField").queryAs(TextField.class).setText("4240");
        });
        org.mockito.ArgumentCaptor<LedgerRuleForm> saved = org.mockito.ArgumentCaptor.forClass(LedgerRuleForm.class);
        when(service.save(eq(null), saved.capture())).thenReturn(5L);

        robot.clickOn("Speichern");

        assertThat(saved.getValue().conditions()).containsExactly(
                new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "Stadtwerke"),
                new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "Strom"));
    }

    @Test
    void bearbeitenZeigtAlleBedingungen(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        LedgerRuleView rule = new LedgerRuleView(6L, 1, null, null, null, List.of(
                new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "Stadtwerke"),
                new RuleCondition(RuleField.ANY_TEXT, RuleOperator.CONTAINS, "Strom")),
                RuleDirection.OUTGOING, "4240", true, null);

        robot.interact(() -> controller.init(List.of(GIRO), rule));

        List<javafx.scene.layout.VBox> rows = conditionRows(robot);
        assertThat(rows).extracting(RuleDialogControllerTest::pattern).containsExactly("Stadtwerke", "Strom");
        assertThat(in(rows.getFirst(), "condition-operator", ComboBox.class).getValue())
                .isEqualTo(RuleOperator.STARTS_WITH);
        assertThat(in(rows.get(1), "condition-field", ComboBox.class).getValue()).isEqualTo(RuleField.ANY_TEXT);
        assertThat(in(rows.getFirst(), "condition-field", ComboBox.class).getItems())
                .doesNotContain(RuleField.ANY_TEXT);
    }

    @Test
    void abDerViertenBedingungWaechstDieListeNichtMehr(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        ScrollPane scroll = robot.lookup("#conditionsScroll").queryAs(ScrollPane.class);
        double[] heights = new double[5];
        for (int rows = 1; rows <= 4; rows++) {
            org.testfx.util.WaitForAsyncUtils.waitForFxEvents();
            heights[rows] = scroll.getPrefViewportHeight();
            if (rows < 4) {
                robot.interact(() -> in(conditionRows(robot).getLast(), "condition-add",
                        javafx.scene.control.Button.class).fire());
            }
        }

        assertThat(heights[1]).isPositive();
        assertThat(heights[2]).isGreaterThan(heights[1]);
        assertThat(heights[3]).isGreaterThan(heights[2]);
        assertThat(heights[4]).isEqualTo(heights[3]);
        robot.interact(() -> in(conditionRows(robot).getLast(), "condition-add", javafx.scene.control.Button.class).fire());
        org.testfx.util.WaitForAsyncUtils.waitForFxEvents();
        assertThat(conditionRows(robot)).hasSize(5);
        assertThat(scroll.getPrefViewportHeight()).isEqualTo(heights[3]);
    }

    @Test
    void zeilenNichtEingerueckUndNichtAbgeschnitten(FxRobot robot) {
        when(ledgerAccounts.ledgerAccountName(any(), any())).thenReturn(Optional.empty());
        RuleDialogController controller = open(robot);
        LedgerRuleView rule = new LedgerRuleView(6L, 1, null, null, null, List.of(
                new RuleCondition(RuleField.COUNTERPARTY_IBAN, RuleOperator.STARTS_WITH, "DE02"),
                new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "Strom")),
                RuleDirection.ANY, "4240", true, null);
        robot.interact(() -> controller.init(List.of(GIRO), rule));
        ScrollPane scroll = robot.lookup("#conditionsScroll").queryAs(ScrollPane.class);
        Stage stage = (Stage) scroll.getScene().getWindow();
        // wie der echte Dialog (DialogService): Breite aus dem FXML, Größe nach dem Inhalt
        robot.interact(() -> stage.setWidth(600));
        for (int i = 0; i < 3; i++) {
            org.testfx.util.WaitForAsyncUtils.waitForFxEvents();
            robot.interact(() -> DialogSizing.adjust(stage));
        }
        org.testfx.util.WaitForAsyncUtils.waitForFxEvents();

        javafx.geometry.Bounds viewport = scroll.localToScene(scroll.getLayoutBounds());
        for (javafx.scene.layout.VBox row : conditionRows(robot)) {
            ComboBox<?> field = in(row, "condition-field", ComboBox.class);
            assertThat(field.localToScene(field.getLayoutBounds()).getMinX())
                    .isEqualTo(row.localToScene(row.getLayoutBounds()).getMinX());
            // Suchtext unter Feld und Vergleich, über die ganze Breite
            TextField text = in(row, "condition-pattern", TextField.class);
            assertThat(text.localToScene(text.getLayoutBounds()).getMinY())
                    .isGreaterThan(field.localToScene(field.getLayoutBounds()).getMaxY());
            assertThat(text.getWidth()).isEqualTo(row.getWidth());
            for (String part : List.of("condition-add", "condition-remove")) {
                javafx.scene.Node button = in(row, part, javafx.scene.Node.class);
                if (button != null) {
                    assertThat(button.localToScene(button.getLayoutBounds()).getMaxX())
                            .as(part).isLessThanOrEqualTo(viewport.getMaxX());
                }
            }
        }
        assertThat(robot.lookup("#conditionsHint").queryAs(Label.class).isVisible()).isTrue();
    }

    @Test
    void zweckWirdGespeichertUndNachRueckfrageAngewendet(FxRobot robot) {
        RuleDialogController controller = open(robot);
        robot.interact(() -> {
            controller.init(List.of(GIRO), null);
            robot.lookup(".condition-pattern").queryAs(TextField.class).setText("Netflix");
            robot.lookup("#purposeField").queryAs(TextField.class).setText("Streaming-Abo");
        });
        org.mockito.ArgumentCaptor<LedgerRuleForm> saved = org.mockito.ArgumentCaptor.forClass(LedgerRuleForm.class);
        when(service.save(eq(null), saved.capture())).thenReturn(5L);
        when(dialogs.ask(any(), any(), eq("Regel jetzt anwenden?"), any(), any(), any())).thenReturn(true);
        when(service.apply(5L)).thenReturn(4);

        robot.clickOn("Speichern");

        assertThat(saved.getValue().purpose()).isEqualTo("Streaming-Abo");
        assertThat(saved.getValue().ledgerAccountNumber()).isNullOrEmpty();
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(5L, 4));
    }

    @Test
    void ohneAnwendenWirdNurGespeichert(FxRobot robot) {
        RuleDialogController controller = open(robot);
        LedgerRuleView existing = new LedgerRuleView(3L, 1, null, null, null, List.of(new RuleCondition(
                RuleField.PURPOSE, RuleOperator.CONTAINS, "Netflix")), RuleDirection.ANY, null, true, "Streaming");
        robot.interact(() -> controller.init(List.of(GIRO), existing));
        assertThat(robot.lookup("#purposeField").queryAs(TextField.class).getText()).isEqualTo("Streaming");
        when(service.save(eq(3L), any())).thenReturn(3L);

        robot.clickOn("Speichern");

        org.mockito.Mockito.verify(dialogs).ask(any(), any(), eq("Regel jetzt anwenden?"), any(), any(), any());
        org.mockito.Mockito.verify(service, org.mockito.Mockito.never()).apply(anyLong());
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(3L, null));
    }

    @Test
    void deaktivierteRegelOhneRueckfrage(FxRobot robot) {
        RuleDialogController controller = open(robot);
        LedgerRuleView existing = new LedgerRuleView(3L, 1, null, null, null, List.of(new RuleCondition(
                RuleField.PURPOSE, RuleOperator.CONTAINS, "Netflix")), RuleDirection.ANY, "4900", false, null);
        robot.interact(() -> controller.init(List.of(GIRO), existing));
        when(service.save(eq(3L), any())).thenReturn(3L);

        robot.clickOn("Speichern");

        org.mockito.Mockito.verifyNoInteractions(dialogs);
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(3L, null));
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<RuleDialogController.PurposeMode> modeBox(FxRobot robot) {
        return robot.lookup("#purposeModeBox").queryAs(ComboBox.class);
    }

    @Test
    void suchenUndErsetzenUmschaltenVorschauUndSpeichern(FxRobot robot) {
        RuleDialogController controller = open(robot);
        robot.interact(() -> controller.init(List.of(GIRO), null));
        javafx.scene.Node replaceBox = robot.lookup("#replacePurposeBox").query();
        javafx.scene.Node textBox = robot.lookup("#textPurposeBox").query();
        assertThat(modeBox(robot).getValue()).isEqualTo(RuleDialogController.PurposeMode.TEXT);
        assertThat(replaceBox.isVisible()).isFalse();

        robot.interact(() -> {
            robot.lookup("#purposeField").queryAs(TextField.class).setText("wird nicht gespeichert");
            modeBox(robot).setValue(RuleDialogController.PurposeMode.REPLACE);
        });
        assertThat(replaceBox.isVisible()).isTrue();
        assertThat(textBox.isManaged()).isFalse();

        Label preview = robot.lookup("#previewLabel").queryAs(Label.class);
        robot.interact(() -> {
            robot.lookup(".condition-pattern").queryAs(TextField.class).setText("Festnetz");
            robot.lookup("#searchField").queryAs(TextField.class).setText(".*RG (\\d+).*");
            robot.lookup("#replaceField").queryAs(TextField.class).setText("Mobilfunk ReNr $2");
        });
        assertThat(preview.getText()).isEqualTo("Die Gruppe $2 gibt es im Suchmuster nicht.");
        assertThat(preview.getStyleClass()).contains("error-text");

        robot.interact(() -> {
            robot.lookup("#replaceField").queryAs(TextField.class).setText("Mobilfunk ReNr $1");
            robot.lookup("#sampleField").queryAs(TextField.class)
                    .setText("Festnetz Vertragskonto 4725747165 RG 7395190172/09.12.2026");
        });
        assertThat(preview.getText()).isEqualTo("→ Mobilfunk ReNr 7395190172");
        assertThat(preview.getStyleClass()).doesNotContain("error-text");

        org.mockito.ArgumentCaptor<LedgerRuleForm> saved = org.mockito.ArgumentCaptor.forClass(LedgerRuleForm.class);
        when(service.save(eq(null), saved.capture())).thenReturn(8L);
        robot.clickOn("Speichern");

        assertThat(saved.getValue().purposePattern()).isEqualTo(".*RG (\\d+).*");
        assertThat(saved.getValue().purpose()).isEqualTo("Mobilfunk ReNr $1");
        assertThat(controller.getResult()).contains(new RuleDialogController.RuleSaved(8L, null));
    }

    @Test
    void bearbeitenMitSuchmusterZeigtSuchenUndErsetzen(FxRobot robot) {
        RuleDialogController controller = open(robot);
        LedgerRuleView existing = new LedgerRuleView(3L, 1, null, null, null, List.of(new RuleCondition(
                RuleField.PURPOSE, RuleOperator.CONTAINS, "Festnetz")), RuleDirection.ANY, null, true, "ReNr $1",
                "RG (\\d+)");
        robot.interact(() -> controller.init(List.of(GIRO), existing));

        assertThat(modeBox(robot).getValue()).isEqualTo(RuleDialogController.PurposeMode.REPLACE);
        assertThat(robot.lookup("#searchField").queryAs(TextField.class).getText()).isEqualTo("RG (\\d+)");
        assertThat(robot.lookup("#replaceField").queryAs(TextField.class).getText()).isEqualTo("ReNr $1");
        assertThat(robot.lookup("#previewLabel").queryAs(Label.class).getText()).startsWith("Beispiel eingeben");
    }

    @Test
    void regelAusUmsatzBelegtDasBeispielVor(FxRobot robot) {
        RuleDialogController controller = open(robot);
        LedgerRuleForm preset = new LedgerRuleForm(null, 9L, RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "Telekom",
                RuleDirection.ANY, null, true);
        robot.interact(() -> controller.initNew(List.of(GIRO), preset, "Festnetz RG 123"));
        assertThat(robot.lookup("#sampleField").queryAs(TextField.class).getText()).isEqualTo("Festnetz RG 123");

        robot.interact(() -> {
            modeBox(robot).setValue(RuleDialogController.PurposeMode.REPLACE);
            robot.lookup("#searchField").queryAs(TextField.class).setText("Miete");
        });
        assertThat(robot.lookup("#previewLabel").queryAs(Label.class).getText()).startsWith("Kein Treffer");
    }
}
