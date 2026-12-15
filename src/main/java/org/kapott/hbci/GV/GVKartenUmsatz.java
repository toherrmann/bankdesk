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
 * <p>UNGEPRÜFT (Deutsche Bank): Belegung der Kontoverbindung (Kartennummer als Kontonummer, wie in den UPD) und
 * Blättern über den Aufsetzpunkt (3040, {@link #redoAllowed()}).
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
