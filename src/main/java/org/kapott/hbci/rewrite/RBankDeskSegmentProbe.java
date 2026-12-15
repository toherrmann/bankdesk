package org.kapott.hbci.rewrite;

import de.bankdesk.bank.fints.SegmentProbe;
import org.kapott.hbci.manager.MsgGen;

/**
 * hbci4j-Rewriter von BankDesk: ändert nichts an der Nachricht, gibt den Klartext nur an {@link SegmentProbe}
 * weiter. Er liegt im Paket von hbci4j, weil hbci4j Rewriter als {@code org.kapott.hbci.rewrite.R<Name>} lädt
 * (Kernel-Parameter {@code kernel.rewriter}). Eingehängt nur mit {@code bankdesk.fints.segment-probe=true}.
 */
public class RBankDeskSegmentProbe extends Rewrite {

    /** Name in {@code kernel.rewriter}. */
    public static final String NAME = "BankDeskSegmentProbe";

    @Override
    public String incomingClearText(String message, MsgGen gen) {
        try {
            SegmentProbe.inspect(message);
        } catch (RuntimeException e) {
            // Die Diagnose darf den Abruf nie stören.
            org.slf4j.LoggerFactory.getLogger(RBankDeskSegmentProbe.class)
                    .warn("Kartensegment-Diagnose fehlgeschlagen: {}", e.getClass().getSimpleName());
        }
        return message;
    }
}
