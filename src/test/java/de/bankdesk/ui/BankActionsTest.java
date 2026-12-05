package de.bankdesk.ui;

import de.bankdesk.TestData;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountSyncService;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.PinRequiredException;
import de.bankdesk.service.SyncSummary;
import de.bankdesk.service.TransferService;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ablauf mit gespeicherter PIN: zuerst ohne Dialog, bei fehlender oder abgelehnter PIN Dialog und
 * neuer Versuch mit der eingegebenen PIN. Echter {@link BankTaskRunner}, Services als Mocks.
 */
@ExtendWith(ApplicationExtension.class)
class BankActionsTest {

    private static final SyncSummary OK = new SyncSummary(1, 0, 0, List.of());

    private final BankAccessService accessService = mock(BankAccessService.class);
    private final AccountSyncService syncService = mock(AccountSyncService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final BankTaskRunner runner = new BankTaskRunner();
    private final StatusInfo statusInfo = new StatusInfo();
    private BankActions actions;
    private BankAccess access;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        access = TestData.access("Testbank");
        access.setId(7L);
        when(accessService.find(7L)).thenReturn(Optional.of(access));
        when(accessService.canStorePin()).thenReturn(true);
        actions = new BankActions(accessService, mock(AccountService.class), syncService,
                mock(TransferService.class), runner, dialogs, statusInfo);
        stage.show();
    }

    private void synchronize(FxRobot robot) {
        robot.interact(() -> actions.synchronize(stage, 7L, false, () -> { }));
    }

    private static void waitUntilIdle(BankTaskRunner runner) throws Exception {
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> !runner.isRunning());
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void mitGespeicherterPinKommtKeinDialog(FxRobot robot) throws Exception {
        when(syncService.synchronize(anyLong(), any(), anyBoolean())).thenReturn(OK);

        synchronize(robot);
        waitUntilIdle(runner);

        ArgumentCaptor<PinEntry> entry = ArgumentCaptor.forClass(PinEntry.class);
        verify(syncService).synchronize(eq(7L), entry.capture(), eq(false));
        assertThat(entry.getValue().pin()).isNull();
        verify(dialogs, never()).askPin(any(), any(), any(), anyBoolean());
        assertThat(statusInfo.getMessage().text()).contains("Abruf abgeschlossen");
    }

    @Test
    void ohneGespeichertePinFragtDerDialogUndStartetNeu(FxRobot robot) throws Exception {
        when(syncService.synchronize(anyLong(), any(), anyBoolean()))
                .thenThrow(new PinRequiredException())
                .thenReturn(OK);
        PinEntry entered = new PinEntry("1234".toCharArray(), true);
        when(dialogs.askPin(any(), eq(access), isNull(), eq(true))).thenReturn(Optional.of(entered));

        synchronize(robot);
        verify(syncService, timeout(5000).times(2)).synchronize(anyLong(), any(), anyBoolean());
        waitUntilIdle(runner);

        ArgumentCaptor<PinEntry> entries = ArgumentCaptor.forClass(PinEntry.class);
        verify(syncService, times(2)).synchronize(eq(7L), entries.capture(), eq(false));
        assertThat(entries.getAllValues().get(1)).isSameAs(entered);
        assertThat(statusInfo.getMessage().text()).contains("Abruf abgeschlossen");
    }

    @Test
    void abgelehntePinFuehrtZumDialogMitHinweisUndNieZuEinemZweitenVersuchOhneEingabe(FxRobot robot)
            throws Exception {
        when(syncService.synchronize(anyLong(), any(), anyBoolean()))
                .thenThrow(new WrongPinException("Die gespeicherte PIN wurde abgelehnt und gelöscht."));
        when(dialogs.askPin(any(), any(), any(), anyBoolean())).thenReturn(Optional.empty());

        synchronize(robot);
        verify(dialogs, timeout(5000)).askPin(any(), eq(access),
                eq("Die gespeicherte PIN wurde abgelehnt und gelöscht."), eq(true));
        waitUntilIdle(runner);

        verify(syncService, times(1)).synchronize(anyLong(), any(), anyBoolean());
        assertThat(runner.statusProperty().get()).isEqualTo("Abgebrochen.");
    }
}
