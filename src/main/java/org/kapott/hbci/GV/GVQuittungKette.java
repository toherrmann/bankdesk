/**********************************************************************
 *
 * SPDX-License-Identifier: LGPL-2.1-or-later
 *
 * Erweiterung von HBCI4Java (hbci4j) für BankDesk, abgeleitet von GVReceipt aus hbci4j 4.1.18 (Autoren von hbci4j).
 * Copyright (c) 2026 Torsten Herrmann (Änderungen für BankDesk); steht wie hbci4j unter der LGPL 2.1 oder später.
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library (LICENSES/LGPL-2.1.txt); if not, see
 * <https://www.gnu.org/licenses/old-licenses/lgpl-2.1>.
 *
 **********************************************************************/


package org.kapott.hbci.GV;

import de.bankdesk.bank.fints.StatementChain;
import de.bankdesk.bank.fints.StatementChainSequence;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.HBCIHandler;

import java.nio.charset.StandardCharsets;

/**
 * Empfangsquittung (HKQTG) als Glied einer Kette im selben Dialog: meldet der {@link StatementChain}, ob die Bank sie
 * angenommen hat, und liefert über {@link #redo()} den nächsten Abruf ({@link GVKontoauszugKette}), die nächste
 * Quittung oder den ersten Abruf des nächsten Kontos der {@link StatementChainSequence} als weitere Nachricht im
 * selben Dialog.
 *
 * <p>Änderung gegenüber hbci4j: nur {@link #redo()} und die Konstruktoren mit Abfolge; sonst wie {@link GVReceipt}.
 */
public class GVQuittungKette extends GVReceipt {

    private final StatementChainSequence sequence;
    private final StatementChainSequence.Link link;
    private final byte[] receipt;
    private boolean reported;

    /** Für {@code HBCIHandler.newJob("QuittungKette")}; ohne Abfolge wie {@link GVReceipt}. */
    public GVQuittungKette(HBCIHandler handler) {
        this(handler, null, null, null);
    }

    /**
     * @param link    Konto, zu dessen Kette die Quittung gehört
     * @param receipt Quittung, wie die Bank sie geliefert hat (Bytes in {@code Comm.ENCODING}, ISO-8859-1)
     */
    public GVQuittungKette(HBCIHandler handler, StatementChainSequence sequence, StatementChainSequence.Link link,
                           byte[] receipt) {
        super(handler);
        this.sequence = sequence;
        this.link = link;
        this.receipt = receipt;
        if (receipt != null) {
            setParam("receipt", new String(receipt, StandardCharsets.ISO_8859_1));
        }
    }

    @Override
    public HBCIJobImpl redo() {
        HBCIJobImpl next = super.redo();
        if (next != null || link == null || reported) {
            return next;
        }
        reported = true;
        HBCIJobResult result = getJobResult();
        StatementChain.Step step = link.chain().afterReceipt(receipt, result.isOK(),
                GVKontoauszugKette.errorText(result));
        return GVKontoauszugKette.follow(getParentHandler(), sequence, link, step);
    }
}
