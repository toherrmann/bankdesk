package de.bankdesk.ui;

import de.bankdesk.TestData;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountSyncService;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.PinRequiredException;
import de.bankdesk.service.Psd2AuthorizationService;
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
import static org.mockito.ArgumentMatchers.same;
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
    private final Psd2AuthorizationService psd2Authorization = mock(Psd2AuthorizationService.class);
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
                mock(TransferService.class), mock(de.bankdesk.service.StandingOrderService.class),
                mock(de.bankdesk.service.StatementService.class), psd2Authorization, runner, dialogs, statusInfo);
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

    // ---- PSD2-Freigabe ---------------------------------------------------------------------

    @Test
    void ohneFreigabeWirdSieEingeholtUndDerAbrufWiederholt(FxRobot robot) throws Exception {
        access.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        when(syncService.synchronize(anyLong(), any(), anyBoolean()))
                .thenThrow(new de.bankdesk.bank.psd2.ConsentRequiredException("Freigabe nötig"))
                .thenReturn(OK);
        when(psd2Authorization.authorize(7L)).thenReturn(java.time.LocalDateTime.of(2027, 6, 1, 12, 0));

        synchronize(robot);
        verify(syncService, timeout(5000).times(2)).synchronize(anyLong(), any(), anyBoolean());
        waitUntilIdle(runner);

        verify(psd2Authorization).authorize(7L);
        verify(dialogs, never()).askPin(any(), any(), any(), anyBoolean());
        assertThat(statusInfo.getMessage().text()).contains("Abruf abgeschlossen");
    }

    @Test
    void abgebrocheneFreigabeWiederholtNichts(FxRobot robot) throws Exception {
        access.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        when(syncService.synchronize(anyLong(), any(), anyBoolean()))
                .thenThrow(new de.bankdesk.bank.psd2.ConsentRequiredException("Freigabe nötig"));
        when(psd2Authorization.authorize(7L)).thenThrow(new de.bankdesk.bank.UserCancelledException());

        synchronize(robot);
        verify(psd2Authorization, timeout(5000)).authorize(7L);
        waitUntilIdle(runner);

        verify(syncService, times(1)).synchronize(anyLong(), any(), anyBoolean());
        assertThat(runner.statusProperty().get()).isEqualTo("Abgebrochen.");
    }

    // ---- Kontenrundruf ----------------------------------------------------------------------

    private BankAccess access(long id, String name) {
        BankAccess other = TestData.access(name);
        other.setId(id);
        when(accessService.find(id)).thenReturn(Optional.of(other));
        return other;
    }

    private java.util.concurrent.atomic.AtomicInteger roundCall(FxRobot robot) throws Exception {
        java.util.concurrent.atomic.AtomicInteger finished = new java.util.concurrent.atomic.AtomicInteger();
        robot.interact(() -> actions.synchronizeAll(stage, finished::incrementAndGet));
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () -> finished.get() > 0);
        WaitForAsyncUtils.waitForFxEvents();
        return finished;
    }

    /** Die Zusammenfassung, die am Ende des Rundrufs als Dialog erscheint. */
    private RoundCallReport report() {
        ArgumentCaptor<RoundCallReport> report = ArgumentCaptor.forClass(RoundCallReport.class);
        verify(dialogs, timeout(5000)).showRoundCall(same(stage), report.capture());
        return report.getValue();
    }

    @Test
    void kontenrundrufRuftAlleZugaengeNacheinanderAbUndFasstZusammen(FxRobot robot) throws Exception {
        BankAccess second = access(8L, "Zweitbank");
        BankAccess third = access(9L, "Drittbank");
        when(accessService.findAll()).thenReturn(List.of(access, second, third));
        when(syncService.synchronize(anyLong(), any(), anyBoolean())).thenReturn(new SyncSummary(2, 0, 3, List.of()));

        java.util.concurrent.atomic.AtomicInteger finished = roundCall(robot);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(syncService);
        order.verify(syncService).synchronize(eq(7L), any(), eq(true));
        order.verify(syncService).synchronize(eq(8L), any(), eq(true));
        order.verify(syncService).synchronize(eq(9L), any(), eq(true));
        assertThat(finished.get()).isEqualTo(1);
        RoundCallReport report = report();
        assertThat(report.outcomes()).extracting(RoundCallReport.AccessOutcome::accessName)
                .containsExactly("Testbank", "Zweitbank", "Drittbank");
        assertThat(report.hasProblems()).isFalse();
        assertThat(report.headline()).isEqualTo("3 von 3 Bank-Zugängen abgerufen: 6 Konten, 9 neue Umsätze.");
        // Ergebnis im Dialog, nicht in der Statusleiste
        assertThat(statusInfo.getMessage()).isNull();
    }

    @Test
    void fehlerBeiEinemZugangBrichtDenRundrufNichtAb(FxRobot robot) throws Exception {
        BankAccess second = access(8L, "Zweitbank");
        BankAccess third = access(9L, "Drittbank");
        when(accessService.findAll()).thenReturn(List.of(access, second, third));
        when(syncService.synchronize(anyLong(), any(), anyBoolean())).thenReturn(OK);
        when(syncService.synchronize(eq(8L), any(), anyBoolean())).thenThrow(new IllegalStateException("Bank nicht erreichbar"));

        java.util.concurrent.atomic.AtomicInteger finished = roundCall(robot);

        verify(syncService).synchronize(eq(9L), any(), eq(true));
        assertThat(finished.get()).isEqualTo(1);
        RoundCallReport report = report();
        assertThat(report.hasProblems()).isTrue();
        assertThat(report.headline()).startsWith("2 von 3");
        assertThat(report.messages()).containsExactly("„Zweitbank“: fehlgeschlagen – Bank nicht erreichbar");
        // Kein einzelner Fehlerdialog des Runners: der Fehler steht in der Zusammenfassung
        assertThat(javafx.stage.Window.getWindows()).allMatch(w -> w == stage || !w.isShowing());
    }

    @Test
    void imRundrufWirdKeineFreigabeGestartet(FxRobot robot) throws Exception {
        BankAccess second = access(8L, "ING Geschäft");
        second.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        when(accessService.findAll()).thenReturn(List.of(access, second));
        when(syncService.synchronize(anyLong(), any(), anyBoolean())).thenReturn(OK);
        when(syncService.synchronize(eq(8L), any(), anyBoolean()))
                .thenThrow(new de.bankdesk.bank.psd2.ConsentRequiredException("Freigabe nötig"));

        roundCall(robot);

        verify(psd2Authorization, never()).authorize(anyLong());
        assertThat(report().messages())
                .containsExactly("„ING Geschäft“: fehlgeschlagen – Freigabe bei der Bank nötig – Zugang einzeln abrufen.");
    }

    @Test
    void pinAbfrageImRundrufWartetUndAbbruchUeberspringtDenZugang(FxRobot robot) throws Exception {
        BankAccess second = access(8L, "Zweitbank");
        when(accessService.findAll()).thenReturn(List.of(access, second));
        when(syncService.synchronize(eq(7L), any(), anyBoolean()))
                .thenThrow(new PinRequiredException())
                .thenReturn(OK);
        when(syncService.synchronize(eq(8L), any(), anyBoolean())).thenThrow(new PinRequiredException());
        PinEntry entered = new PinEntry("1234".toCharArray(), false);
        when(dialogs.askPin(any(), eq(access), isNull(), anyBoolean())).thenReturn(Optional.of(entered));
        when(dialogs.askPin(any(), eq(second), isNull(), anyBoolean())).thenReturn(Optional.empty());

        java.util.concurrent.atomic.AtomicInteger finished = roundCall(robot);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(syncService, dialogs);
        order.verify(syncService).synchronize(eq(7L), any(), eq(true));
        order.verify(dialogs).askPin(any(), eq(access), isNull(), anyBoolean());
        order.verify(syncService).synchronize(eq(7L), same(entered), eq(true));
        order.verify(syncService).synchronize(eq(8L), any(), eq(true));
        order.verify(dialogs).askPin(any(), eq(second), isNull(), anyBoolean());
        verify(syncService, times(1)).synchronize(eq(8L), any(), anyBoolean());
        assertThat(finished.get()).isEqualTo(1);
        RoundCallReport report = report();
        assertThat(report.headline()).startsWith("1 von 2");
        assertThat(report.messages()).containsExactly("„Zweitbank“: abgebrochen");
    }

    @Test
    void ohneZugaengeKeinRundruf(FxRobot robot) {
        when(accessService.findAll()).thenReturn(List.of());

        robot.interact(() -> actions.synchronizeAll(stage, () -> { }));

        verify(syncService, never()).synchronize(anyLong(), any(), anyBoolean());
        assertThat(statusInfo.getMessage().text()).contains("Keine Bank-Zugänge");
    }

    @Test
    void onFinishedLaeuftNachPinAbfrageNurEinmal(FxRobot robot) throws Exception {
        when(syncService.synchronize(anyLong(), any(), anyBoolean()))
                .thenThrow(new PinRequiredException())
                .thenReturn(OK);
        when(dialogs.askPin(any(), eq(access), isNull(), anyBoolean()))
                .thenReturn(Optional.of(new PinEntry("1234".toCharArray(), false)));
        java.util.concurrent.atomic.AtomicInteger finished = new java.util.concurrent.atomic.AtomicInteger();

        robot.interact(() -> actions.synchronize(stage, 7L, false, finished::incrementAndGet));
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () -> finished.get() > 0);
        waitUntilIdle(runner);

        assertThat(finished.get()).isEqualTo(1);
        verify(syncService, times(2)).synchronize(anyLong(), any(), anyBoolean());
    }

    // ---- Umsatzhistorie neu abrufen ---------------------------------------------------------

    private static final de.bankdesk.service.AccountView GIRO = new de.bankdesk.service.AccountView(3L, 7L,
            "Testbank", "Girokonto", "Girokonto", "DE40123456780000123456", null, "EUR", null, null, null, null,
            null, null);

    @Test
    void umsatzhistorieNeuAbrufenNachRueckfrage(FxRobot robot) throws Exception {
        when(dialogs.confirm(any(), any(), any(), any())).thenReturn(true);
        when(syncService.synchronize(anyLong(), any(), anyBoolean())).thenReturn(OK);

        robot.interact(() -> actions.refetchHistory(stage, GIRO, () -> { }));
        verify(syncService, timeout(5000)).synchronize(eq(7L), any(), eq(true));
        waitUntilIdle(runner);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(syncService);
        order.verify(syncService).requestFullHistory(3L);
        order.verify(syncService).synchronize(eq(7L), any(), eq(true));
    }

    @Test
    void umsatzhistorieOhneBestaetigungUnveraendert(FxRobot robot) {
        when(dialogs.confirm(any(), any(), any(), any())).thenReturn(false);

        robot.interact(() -> actions.refetchHistory(stage, GIRO, () -> { }));

        verify(syncService, never()).requestFullHistory(anyLong());
        verify(syncService, never()).synchronize(anyLong(), any(), anyBoolean());
    }
}
