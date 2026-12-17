/**********************************************************************
 *
 * SPDX-License-Identifier: LGPL-2.1-or-later
 *
 * Erweiterung von HBCI4Java (hbci4j) für BankDesk, auf Grundlage von GVKreditkartenUmsatz aus hbci4j 4.1.18 (Copyright Franz Bettag u. a.).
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

import de.bankdesk.bank.fints.CardStatementResult;
import org.kapott.hbci.manager.HBCIHandler;
import org.kapott.hbci.manager.LogFilter;
import org.kapott.hbci.status.HBCIMsgStatus;

/**
 * Kreditkartenumsätze nach FinTS G112 (HKKKU/HIKKU, Version 1), die hbci4j noch nicht kennt. Liegt im Paket von
 * hbci4j, weil {@code HBCIHandler.newJob("KartenUmsatz")} die Klasse als {@code org.kapott.hbci.GV.GV<Name>} sucht;
 * die Syntax dazu setzt der Build in eine Kopie von {@code hbci-300.xml} ein ({@code src/main/hbci}).
 * Vorlage: {@code GVKreditkartenUmsatz} (DKKKU) aus hbci4j 4.1.18, LGPL 2.1.
 *
 * <p>GEPRÜFT (Deutsche Bank, 15.12.2026): Die Bank nimmt die Anfrage mit Kontoverbindung aus den UPD (Kartennummer
 * als Kontonummer), Kartennummer und Startdatum an und verlangt eine TAN (BestSign).
 * Je Karte kommt ein HIKKU; eine Anfrage, eine TAN für beide Karten.
 * UNGEPRÜFT: Blättern über den Aufsetzpunkt (3040, {@link #redoAllowed()}); bisher kam alles in einem Segment.
 */
public class GVKartenUmsatz extends HBCIJobImpl<CardStatementResult> {

    public static String getLowlevelName() {
        return "KartenUmsatz";
    }

    public GVKartenUmsatz(HBCIHandler handler) {
        super(handler, getLowlevelName(), new CardStatementResult());

        // Kontoverbindung international; die Deutsche Bank verlangt sie (HIKKUS: needaccount = J).
        addConstraint("my.iban", "KTV.iban", "", LogFilter.FILTER_IDS);
        addConstraint("my.bic", "KTV.bic", "", LogFilter.FILTER_MOST);
        addConstraint("my.number", "KTV.number", "", LogFilter.FILTER_IDS);
        addConstraint("my.subnumber", "KTV.subnumber", "", LogFilter.FILTER_MOST);
        addConstraint("my.country", "KTV.KIK.country", "DE", LogFilter.FILTER_NONE);
        addConstraint("my.blz", "KTV.KIK.blz", "", LogFilter.FILTER_MOST);
        addConstraint("cardnumber", "cardnumber", null, LogFilter.FILTER_IDS);
        addConstraint("cardsubnumber", "cardsubnumber", "", LogFilter.FILTER_MOST);
        addConstraint("startdate", "startdate", "", LogFilter.FILTER_NONE);
        addConstraint("enddate", "enddate", "", LogFilter.FILTER_NONE);
        addConstraint("maxentries", "maxentries", "", LogFilter.FILTER_NONE);
        addConstraint("offset", "offset", "", LogFilter.FILTER_MOST);
    }

    @Override
    protected boolean redoAllowed() {
        return true;
    }

    @Override
    protected void extractResults(HBCIMsgStatus msgstatus, String header, int idx) {
        jobResult.addSegment(msgstatus.getData(), header);
    }
}
