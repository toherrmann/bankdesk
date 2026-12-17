/**********************************************************************
 *
 * SPDX-License-Identifier: LGPL-2.1-or-later
 *
 * Erweiterung von HBCI4Java (hbci4j) für BankDesk, abgeleitet von org.kapott.hbci.rewrite.Rewrite aus hbci4j 4.1.18.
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
