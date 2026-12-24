package de.bankdesk.ui;

import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.ImportFilterService;
import de.bankdesk.service.LedgerRuleService;
import de.bankdesk.service.LedgerRuleView;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class RulesControllerTest {

    private static final LedgerRuleView MIETE = new LedgerRuleView(1L, 1, "Miete", null, null, List.of(new de.bankdesk.domain.RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "Miete")), RuleDirection.OUTGOING, "4210", true, null);
    private static final LedgerRuleView STROM = new LedgerRuleView(2L, 2, null, 9L, "Giro · DE40 1234",
            List.of(new de.bankdesk.domain.RuleCondition(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "Stadtwerke")), RuleDirection.ANY, "4240", false, null);

    private final LedgerRuleService service = mock(LedgerRuleService.class);
    private final ImportFilterService importFilters = mock(ImportFilterService.class);
    private final AccountService accountService = mock(AccountService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final StatusInfo statusInfo = new StatusInfo();
    private final AtomicInteger dataChanged = new AtomicInteger();

    @Start
    void start(Stage stage) {
        when(service.rules()).thenReturn(List.of(MIETE, STROM));
        RulesController controller = FxTestSupport.show(stage, "/fxml/rules.fxml",
                new RulesController(service, importFilters, accountService, dialogs, statusInfo));
        controller.setOnDataChanged(dataChanged::incrementAndGet);
    }

    @SuppressWarnings("unchecked")
    private TableView<LedgerRuleView> table(FxRobot robot) {
        return robot.lookup("#ruleTable").queryAs(TableView.class);
    }

    private boolean disabled(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Button.class).isDisabled();
    }

    @Test
    void zeigtRegelnUndSchaltetButtonsNachAuswahl(FxRobot robot) {
        assertThat(table(robot).getItems()).containsExactly(MIETE, STROM);
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText()).isEqualTo("2 Regeln");
        assertThat(disabled(robot, "#editButton")).isTrue();
        assertThat(disabled(robot, "#applyButton")).isFalse();
        assertThat(RulesController.condition(MIETE)).isEqualTo("Verwendungszweck enthält „Miete“");

        robot.interact(() -> table(robot).getSelectionModel().select(MIETE));
        assertThat(disabled(robot, "#editButton")).isFalse();
        assertThat(disabled(robot, "#upButton")).isTrue();
        assertThat(disabled(robot, "#downButton")).isFalse();

        robot.interact(() -> table(robot).getSelectionModel().select(STROM));
        assertThat(disabled(robot, "#upButton")).isFalse();
        assertThat(disabled(robot, "#downButton")).isTrue();
    }

    @Test
    void nachObenVerschiebtUndBehaeltAuswahl(FxRobot robot) {
        robot.interact(() -> table(robot).getSelectionModel().select(STROM));
        when(service.rules()).thenReturn(List.of(STROM, MIETE));

        robot.clickOn("Nach oben");

        verify(service).move(2L, -1);
        assertThat(table(robot).getItems()).containsExactly(STROM, MIETE);
        assertThat(table(robot).getSelectionModel().getSelectedItem()).isEqualTo(STROM);
    }

    @Test
    void loeschenNurNachBestaetigung(FxRobot robot) {
        robot.interact(() -> table(robot).getSelectionModel().select(MIETE));
        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(false);

        robot.clickOn("Regel löschen");
        verify(service, never()).delete(1L);

        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(true);
        robot.clickOn("Regel löschen");
        verify(service).delete(1L);
    }

    @Test
    void neueRegelUeberDialog(FxRobot robot) {
        when(dialogs.editRule(any(), any(), eq(null))).thenReturn(Optional.of(new RuleDialogController.RuleSaved(3L,
                null)));

        robot.clickOn("Neue Regel …");

        verify(dialogs).editRule(any(), any(), eq(null));
        assertThat(statusInfo.getMessage().text()).contains("Sie gilt für neue Umsätze.");
        assertThat(dataChanged).hasValue(0);
    }

    @Test
    void neueRegelAngewendetMeldetUndLaedtUmsaetze(FxRobot robot) {
        when(dialogs.editRule(any(), any(), eq(null))).thenReturn(Optional.of(new RuleDialogController.RuleSaved(3L,
                4)));

        robot.clickOn("Neue Regel …");

        assertThat(statusInfo.getMessage().text()).contains("4 Umsätze geändert.");
        assertThat(dataChanged).hasValue(1);
    }

    @Test
    void spalteVerwendungszweckUndAktionenText() {
        LedgerRuleView both = new LedgerRuleView(3L, 3, null, null, null, List.of(new de.bankdesk.domain.RuleCondition(
                RuleField.PURPOSE, RuleOperator.CONTAINS, "Miete")), RuleDirection.ANY, "4210", true, "Miete Büro");
        LedgerRuleView purposeOnly = new LedgerRuleView(4L, 4, null, null, null, both.conditions(), RuleDirection.ANY,
                null, true, "Miete Büro");

        assertThat(RulesController.actions(both)).isEqualTo("4210, Zweck „Miete Büro“");
        assertThat(RulesController.actions(purposeOnly)).isEqualTo("Zweck „Miete Büro“");
        LedgerRuleView replace = new LedgerRuleView(5L, 3, null, null, null, List.of(new de.bankdesk.domain.RuleCondition(
                RuleField.PURPOSE, RuleOperator.CONTAINS, "Festnetz")), RuleDirection.ANY, null, true,
                "Mobilfunk ReNr $1", ".*RG (\\d+).*");
        assertThat(RulesController.actions(replace)).isEqualTo("Zweck „.*RG (\\d+).*“ → „Mobilfunk ReNr $1“");
        assertThat(RulesController.purposeText(replace)).isEqualTo("„.*RG (\\d+).*“ → „Mobilfunk ReNr $1“");
        assertThat(RulesController.purposeText(purposeOnly)).isEqualTo("Miete Büro");
    }

    @Test
    void filterAnwendenMeldetJeFilterUndLaedtUmsaetze(FxRobot robot) {
        Map<String, Integer> changed = new LinkedHashMap<>();
        changed.put("Verwendungszweck aufbereiten", 120);
        changed.put("Regeln", 1);
        when(importFilters.applyToExisting()).thenReturn(changed);

        robot.clickOn("Regel anwenden");

        assertThat(statusInfo.getMessage().text())
                .contains("Verwendungszweck aufbereiten: 120 Umsätze · Regeln: 1 Umsatz");
        assertThat(dataChanged).hasValue(1);
    }

    @Test
    void mehrereBedingungenMitUndVerbunden() {
        LedgerRuleView rule = new LedgerRuleView(3L, 3, null, null, null, List.of(
                new de.bankdesk.domain.RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "Stadtwerke"),
                new de.bankdesk.domain.RuleCondition(RuleField.COUNTERPARTY_IBAN, RuleOperator.EQUALS,
                        "DE02120300000000202051")), RuleDirection.ANY, "4240", true, null);

        assertThat(RulesController.condition(rule)).isEqualTo("Empfänger/Auftraggeber enthält „Stadtwerke“ und "
                + "IBAN Empfänger/Auftraggeber ist gleich DE02120300000000202051");
    }
}
