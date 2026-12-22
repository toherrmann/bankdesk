/**********************************************************************
 *
 * SPDX-License-Identifier: LGPL-2.1-or-later
 *
 * Erweiterung von HBCI4Java (hbci4j) für BankDesk, abgeleitet von GVKontoauszug aus hbci4j 4.1.18 (Copyright Stefan Palme u. a.).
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
import org.kapott.hbci.GV_Result.GVRKontoauszug;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.structures.Konto;

/**
 * Kontoauszug (HKEKA) als Glied einer Kette im selben Dialog: Nach der Antwort (und allen Folgeseiten bei 3040)
 * meldet der Job die Auszüge an {@link StatementChain} und liefert über {@link #redo()} die Quittung des neuen
 * Auszugs ({@link GVQuittungKette}) als nächste Nachricht. hbci4j hängt den Job aus {@code redo()} als weitere
 * Nachricht im selben Dialog an ({@code HBCIDialog.doJobs}); die Bank verlangt deshalb nur die TAN des
 * Dialogaufbaus. Lowlevel-Name und Syntax wie {@link GVKontoauszug} ({@code Kontoauszug}).
 *
 * <p>Änderung gegenüber hbci4j: nur {@link #redo()} und die Konstruktoren mit Kette; Abruf und Auswertung wie
 * {@link GVKontoauszug}. GEPRÜFT (Commerzbank, 22.12.2026): siehe {@link StatementChain}.
 */
public class GVKontoauszugKette extends GVKontoauszug {

    /** Format 3 = PDF. */
    static final String FORMAT_PDF = "3";

    private final StatementChain chain;
    private final Konto account;
    private boolean reported;

    /** Für {@code HBCIHandler.newJob("KontoauszugKette")}; ohne Kette wie {@link GVKontoauszug}. */
    public GVKontoauszugKette(HBCIHandler handler) {
        this(handler, null, null);
    }

    /**
     * @param chain   Ablauf, an den das Ergebnis geht
     * @param account Konto des Abrufs (aus dem Passport)
     */
    public GVKontoauszugKette(HBCIHandler handler, StatementChain chain, Konto account) {
        super(handler);
        this.chain = chain;
        this.account = account;
        if (account != null) {
            setParam("my", account);
            setParam("format", FORMAT_PDF);
        }
    }

    @Override
    public HBCIJobImpl redo() {
        HBCIJobImpl next = super.redo(); // Folgeseite (3040) oder Wiederholung mit HKTAN (9075)
        if (next != null || chain == null || reported) {
            return next;
        }
        reported = true;
        HBCIJobResult result = getJobResult();
        StatementChain.Step step = chain.afterStatement(((GVRKontoauszug) result).getEntries(), result.isOK(),
                errorText(result));
        return step == StatementChain.Step.RECEIPT
                ? new GVQuittungKette(getParentHandler(), chain, account, chain.nextReceipt()) : null;
    }

    static String errorText(HBCIJobResult result) {
        if (result.getJobStatus() != null && !result.getJobStatus().getErrorString().isBlank()) {
            return result.getJobStatus().getErrorString();
        }
        return result.getGlobStatus() == null ? null : result.getGlobStatus().getErrorString();
    }
}
