package de.bankdesk.ui;

import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.AccountService;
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

import java.util.List;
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

    private static final LedgerRuleView MIETE = new LedgerRuleView(1L, 1, "Miete", null, null, RuleField.PURPOSE,
            RuleOperator.CONTAINS, "Miete", RuleDirection.OUTGOING, "4210", true);
    private static final LedgerRuleView STROM = new LedgerRuleView(2L, 2, null, 9L, "Giro · DE40 1234",
            RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "Stadtwerke", RuleDirection.ANY, "4240", false);

    private final LedgerRuleService service = mock(LedgerRuleService.class);
    private final AccountService accountService = mock(AccountService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final StatusInfo statusInfo = new StatusInfo();
    private final AtomicInteger dataChanged = new AtomicInteger();

    @Start
    void start(Stage stage) {
        when(service.rules()).thenReturn(List.of(MIETE, STROM));
        RulesController controller = FxTestSupport.show(stage, "/fxml/rules.fxml",
                new RulesController(service, accountService, dialogs, statusInfo));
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
        when(dialogs.editRule(any(), any(), eq(null))).thenReturn(Optional.of(3L));

        robot.clickOn("Neue Regel …");

        verify(dialogs).editRule(any(), any(), eq(null));
    }

    @Test
    void regelnAnwendenMeldetErgebnisUndLaedtUmsaetze(FxRobot robot) {
        when(service.applyToExisting()).thenReturn(5);

        robot.clickOn("Regeln anwenden");

        assertThat(statusInfo.getMessage().text()).contains("5 Umsätze haben ein Sachkonto bekommen");
        assertThat(dataChanged).hasValue(1);
    }
}
