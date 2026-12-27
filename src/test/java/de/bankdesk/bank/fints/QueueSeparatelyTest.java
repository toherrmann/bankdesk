package de.bankdesk.bank.fints;

import org.junit.jupiter.api.Test;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.manager.HBCIHandler;
import org.mockito.InOrder;

import java.util.List;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Bug 9: Aufträge, die eine TAN brauchen können, kommen je in eine eigene Nachricht, damit hbci4j ihre HKTAN nicht
 * in eine Nachricht legt (die Deutsche Bank entwertet sonst jede vorige Freigabe).
 */
class QueueSeparatelyTest {

    private final HBCIHandler handle = mock(HBCIHandler.class);
    private final HBCIJob<?> konto = mock(HBCIJob.class);
    private final HBCIJob<?> karte1 = mock(HBCIJob.class);
    private final HBCIJob<?> karte2 = mock(HBCIJob.class);

    @Test
    void jederAuftragInEigenerNachrichtNachDenUebrigen() {
        FinTsBankConnector.queueSeparately(handle, List.of(konto, karte1, karte2), true);

        InOrder order = inOrder(handle, konto, karte1, karte2);
        order.verify(handle).newMsg();
        order.verify(konto).addToQueue();
        order.verify(handle).newMsg();
        order.verify(karte1).addToQueue();
        order.verify(handle).newMsg();
        order.verify(karte2).addToQueue();
        verify(handle, times(3)).newMsg();
    }

    @Test
    void ohneAndereAuftraegeKeineLeereErsteNachricht() {
        FinTsBankConnector.queueSeparately(handle, List.of(konto, karte1), false);

        InOrder order = inOrder(handle, konto, karte1);
        order.verify(konto).addToQueue();
        order.verify(handle).newMsg();
        order.verify(karte1).addToQueue();
        verify(handle, times(1)).newMsg();
    }

    @Test
    void ohneAuftraegeNichts() {
        FinTsBankConnector.queueSeparately(handle, List.of(), true);

        verify(handle, never()).newMsg();
    }
}
