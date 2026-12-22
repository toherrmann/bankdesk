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
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.structures.Konto;

import java.nio.charset.StandardCharsets;

/**
 * Empfangsquittung (HKQTG) als Glied einer Kette im selben Dialog: meldet der {@link StatementChain}, ob die Bank sie
 * angenommen hat, und liefert über {@link #redo()} den nächsten Abruf ({@link GVKontoauszugKette}) oder die nächste
 * Quittung als weitere Nachricht im selben Dialog.
 *
 * <p>Änderung gegenüber hbci4j: nur {@link #redo()} und die Konstruktoren mit Kette; sonst wie {@link GVReceipt}.
 */
public class GVQuittungKette extends GVReceipt {

    private final StatementChain chain;
    private final Konto account;
    private final byte[] receipt;
    private boolean reported;

    /** Für {@code HBCIHandler.newJob("QuittungKette")}; ohne Kette wie {@link GVReceipt}. */
    public GVQuittungKette(HBCIHandler handler) {
        this(handler, null, null, null);
    }

    /**
     * @param receipt Quittung, wie die Bank sie geliefert hat (Bytes in {@code Comm.ENCODING}, ISO-8859-1)
     */
    public GVQuittungKette(HBCIHandler handler, StatementChain chain, Konto account, byte[] receipt) {
        super(handler);
        this.chain = chain;
        this.account = account;
        this.receipt = receipt;
        if (receipt != null) {
            setParam("receipt", new String(receipt, StandardCharsets.ISO_8859_1));
        }
    }

    @Override
    public HBCIJobImpl redo() {
        HBCIJobImpl next = super.redo();
        if (next != null || chain == null || reported) {
            return next;
        }
        reported = true;
        HBCIJobResult result = getJobResult();
        StatementChain.Step step = chain.afterReceipt(receipt, result.isOK(), GVKontoauszugKette.errorText(result));
        return switch (step) {
            case FETCH -> new GVKontoauszugKette(getParentHandler(), chain, account);
            case RECEIPT -> new GVQuittungKette(getParentHandler(), chain, account, chain.nextReceipt());
            case STOP -> null;
        };
    }
}
