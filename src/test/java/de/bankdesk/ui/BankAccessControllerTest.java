package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.BankAccessService;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class BankAccessControllerTest {

    private final BankAccessService accessService = mock(BankAccessService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final List<Long> openedAccesses = new ArrayList<>();
    private BankAccess access;

    @Start
    void start(Stage stage) {
        access = new BankAccess();
        access.setId(1L);
        access.setName("Testbank");
        access.setBankCode("12345678");
        access.setUserId("kunde");
        access.setFintsUrl("https://fints.example.invalid");
        when(accessService.findAll()).thenReturn(List.of(access));

        BankActions actions = mock(BankActions.class);
        when(actions.runningProperty()).thenReturn(new ReadOnlyBooleanWrapper(false).getReadOnlyProperty());
        BankAccessController controller = FxTestSupport.show(stage, "/fxml/bankaccess.fxml",
                new BankAccessController(accessService, actions, dialogs));
        controller.setOnOpenAccess(openedAccesses::add);
    }

    @Test
    @SuppressWarnings("unchecked")
    void zeigtNurStammdatenOhneKonten(FxRobot robot) {
        TableView<BankAccess> table = robot.lookup("#accessTable").queryAs(TableView.class);
        robot.interact(() -> table.getSelectionModel().select(access));

        assertThat(robot.lookup("#detailBox").query().isVisible()).isTrue();
        assertThat(robot.lookup("#accountTable").tryQuery()).isEmpty();
        assertThat(robot.lookup("#refreshButton").tryQuery()).isEmpty();
        assertThat(robot.lookup("Konten …").tryQuery()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void setztLokaleDatenNachBestaetigungZurueck(FxRobot robot) {
        TableView<BankAccess> table = robot.lookup("#accessTable").queryAs(TableView.class);
        robot.interact(() -> table.getSelectionModel().select(access));
        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(true);

        robot.clickOn("#resetButton");
        WaitForAsyncUtils.waitForFxEvents();

        verify(accessService).resetLocalData(1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void ohneBestaetigungBleibenLokaleDatenErhalten(FxRobot robot) {
        TableView<BankAccess> table = robot.lookup("#accessTable").queryAs(TableView.class);
        robot.interact(() -> table.getSelectionModel().select(access));
        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(false);

        robot.clickOn("#resetButton");
        WaitForAsyncUtils.waitForFxEvents();

        verify(accessService, never()).resetLocalData(1L);
    }

    @Test
    void doppelklickAufZugangOeffnetKontenDiesesZugangs(FxRobot robot) {
        robot.doubleClickOn("Testbank");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(openedAccesses).containsExactly(1L);
        verifyNoInteractions(dialogs);
    }
}
