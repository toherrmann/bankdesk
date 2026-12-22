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
import de.bankdesk.bank.fints.StatementChainSequence;
import org.kapott.hbci.GV_Result.GVRKontoauszug;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.manager.HBCIHandler;

/**
 * Kontoauszug (HKEKA) als Glied einer Kette im selben Dialog: Nach der Antwort (und allen Folgeseiten bei 3040)
 * meldet der Job die Auszüge an {@link StatementChain} und liefert über {@link #redo()} die Quittung des neuen
 * Auszugs ({@link GVQuittungKette}) als nächste Nachricht; ist die Kette des Kontos fertig, den ersten Abruf des
 * nächsten Kontos der {@link StatementChainSequence} (HKEKA oder HKEKP, {@link #fetch}). hbci4j hängt den Job aus {@code redo()} als weitere Nachricht im
 * selben Dialog an ({@code HBCIDialog.doJobs}); die Bank verlangt deshalb nur die TAN des Dialogaufbaus.
 * Lowlevel-Name und Syntax wie {@link GVKontoauszug} ({@code Kontoauszug}).
 *
 * <p>Änderung gegenüber hbci4j: nur {@link #redo()} und die Konstruktoren mit Abfolge; Abruf und Auswertung wie
 * {@link GVKontoauszug}. GEPRÜFT (Commerzbank, 22.12.2026) für ein Konto: siehe {@link StatementChain}.
 */
public class GVKontoauszugKette extends GVKontoauszug {

    /** Format 3 = PDF. */
    static final String FORMAT_PDF = "3";

    private final StatementChainSequence sequence;
    private final StatementChainSequence.Link link;
    private boolean reported;

    /** Für {@code HBCIHandler.newJob("KontoauszugKette")}; ohne Abfolge wie {@link GVKontoauszug}. */
    public GVKontoauszugKette(HBCIHandler handler) {
        this(handler, null);
    }

    /** Abruf für das aktuelle Konto der Abfolge. */
    public GVKontoauszugKette(HBCIHandler handler, StatementChainSequence sequence) {
        super(handler);
        this.sequence = sequence;
        this.link = sequence == null ? null : sequence.current();
        if (link != null) {
            setParam("my", link.account());
            setParam("format", FORMAT_PDF);
        }
    }

    @Override
    public HBCIJobImpl redo() {
        HBCIJobImpl next = super.redo(); // Folgeseite (3040) oder Wiederholung mit HKTAN (9075)
        if (next != null || link == null || reported) {
            return next;
        }
        reported = true;
        HBCIJobResult result = getJobResult();
        link.recordResult(result);
        StatementChain.Step step = link.chain().afterStatement(((GVRKontoauszug) result).getEntries(),
                result.isOK(), errorText(result));
        return follow(getParentHandler(), sequence, link, step);
    }

    /** Nächster Job nach einem Schritt der Kette: Quittung, Abruf, oder das nächste Konto der Abfolge. */
    static HBCIJobImpl follow(HBCIHandler handler, StatementChainSequence sequence, StatementChainSequence.Link link,
                              StatementChain.Step step) {
        return switch (step) {
            case RECEIPT -> new GVQuittungKette(handler, sequence, link, link.chain().nextReceipt());
            case FETCH -> fetch(handler, sequence);
            case STOP -> sequence.advance() == null ? null : fetch(handler, sequence);
        };
    }

    /** Abruf für das aktuelle Konto der Abfolge: HKEKP oder HKEKA. */
    public static HBCIJobImpl fetch(HBCIHandler handler, StatementChainSequence sequence) {
        return sequence.current().pdfJob() ? new GVKontoauszugPdfKette(handler, sequence)
                : new GVKontoauszugKette(handler, sequence);
    }

    static String errorText(HBCIJobResult result) {
        if (result.getJobStatus() != null && !result.getJobStatus().getErrorString().isBlank()) {
            return result.getJobStatus().getErrorString();
        }
        return result.getGlobStatus() == null ? null : result.getGlobStatus().getErrorString();
    }
}
