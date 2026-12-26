package de.bankdesk.bank.fints;

import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.PayeeCheck;
import de.bankdesk.bank.TanContext;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import org.junit.jupiter.api.Test;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.passport.AbstractPinTanPassport;
import org.kapott.hbci.passport.HBCIPassportInternal;
import org.kapott.hbci.callback.HBCICallback;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Prüft die Antworten des Callbacks ohne Bankverbindung. */
class BankDeskHbciCallbackTest {

    private final List<List<BankInteraction.Choice>> offered = new ArrayList<>();
    private Optional<BankInteraction.Choice> answer = Optional.empty();
    private boolean decoupledConfirmed = true;

    private final BankInteraction interaction = new BankInteraction() {
        @Override public Optional<Choice> choose(TanContext context, String title, String message, List<Choice> options) {
            offered.add(options);
            return answer;
        }
        @Override public Optional<String> askTan(TanContext context, String challenge) { return Optional.of("1"); }
        @Override public Optional<String> askPhotoTan(TanContext context, String challenge, byte[] image) { return Optional.of("1"); }
        @Override public boolean confirmPayee(PayeeCheck check) { return true; }
        @Override public boolean confirmDecoupled(TanContext context, String message) { return decoupledConfirmed; }
    };

    private BankDeskHbciCallback callback(String preferredTanMethod, boolean transfer) {
        return new BankDeskHbciCallback(new BankLogin("12345678", "kunde", "pin".toCharArray(), preferredTanMethod),
                interaction, transfer);
    }

    private static String call(BankDeskHbciCallback callback, int reason, String data) {
        StringBuffer buffer = new StringBuffer(data);
        callback.callback(null, reason, "", 0, buffer);
        return buffer.toString();
    }

    @Test
    void liefertZugangsdaten() {
        BankDeskHbciCallback callback = callback(null, false);

        assertThat(call(callback, HBCICallback.NEED_PT_PIN, "")).isEqualTo("pin");
        assertThat(call(callback, HBCICallback.NEED_BLZ, "")).isEqualTo("12345678");
        assertThat(call(callback, HBCICallback.NEED_USERID, "")).isEqualTo("kunde");
    }

    @Test
    void tanDialogKenntZugangUndVerfahren() {
        BankDeskHbciCallback callback = new BankDeskHbciCallback(
                new BankLogin("12345678", "kunde", "pin".toCharArray(), "902", "Commerzbank privat"), interaction, false);

        assertThat(callback.context()).isEqualTo(new TanContext("Commerzbank privat", "12345678", null));
        call(callback, HBCICallback.NEED_PT_SECMECH, "900:iTAN|902:photoTAN-Verfahren");

        assertThat(callback.context())
                .isEqualTo(new TanContext("Commerzbank privat", "12345678", "photoTAN-Verfahren"));
        assertThat(callback.context().toString()).doesNotContain("kunde").doesNotContain("pin");
    }

    @Test
    void bevorzugtesTanVerfahrenWirdOhneRueckfrageGenommen() {
        BankDeskHbciCallback callback = callback("942", false);

        assertThat(call(callback, HBCICallback.NEED_PT_SECMECH, "940:SMS-TAN|942:pushTAN")).isEqualTo("942");
        assertThat(offered).isEmpty();
        assertThat(callback.chosenTanMethod()).isEqualTo("942");
    }

    @Test
    void fragtNachTanVerfahrenWennBevorzugtesFehlt() {
        BankDeskHbciCallback callback = callback("999", false);
        answer = Optional.of(new BankInteraction.Choice("940", "SMS-TAN"));

        assertThat(call(callback, HBCICallback.NEED_PT_SECMECH, "940:SMS-TAN|942:pushTAN")).isEqualTo("940");
        assertThat(offered).singleElement().asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .hasSize(2);
        assertThat(callback.chosenTanMethod()).isEqualTo("940");
    }

    @Test
    void abbruchDerAuswahlBrichtSitzungAb() {
        BankDeskHbciCallback callback = callback(null, false);

        assertThatThrownBy(() -> call(callback, HBCICallback.NEED_PT_SECMECH, "940:SMS-TAN|942:pushTAN"))
                .isInstanceOf(UserCancelledException.class);
    }

    @Test
    void empfaengerpruefungWirdBeiAbrufenNieBestaetigt() {
        assertThat(call(callback(null, false), HBCICallback.HAVE_VOP_RESULT, "")).isEqualTo("false");
    }

    @Test
    void decoupledAbbruchBrichtSitzungAb() {
        decoupledConfirmed = false;

        assertThatThrownBy(() -> call(callback(null, false), HBCICallback.NEED_PT_DECOUPLED, ""))
                .isInstanceOf(UserCancelledException.class);
    }

    @Test
    void reichtNurFehlerUndWarnungenWeiter() {
        assertThat(BankDeskHbciCallback.shouldLog("Fehler", 1)).isTrue();
        assertThat(BankDeskHbciCallback.shouldLog("Warnung", 2)).isTrue();
        assertThat(BankDeskHbciCallback.shouldLog("Info", 3)).isFalse();
        assertThat(BankDeskHbciCallback.shouldLog("Protokoll", 5)).isFalse();
    }

    @Test
    void unterdrueckWarnungMitNachrichtendaten() {
        // Enthält z. B. Produktregistrierung und Kundensystem-ID im Klartext (Testwerte)
        assertThat(BankDeskHbciCallback.shouldLog("could not insert the following user-defined data into message: "
                + "DialogInitSCA.ProcPrep.prodName=TESTPRODUKT", 2)).isFalse();
        assertThat(BankDeskHbciCallback.shouldLog(null, 2)).isFalse();
    }

    @Test
    void sendetEineAbgelehntePinNieEinZweitesMal() {
        BankDeskHbciCallback callback = callback(null, false);
        assertThat(call(callback, HBCICallback.NEED_PT_PIN, "")).isEqualTo("pin");

        call(callback, HBCICallback.WRONG_PIN, "");

        assertThat(callback.pinRejected()).isTrue();
        assertThatThrownBy(() -> call(callback, HBCICallback.NEED_PT_PIN, ""))
                .isInstanceOf(WrongPinException.class)
                .hasMessage(FinTsBankConnector.PIN_REJECTED);
    }

    @Test
    void zaehltTanAbfragenUndMerktSichDenZusammenhang() {
        BankDeskHbciCallback callback = callback(null, true);
        HBCIJob transfer = org.mockito.Mockito.mock(HBCIJob.class);
        org.mockito.Mockito.when(transfer.getName()).thenReturn("UebSEPA");

        callback.status(null, HBCICallback.STATUS_DIALOG_INIT, (Object[]) null);
        callback.status(null, HBCICallback.STATUS_MSG_CREATE, new Object[] {"DialogInitSCA"});
        call(callback, HBCICallback.NEED_PT_TAN, "");
        callback.status(null, HBCICallback.STATUS_MSG_SEND, (Object[]) null);
        callback.status(null, HBCICallback.STATUS_SEND_TASK, new Object[] {transfer});
        callback.status(null, HBCICallback.STATUS_MSG_CREATE, new Object[] {"CustomMsg"});
        call(callback, HBCICallback.NEED_PT_TAN, "");

        assertThat(callback.tanRequests()).isEqualTo(2);
        assertThat(BankDeskHbciCallback.describe(transfer)).isEqualTo("UebSEPA");
    }

    private static HBCIJobImpl hktan(String process) {
        HBCIJobImpl job = org.mockito.Mockito.mock(HBCIJobImpl.class);
        java.util.Properties params = new java.util.Properties();
        params.setProperty("TAN2Step6.process", process);
        org.mockito.Mockito.when(job.getName()).thenReturn("TAN2Step6");
        org.mockito.Mockito.when(job.getHBCICode()).thenReturn("HKTAN");
        org.mockito.Mockito.when(job.getLowlevelParams()).thenReturn(params);
        return job;
    }

    private static void message(BankDeskHbciCallback callback, HBCIPassportInternal passport, HBCIJob... jobs) {
        for (HBCIJob job : jobs) {
            callback.status(passport, HBCICallback.STATUS_SEND_TASK, new Object[] {job});
        }
        callback.status(passport, HBCICallback.STATUS_MSG_CREATE, new Object[] {"CustomMsg"});
    }

    @Test
    void verwirftVeralteteChallengeWennNachrichtNeuenTanProzessStartet() {
        // Ablauf bei der Commerzbank (07.12.2026): HKVPA + Auftrag + HKTAN Prozess 4 nach der Empfängerprüfung
        BankDeskHbciCallback callback = callback(null, true);
        HBCIPassportInternal passport = org.mockito.Mockito.mock(HBCIPassportInternal.class);
        org.mockito.Mockito.when(passport.getPersistentData(AbstractPinTanPassport.KEY_PD_CHALLENGE))
                .thenReturn("Challenge der ersten Nachricht");

        message(callback, passport, hktan("4"));

        org.mockito.Mockito.verify(passport).setPersistentData(AbstractPinTanPassport.KEY_PD_CHALLENGE, null);
        org.mockito.Mockito.verify(passport).setPersistentData(AbstractPinTanPassport.KEY_PD_HHDUC, null);
        assertThat(BankDeskHbciCallback.describe(hktan("4"))).isEqualTo("TAN2Step6/HKTAN(Prozess 4)");
    }

    @Test
    void behaeltChallengeWennDieNachrichtDieTanSendet() {
        BankDeskHbciCallback callback = callback(null, true);
        HBCIPassportInternal passport = org.mockito.Mockito.mock(HBCIPassportInternal.class);
        org.mockito.Mockito.when(passport.getPersistentData(AbstractPinTanPassport.KEY_PD_CHALLENGE))
                .thenReturn("Challenge");

        message(callback, passport, hktan("2"));
        callback.status(passport, HBCICallback.STATUS_MSG_SEND, (Object[]) null);
        // Dialogaufbau ohne Aufträge: ebenfalls unverändert
        callback.status(passport, HBCICallback.STATUS_MSG_CREATE, new Object[] {"DialogInitSCA"});

        org.mockito.Mockito.verify(passport, org.mockito.Mockito.never())
                .setPersistentData(org.mockito.ArgumentMatchers.eq(AbstractPinTanPassport.KEY_PD_CHALLENGE),
                        org.mockito.ArgumentMatchers.any());
    }

    @Test
    void nachDemSendenGiltDieNaechsteNachrichtNeu() {
        BankDeskHbciCallback callback = callback(null, true);
        HBCIPassportInternal passport = org.mockito.Mockito.mock(HBCIPassportInternal.class);
        org.mockito.Mockito.when(passport.getPersistentData(AbstractPinTanPassport.KEY_PD_CHALLENGE))
                .thenReturn("Challenge");

        message(callback, passport, hktan("4"));
        callback.status(passport, HBCICallback.STATUS_MSG_SEND, (Object[]) null);
        org.mockito.Mockito.clearInvocations(passport);
        message(callback, passport, hktan("2"));

        org.mockito.Mockito.verify(passport, org.mockito.Mockito.never())
                .setPersistentData(org.mockito.ArgumentMatchers.eq(AbstractPinTanPassport.KEY_PD_CHALLENGE),
                        org.mockito.ArgumentMatchers.any());
    }

    // ---- SEPA-Infos beim neuen Passport (Feature 37) -------------------------------------------

    private static org.kapott.hbci.structures.Konto konto(String acctype, String iban) {
        org.kapott.hbci.structures.Konto k = new org.kapott.hbci.structures.Konto();
        k.acctype = acctype;
        k.iban = iban;
        return k;
    }

    /** Erfundene Beispiel-IBAN mit gültiger Prüfziffer. */
    private static final String IBAN = "DE89370400440532013000";

    @org.junit.jupiter.api.Test
    void ibansBekanntWennAlleZahlungsverkehrskontenEineHaben() {
        assertThat(BankDeskHbciCallback.ibansKnown(new org.kapott.hbci.structures.Konto[] {
                konto("1", IBAN), konto("30", null), konto("50", "")})).isTrue();
        assertThat(BankDeskHbciCallback.ibansKnown(new org.kapott.hbci.structures.Konto[] {
                konto(null, IBAN)})).isTrue();
    }

    @org.junit.jupiter.api.Test
    void ibansUnbekanntWennEinKontoKeineHatOderKeinsDa() {
        assertThat(BankDeskHbciCallback.ibansKnown(new org.kapott.hbci.structures.Konto[] {
                konto("1", IBAN), konto("10", null)})).isFalse();
        assertThat(BankDeskHbciCallback.ibansKnown(new org.kapott.hbci.structures.Konto[] {
                konto("1", "DE00370400440532013000")})).isFalse();
        assertThat(BankDeskHbciCallback.ibansKnown(new org.kapott.hbci.structures.Konto[] {
                konto("30", null)})).isFalse();
        assertThat(BankDeskHbciCallback.ibansKnown(null)).isFalse();
    }

    @org.junit.jupiter.api.Test
    void sepaInfoNachDenUpdUebersprungenWennIbansDarin() {
        org.kapott.hbci.passport.HBCIPassport passport = org.mockito.Mockito.mock(org.kapott.hbci.passport.HBCIPassport.class);
        java.util.Properties upd = new java.util.Properties();
        org.mockito.Mockito.when(passport.getUPD()).thenReturn(upd);
        org.mockito.Mockito.when(passport.getAccounts())
                .thenReturn(new org.kapott.hbci.structures.Konto[] {konto("1", IBAN)});

        new BankDeskHbciCallback(null, null, false)
                .status(passport, org.kapott.hbci.callback.HBCICallback.STATUS_INIT_UPD_DONE, null);

        assertThat(upd).containsKey(org.kapott.hbci.manager.HBCIUser.UPD_KEY_FETCH_SEPAINFO);
        org.mockito.Mockito.verify(passport).saveChanges();
    }

    @org.junit.jupiter.api.Test
    void sepaInfoLaeuftWennIbansFehlen() {
        org.kapott.hbci.passport.HBCIPassport passport = org.mockito.Mockito.mock(org.kapott.hbci.passport.HBCIPassport.class);
        java.util.Properties upd = new java.util.Properties();
        org.mockito.Mockito.when(passport.getUPD()).thenReturn(upd);
        org.mockito.Mockito.when(passport.getAccounts())
                .thenReturn(new org.kapott.hbci.structures.Konto[] {konto("1", null)});

        new BankDeskHbciCallback(null, null, false)
                .status(passport, org.kapott.hbci.callback.HBCICallback.STATUS_INIT_UPD_DONE, null);

        assertThat(upd).doesNotContainKey(org.kapott.hbci.manager.HBCIUser.UPD_KEY_FETCH_SEPAINFO);
        org.mockito.Mockito.verify(passport, org.mockito.Mockito.never()).saveChanges();
    }

    @org.junit.jupiter.api.Test
    void bestehenderPassportMitMerkerBleibtUnveraendert() {
        org.kapott.hbci.passport.HBCIPassport passport = org.mockito.Mockito.mock(org.kapott.hbci.passport.HBCIPassport.class);
        java.util.Properties upd = new java.util.Properties();
        upd.setProperty(org.kapott.hbci.manager.HBCIUser.UPD_KEY_FETCH_SEPAINFO, "früher");
        org.mockito.Mockito.when(passport.getUPD()).thenReturn(upd);

        new BankDeskHbciCallback(null, null, false)
                .status(passport, org.kapott.hbci.callback.HBCICallback.STATUS_INIT_UPD_DONE, null);

        assertThat(upd.getProperty(org.kapott.hbci.manager.HBCIUser.UPD_KEY_FETCH_SEPAINFO)).isEqualTo("früher");
        org.mockito.Mockito.verify(passport, org.mockito.Mockito.never()).getAccounts();
        org.mockito.Mockito.verify(passport, org.mockito.Mockito.never()).saveChanges();
    }
}
