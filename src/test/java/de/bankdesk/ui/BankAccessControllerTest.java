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
    private BankAccess psd2;

    @Start
    void start(Stage stage) {
        access = new BankAccess();
        access.setId(1L);
        access.setName("Testbank");
        access.setBankCode("12345678");
        access.setUserId("kunde");
        access.setFintsUrl("https://fints.example.invalid");
        psd2 = new BankAccess();
        psd2.setId(2L);
        psd2.setName("ING Geschäft");
        psd2.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        psd2.setPsd2ApplicationId("app-123");
        psd2.setPsd2AspspName("ING");
        psd2.setPsd2SessionId("sess");
        psd2.setPsd2ValidUntil(java.time.LocalDateTime.of(2027, 6, 1, 12, 0));
        when(accessService.findAll()).thenReturn(List.of(access, psd2));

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

    @Test
    @SuppressWarnings("unchecked")
    void psd2ZugangZeigtFreigabeUndErneuernStattPin(FxRobot robot) {
        TableView<BankAccess> table = robot.lookup("#accessTable").queryAs(TableView.class);

        robot.interact(() -> table.getSelectionModel().select(psd2));

        assertThat(robot.lookup("#userIdLabel").queryAs(javafx.scene.control.Label.class).getText())
                .isEqualTo("Application-ID");
        assertThat(robot.lookup("#fintsUrlField").queryAs(javafx.scene.control.TextField.class).getText())
                .isEqualTo("Freigabe bis 01.06.2027");
        assertThat(robot.lookup("#renewConsentButton").query().isDisabled()).isFalse();
        assertThat(robot.lookup("#forgetPinButton").query().isDisabled()).isTrue();

        robot.interact(() -> table.getSelectionModel().select(access));

        assertThat(robot.lookup("#renewConsentButton").query().isDisabled()).isTrue();
        assertThat(robot.lookup("#forgetPinButton").query().isDisabled()).isFalse();
        assertThat(robot.lookup("#userIdLabel").queryAs(javafx.scene.control.Label.class).getText())
                .isEqualTo("Benutzerkennung");
    }

    @Test
    void spalteZugangZeigtArtUndFreigabe() {
        assertThat(BankAccessController.describeType(access)).isEqualTo("FinTS/HBCI");
        assertThat(BankAccessController.describeType(psd2)).isEqualTo("PSD2 · Freigabe bis 01.06.2027");
        psd2.setPsd2ValidUntil(java.time.LocalDateTime.now().minusDays(1));
        assertThat(BankAccessController.describeType(psd2)).isEqualTo("PSD2 · Freigabe nötig");
        psd2.setPsd2ValidUntil(java.time.LocalDateTime.of(2027, 6, 1, 12, 0));
        psd2.setPsd2SessionId(null);
        assertThat(BankAccessController.describeType(psd2)).isEqualTo("PSD2 · Freigabe nötig");
    }
}
