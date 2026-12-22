/**********************************************************************
 *
 * SPDX-License-Identifier: LGPL-2.1-or-later
 *
 * Erweiterung von HBCI4Java (hbci4j) für BankDesk, abgeleitet von GVKontoauszugPdf aus hbci4j 4.1.18 (Copyright Olaf Willuhn).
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
 * Kontoauszug als PDF (HKEKP, DKB) als Glied einer Kette im selben Dialog: Nach der Antwort (und allen Folgeseiten
 * bei 3040) meldet der Job die Auszüge an {@link StatementChain} und liefert über {@link #redo()} deren Quittungen
 * ({@link GVQuittungKette}) als weitere Nachrichten im selben Dialog, danach das nächste Konto der
 * {@link StatementChainSequence}. Anders als bei HKEKA folgt kein erneuter Abruf, weil die Bank alle Auszüge auf
 * einmal liefert. Lowlevel-Name und Syntax wie {@link GVKontoauszugPdf} ({@code KontoauszugPdf}).
 *
 * <p>Änderung gegenüber hbci4j: nur {@link #redo()} und die Konstruktoren mit Abfolge; Abruf und Auswertung wie
 * {@link GVKontoauszugPdf}. GEPRÜFT (DKB, 22.12.2026): Die Bank nimmt die Quittungen im selben Dialog an (1 Abruf,
 * 3 Quittungen, ein Durchgang statt vorher zwei).
 */
public class GVKontoauszugPdfKette extends GVKontoauszugPdf {

    private final StatementChainSequence sequence;
    private final StatementChainSequence.Link link;
    private boolean reported;

    /** Für {@code HBCIHandler.newJob("KontoauszugPdfKette")}; ohne Abfolge wie {@link GVKontoauszugPdf}. */
    public GVKontoauszugPdfKette(HBCIHandler handler) {
        this(handler, null);
    }

    /** Abruf für das aktuelle Konto der Abfolge. */
    public GVKontoauszugPdfKette(HBCIHandler handler, StatementChainSequence sequence) {
        super(handler);
        this.sequence = sequence;
        this.link = sequence == null ? null : sequence.current();
        if (link != null) {
            setParam("my", link.account());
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
                result.isOK(), GVKontoauszugKette.errorText(result));
        return GVKontoauszugKette.follow(getParentHandler(), sequence, link, step);
    }
}
