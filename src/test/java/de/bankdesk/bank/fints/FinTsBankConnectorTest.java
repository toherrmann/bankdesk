package de.bankdesk.bank.fints;

import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.WrongPinException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kapott.hbci.GV_Result.GVRKUms;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.structures.Value;
import org.kapott.hbci.structures.Konto;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

/** Prüft die FinTS-Anbindung ohne Bankverbindung (Endpunkt mit .invalid-Domain). */
class FinTsBankConnectorTest {

    @TempDir private Path passportDir;

    private final BankInteraction interaction = mock(BankInteraction.class);

    private FinTsBankConnector connector(String productId) {
        return new FinTsBankConnector(interaction, productId, "0.1", passportDir.toString());
    }

    @Test
    void setztProduktregistrierungAlsKernelParameter() {
        var parameters = connector(" 1234567890ABCDEF ").kernelParameters();

        assertThat(parameters.getProperty("client.product.name")).isEqualTo("1234567890ABCDEF");
        assertThat(parameters.getProperty("client.product.version")).isEqualTo("0.1");
    }

    @Test
    void segmentProbeWirdAnDieRewriterVonHbci4jAngehaengt() {
        FinTsBankConnector connector = connector("");
        assertThat(connector.kernelParameters().getProperty("kernel.rewriter")).isNull();
        assertThat(connector.kernelParameters().getProperty("bpd.maxage.days")).isNull();

        connector.setSegmentProbe(true);

        assertThat(connector.kernelParameters().getProperty("kernel.rewriter"))
                .startsWith("InvalidSegment,")
                .endsWith(",BankDeskSegmentProbe");
        assertThat(connector.kernelParameters().getProperty("bpd.maxage.days")).isEqualTo("-1");
    }

    @Test
    void ohneProduktregistrierungBleibtHbci4jBeiSeinerTestRegistrierung() {
        var parameters = connector("").kernelParameters();

        assertThat(parameters.getProperty("client.product.name")).isNull();
        assertThat(parameters.getProperty("kernel.kernel.xmlpath")).isEqualTo("bankdesk/hbci/");
    }

    @Test
    void unlesbarePassportDateiMeldetHinweisOhneBankverbindung() throws Exception {
        FinTsBankConnector connector = connector("");
        Path passport = connector.passportPath("12345678", "kunde");
        Files.writeString(passport, "kein gültiger Passport");

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(FinTsBankConnector.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs =
                new ch.qos.logback.core.read.ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            BankLogin login = new BankLogin("12345678", "kunde", "falsch".toCharArray(), null);
            assertThatThrownBy(() -> connector.synchronize(login, new BankEndpoint("https://fints.example.invalid/fints"),
                    SyncRequest.accountsAndBalances()))
                    .isInstanceOf(WrongPinException.class)
                    .hasMessage(FinTsBankConnector.PASSPORT_UNREADABLE)
                    .hasNoCause();
        } finally {
            logger.detachAppender(logs);
        }
        assertThat(passport).exists();
        verifyNoInteractions(interaction);
        // Der Dateiname enthält die Benutzerkennung; ins Log gehört nur die BLZ (security.md).
        assertThat(logs.list).extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .anyMatch(m -> m.contains("12345678"))
                .noneMatch(m -> m.contains("kunde"));
    }

    @Test
    void passportOhneSystemIdErkennen() {
        org.kapott.hbci.passport.HBCIPassportInternal passport = mock(org.kapott.hbci.passport.HBCIPassportInternal.class);

        when(passport.getSysId()).thenReturn("0");
        assertThat(FinTsBankConnector.withoutSystemId(passport)).isTrue();
        when(passport.getSysId()).thenReturn(null);
        assertThat(FinTsBankConnector.withoutSystemId(passport)).isTrue();
        when(passport.getSysId()).thenReturn(" ");
        assertThat(FinTsBankConnector.withoutSystemId(passport)).isTrue();
        when(passport.getSysId()).thenReturn("DDDA10000000000000000000000A3A");
        assertThat(FinTsBankConnector.withoutSystemId(passport)).isFalse();
        // Kein Passport (Datei ließ sich nicht öffnen): nichts löschen
        assertThat(FinTsBankConnector.withoutSystemId(null)).isFalse();
    }

    @Test
    void passportOhneSystemIdWirdNachJederArtDerAblehnungVerworfen() {
        RuntimeException rejected9910 = new RuntimeException("Fehler beim Erzeugen eines HBCIHandler Objektes",
                syncFailed("9910", "Anmeldung fehlgeschlagen."));
        // pin() wirft die WrongPinException selbst, wenn hbci4j nach WRONG_PIN erneut fragt
        RuntimeException pinAskedAgain = new RuntimeException("Abruf fehlgeschlagen",
                new WrongPinException(FinTsBankConnector.PIN_REJECTED));
        RuntimeException other = new IllegalStateException("Bank nicht erreichbar");

        assertThat(FinTsBankConnector.discardAfterFailure(true, true, true, other)).isTrue();
        assertThat(FinTsBankConnector.discardAfterFailure(true, true, false, rejected9910)).isTrue();
        assertThat(FinTsBankConnector.discardAfterFailure(true, true, true, pinAskedAgain)).isTrue();
        assertThat(FinTsBankConnector.discardAfterFailure(true, true, false, pinAskedAgain)).isTrue();
        // Kein Grund, die Datei zu verwerfen: andere Fehler, oder sie hatte beim Laden eine System-ID
        assertThat(FinTsBankConnector.discardAfterFailure(true, true, false, other)).isFalse();
        assertThat(FinTsBankConnector.discardAfterFailure(false, true, true, rejected9910)).isFalse();
        assertThat(FinTsBankConnector.discardAfterFailure(false, true, true, pinAskedAgain)).isFalse();
        // In der Sitzung eine System-ID geholt (mit der angenommenen PIN gespeichert), danach abgelehnt: bleibt
        assertThat(FinTsBankConnector.discardAfterFailure(true, false, false, rejected9910)).isFalse();
        assertThat(FinTsBankConnector.discardAfterFailure(true, false, true, pinAskedAgain)).isFalse();
    }

    @Test
    void passportWirdAuchGeloeschtWennDasSchliessenScheitert() throws Exception {
        FinTsBankConnector connector = connector("");
        Path passport = connector.passportPath("12345678", "kunde");
        Files.writeString(passport, "x");
        org.kapott.hbci.manager.HBCIHandler handle = mock(org.kapott.hbci.manager.HBCIHandler.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("Verbindung unterbrochen")).when(handle).close();
        BankLogin login = new BankLogin("12345678", "kunde", "1234".toCharArray(), null);

        org.kapott.hbci.passport.HBCIPassport opened = mock(org.kapott.hbci.passport.HBCIPassport.class);

        // Der Fehler beim Schließen darf die eigentliche Ursache (abgelehnte PIN) nicht überdecken.
        connector.closeSession(login, handle, opened, true, true);

        assertThat(passport).doesNotExist();
        org.mockito.Mockito.verify(opened).close();
    }

    @Test
    void fehlerBeimSchliessenNachErfolgreicherSitzungWirdGemeldet() throws Exception {
        FinTsBankConnector connector = connector("");
        org.kapott.hbci.manager.HBCIHandler handle = mock(org.kapott.hbci.manager.HBCIHandler.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("Dialogende fehlgeschlagen")).when(handle).close();
        BankLogin login = new BankLogin("12345678", "kunde", "1234".toCharArray(), null);

        assertThatThrownBy(() -> connector.closeSession(login, handle, null, false, false))
                .isInstanceOf(IllegalStateException.class).hasMessage("Dialogende fehlgeschlagen");
    }

    @Test
    void ohneVerwerfenBleibtDerPassportNachDemSchliessen() throws Exception {
        FinTsBankConnector connector = connector("");
        Path passport = connector.passportPath("12345678", "kunde");
        Files.writeString(passport, "x");
        org.kapott.hbci.passport.HBCIPassport opened = mock(org.kapott.hbci.passport.HBCIPassport.class);
        BankLogin login = new BankLogin("12345678", "kunde", "1234".toCharArray(), null);

        connector.closeSession(login, null, opened, false, false);

        org.mockito.Mockito.verify(opened).close();
        assertThat(passport).exists();
    }

    private static Konto konto(String iban, String blz, String bic) {
        Konto konto = new Konto();
        konto.iban = iban;
        konto.blz = blz;
        konto.bic = bic;
        return konto;
    }

    @Test
    void erlaubteGeschaeftsvorfaelleLautUpd() {
        Konto konto = new Konto();

        assertThat(FinTsBankConnector.allows(konto, FinTsBankConnector.BALANCE_SEGMENT)).isTrue();
        konto.allowedGVs = List.of("HKKAZ", "HKCCS");
        assertThat(FinTsBankConnector.allows(konto, FinTsBankConnector.BALANCE_SEGMENT)).isFalse();
        assertThat(FinTsBankConnector.allows(konto, FinTsBankConnector.BOOKINGS_SEGMENT)).isTrue();
        konto.allowedGVs = List.of("HKWPD");
        assertThat(FinTsBankConnector.allows(konto, FinTsBankConnector.BOOKINGS_SEGMENT)).isFalse();
    }

    @Test
    void freigeschalteteGeschaeftsvorfaelleFuerDasKonto() {
        Konto konto = new Konto();
        assertThat(FinTsBankConnector.allowedJobs(konto)).isNull();

        konto.allowedGVs = List.of("HKSAL", "HKIPZ", "HKCCS");
        assertThat(FinTsBankConnector.allowedJobs(konto)).containsExactly("HKCCS", "HKIPZ", "HKSAL");
    }

    @Test
    void meldungZurEchtzeitueberweisung() {
        assertThat(FinTsBankConnector.instantMessage(null, null, "0020 Auftrag ausgeführt."))
                .isEqualTo("0020 Auftrag ausgeführt.");
        assertThat(FinTsBankConnector.instantMessage("ACSC", " ", "0020 Auftrag ausgeführt."))
                .isEqualTo("0020 Auftrag ausgeführt. (Auftragsstatus ACSC)");
        assertThatThrownBy(() -> FinTsBankConnector.instantMessage("RJCT", "AM04", "0020 Auftrag ausgeführt."))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Echtzeitüberweisung abgelehnt (Grund AM04)");
    }

    @Test
    void ergaenztFehlendeBicAusDerBlzDerIban() {
        Konto konto = konto("DE02120300000000202051", null, null);

        assertThat(FinTsBankConnector.completeBic(konto, blz -> blz.equals("12030000") ? "BYLADEM1001" : null)).isTrue();
        assertThat(konto.bic).isEqualTo("BYLADEM1001");
    }

    @Test
    void ergaenztBicAusDerBlzDesKontosOhneDeutscheIban() {
        Konto konto = konto("AT611904300234573201", "12030000", " ");

        assertThat(FinTsBankConnector.completeBic(konto, blz -> blz.equals("12030000") ? "BYLADEM1001" : null)).isTrue();
        assertThat(konto.bic).isEqualTo("BYLADEM1001");
    }

    @Test
    void vorhandeneBicBleibt() {
        Konto konto = konto("DE02120300000000202051", "12030000", "EIGENEBICXXX");

        assertThat(FinTsBankConnector.completeBic(konto, blz -> "ANDEREBIC")).isTrue();
        assertThat(konto.bic).isEqualTo("EIGENEBICXXX");
    }

    @Test
    void ohneBekannteBicMeldetFalse() {
        Konto konto = konto("DE02120300000000202051", null, null);

        assertThat(FinTsBankConnector.completeBic(konto, blz -> null)).isFalse();
        assertThat(konto.bic).isNull();
    }

    /** Rückmeldungen der Bank; ohne HBCIStatus, der zum Sammeln HBCIUtils.init bräuchte. */
    private static HBCIRetVal[] status(String... codesAndTexts) {
        HBCIRetVal[] result = new HBCIRetVal[codesAndTexts.length / 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = new HBCIRetVal("3", null, null, codesAndTexts[2 * i], codesAndTexts[2 * i + 1], new String[0]);
        }
        return result;
    }

    private static org.kapott.hbci.exceptions.ProcessException syncFailed(String... codesAndTexts) {
        // hbci4j-Exceptions und HBCIStatus.addRetVal brauchen ein initialisiertes hbci4j (Meldungstexte, Log).
        org.kapott.hbci.status.HBCIMsgStatus status = new org.kapott.hbci.status.HBCIMsgStatus();
        status.globStatus = mock(org.kapott.hbci.status.HBCIStatus.class);
        when(status.globStatus.getErrors()).thenReturn(status(codesAndTexts));
        org.kapott.hbci.exceptions.ProcessException error = mock(org.kapott.hbci.exceptions.ProcessException.class);
        when(error.getMsgStatus()).thenReturn(status);
        return error;
    }

    @Test
    void anmeldungAbgelehntMit9910() {
        // Beobachtet bei der DKB beim Ermitteln der System-ID (06.12. und 08.12.2026)
        RuntimeException error = new RuntimeException("Fehler beim Erzeugen eines HBCIHandler Objektes",
                syncFailed("9910", "Anmeldung fehlgeschlagen. Bitte Anmeldenamen und Passwort überprüfen oder selbst",
                        "9800", "Dialog abgebrochen."));

        assertThat(FinTsBankConnector.loginRejected(error)).isTrue();
    }

    @Test
    void andereFehlerSindKeineAbgelehnteAnmeldung() {
        assertThat(FinTsBankConnector.loginRejected(syncFailed("9800", "Dialog abgebrochen."))).isFalse();
        assertThat(FinTsBankConnector.loginRejected(new IllegalStateException("9910"))).isFalse();
        assertThat(FinTsBankConnector.loginRejected(null)).isFalse();
    }

    @Test
    void fehlercodesOhneTexte() {
        RuntimeException error = syncFailed("9942", "PIN falsch.", "9800", "Dialog abgebrochen.");

        assertThat(FinTsBankConnector.errorCodes(error)).isEqualTo("9942, 9800");
        assertThat(FinTsBankConnector.errorCodes(new IllegalStateException("9942"))).isEqualTo("keine");
        assertThat(FinTsBankConnector.errorCodes(null)).isEqualTo("keine");
    }

    @Test
    void diagnoseOhneRueckmeldung() {
        assertThat(FinTsBankConnector.diagnosis(null, new org.kapott.hbci.status.HBCIExecStatus()))
                .isEqualTo("keine Rückmeldung der Bank zum Auftrag");
    }

    @Test
    void hinweisEnthaeltMeldungDerBank() {
        // Beobachtet bei flatex: Saldo6 mit 9380, dazu die allgemeine Meldung 9050
        HBCIRetVal[] status = status("9050", "Teilweise fehlerhaft.", "9380", "Benutzer hat keine Auftragsberechtigung.",
                "9380", "Benutzer hat keine Auftragsberechtigung.");

        assertThat(FinTsBankConnector.withBankMessage("Saldo für DE00 konnte nicht abgerufen werden", status))
                .isEqualTo("Saldo für DE00 konnte nicht abgerufen werden "
                        + "(Bank: 9380 Benutzer hat keine Auftragsberechtigung.).");
    }

    @Test
    void hinweisOhneFehlermeldungBleibtKurz() {
        assertThat(FinTsBankConnector.withBankMessage("Saldo für DE00 konnte nicht abgerufen werden",
                status("0020", "Auftrag ausgeführt."))).isEqualTo("Saldo für DE00 konnte nicht abgerufen werden.");
        assertThat(FinTsBankConnector.withBankMessage("Umsätze für DE00 konnten nicht abgerufen werden", null))
                .isEqualTo("Umsätze für DE00 konnten nicht abgerufen werden.");
    }

    @Test
    void hinweiseDerBankFuerDasLog() {
        assertThat(FinTsBankConnector.bankNotes(status("3076", "Keine starke Authentifizierung erforderlich.",
                "3076", "Keine starke Authentifizierung erforderlich.", "3010", "Keine Umsätze vorhanden. ")))
                .isEqualTo("3076 Keine starke Authentifizierung erforderlich.; 3010 Keine Umsätze vorhanden.");
        assertThat(FinTsBankConnector.bankNotes(new HBCIRetVal[0])).isEqualTo("keine");
        assertThat(FinTsBankConnector.bankNotes(null)).isEqualTo("keine");
    }

    @Test
    void zeitraumDerGeliefertenUmsaetze() {
        java.util.function.Function<LocalDate, de.bankdesk.bank.SyncResult.BookingData> booking = date ->
                new de.bankdesk.bank.SyncResult.BookingData(date, null, java.math.BigDecimal.ONE, "EUR", null,
                        null, null, null);
        LocalDate sep = LocalDate.of(2026, 9, 7);
        LocalDate dec = LocalDate.of(2026, 12, 5);

        assertThat(FinTsBankConnector.describePeriod(List.of(booking.apply(dec), booking.apply(sep), booking.apply(null))))
                .isEqualTo("3 Umsätze vom 2026-09-07 bis 2026-12-05");
        assertThat(FinTsBankConnector.describePeriod(List.of())).isEqualTo("0 Umsätze");
        assertThat(FinTsBankConnector.describePeriod(null)).isEqualTo("nichts (Fehler)");
    }

    @Test
    void vormerkungenAusDemMt942Teil() {
        LocalDate today = LocalDate.of(2026, 12, 7);
        GVRKUms.UmsLine withDate = new GVRKUms.UmsLine();
        withDate.bdate = date(today);
        withDate.valuta = date(today.plusDays(1));
        withDate.value = new Value(new java.math.BigDecimal("-12.80"), "EUR");
        withDate.usage = new java.util.ArrayList<>(List.of("Kartenzahlung"));
        GVRKUms.UmsLine withoutDate = new GVRKUms.UmsLine();
        withoutDate.value = new Value(new java.math.BigDecimal("-39.99"), "EUR");
        GVRKUms result = mock(GVRKUms.class);
        when(result.isOK()).thenReturn(true);
        when(result.getFlatDataUnbooked()).thenReturn(List.of(withDate, withoutDate));

        List<de.bankdesk.bank.SyncResult.BookingData> pending = FinTsBankConnector.mapPendingBookings(result, today);

        assertThat(pending).extracting(de.bankdesk.bank.SyncResult.BookingData::bookingDate)
                .containsExactly(today, today);
        assertThat(pending.getFirst().valueDate()).isEqualTo(today.plusDays(1));
        assertThat(pending.getFirst().amount()).isEqualByComparingTo("-12.80");
        assertThat(pending.getFirst().purpose()).isEqualTo("Kartenzahlung");
    }

    @Test
    void saldoNachDerBuchungAusDerUmsatzzeile() {
        GVRKUms.UmsLine line = new GVRKUms.UmsLine();
        assertThat(FinTsBankConnector.balanceAfter(line)).isNull();

        line.saldo = new org.kapott.hbci.structures.Saldo();
        line.saldo.value = new Value(new java.math.BigDecimal("1234.56"), "EUR");
        assertThat(FinTsBankConnector.balanceAfter(line)).isEqualByComparingTo("1234.56");
    }

    private static java.util.Date date(LocalDate day) {
        return java.util.Date.from(day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant());
    }

    @Test
    void keineVormerkungenBeiFehler() {
        GVRKUms result = mock(GVRKUms.class);
        when(result.isOK()).thenReturn(false);

        assertThat(FinTsBankConnector.mapPendingBookings(result, LocalDate.of(2026, 12, 7))).isNull();
        assertThat(FinTsBankConnector.mapPendingBookings(null, LocalDate.of(2026, 12, 7))).isNull();
    }

    @Test
    void allgemeineMeldungAllein() {
        assertThat(FinTsBankConnector.withBankMessage("X", status("9050", "Teilweise fehlerhaft.")))
                .isEqualTo("X (Bank: 9050 Teilweise fehlerhaft.).");
    }

    @Test
    void loeschtPassportDateiDesZugangs() throws Exception {
        FinTsBankConnector connector = connector("");
        Path passport = connector.passportPath("12345678", "kunde");
        Files.writeString(passport, "x");

        connector.deleteLocalData("12345678", "kunde");

        assertThat(passport).doesNotExist();
    }

    @Test
    void fruehesterAbruftagFolgtDemSpeicherzeitraumAusDenBpd() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        Properties restrictions = new Properties();
        restrictions.setProperty("timerange", "360");

        assertThat(FinTsBankConnector.earliestAvailable(restrictions, today)).isEqualTo(today.minusDays(359));
    }

    @Test
    void ohneSpeicherzeitraumBleibtDasStartdatumLeer() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        Properties invalid = new Properties();
        invalid.setProperty("timerange", "x");
        Properties zero = new Properties();
        zero.setProperty("timerange", "0");

        assertThat(FinTsBankConnector.earliestAvailable(new Properties(), today)).isNull();
        assertThat(FinTsBankConnector.earliestAvailable(invalid, today)).isNull();
        assertThat(FinTsBankConnector.earliestAvailable(zero, today)).isNull();
        assertThat(FinTsBankConnector.earliestAvailable(null, today)).isNull();
    }

    @Test
    void kontenOhneIbanMitBekannterKontoartOhneHinweis() {
        java.util.List<String> warnings = new java.util.ArrayList<>();
        org.kapott.hbci.structures.Konto karte = new org.kapott.hbci.structures.Konto();
        karte.number = "5400000000001234";
        karte.acctype = "50";
        org.kapott.hbci.structures.Konto unbekannt = new org.kapott.hbci.structures.Konto();
        unbekannt.number = "123456789";

        FinTsBankConnector.skipWithoutIban(karte, warnings);
        FinTsBankConnector.skipWithoutIban(unbekannt, warnings);

        assertThat(warnings).containsExactly("Konto …6789 ohne IBAN wurde übersprungen.");
    }

    @Test
    void kontoartUndGekuerzteNummer() {
        assertThat(FinTsBankConnector.accountKind("30")).isEqualTo("Depot");
        assertThat(FinTsBankConnector.accountKind("59")).isEqualTo("Kreditkarte");
        assertThat(FinTsBankConnector.accountKind("1")).isNull();
        assertThat(FinTsBankConnector.accountKind(null)).isNull();
        assertThat(FinTsBankConnector.masked("5400000000001234")).isEqualTo("…1234");
        assertThat(FinTsBankConnector.masked("12")).isEqualTo("12");
        assertThat(FinTsBankConnector.masked(null)).isEqualTo("(ohne Nummer)");
    }

    @Test
    void kreditkarteNurMitHkkkuInDenUpd() {
        org.kapott.hbci.structures.Konto card = new org.kapott.hbci.structures.Konto();
        card.number = "5400000000001234";
        card.acctype = "50";
        assertThat(FinTsBankConnector.isCardWithStatements(card)).isFalse();

        card.allowedGVs = java.util.List.of("HKKKS", "HKKKU", "HKTAN");
        assertThat(FinTsBankConnector.isCardWithStatements(card)).isTrue();

        org.kapott.hbci.structures.Konto depot = new org.kapott.hbci.structures.Konto();
        depot.number = "123456789";
        depot.allowedGVs = java.util.List.of("HKWPD", "HKWDU");
        assertThat(FinTsBankConnector.isCardWithStatements(depot)).isFalse();
    }

    @Test
    void depotLautUpdMitDepotnummerMitOderOhneIban() {
        Konto depot = new Konto();
        depot.number = "123456789";
        assertThat(FinTsBankConnector.isDepot(depot)).as("ohne UPD-Liste kein Depot").isFalse();

        depot.allowedGVs = java.util.List.of("HKWPD", "HKWDU", "HKTAN");
        assertThat(FinTsBankConnector.isDepot(depot)).isTrue();
        depot.iban = "DE02120300000000202051";
        assertThat(FinTsBankConnector.isDepot(depot)).as("flatex: Depot mit IBAN").isTrue();

        Konto giro = new Konto();
        giro.number = "987654321";
        giro.allowedGVs = java.util.List.of("HKSAL", "HKKAZ", "HKWPD");
        assertThat(FinTsBankConnector.isDepot(giro)).as("Konto mit Umsatzabruf").isFalse();

        Konto ohneNummer = new Konto();
        ohneNummer.allowedGVs = java.util.List.of("HKWPD");
        assertThat(FinTsBankConnector.isDepot(ohneNummer)).isFalse();
    }

    @Test
    void depotMitIbanEinesAnderenKontosWirdUeberDieDepotnummerGefuehrt() {
        // comdirect: Depot und Verrechnungskonto mit derselben Kontonummer, hbci4j gibt beiden die IBAN des Kontos
        Konto giro = new Konto();
        giro.number = "0532013000";
        giro.iban = "DE89 3704 0044 0532 0130 00";
        giro.allowedGVs = java.util.List.of("HKSAL", "HKKAZ", "HKCCS");
        Konto depot = new Konto();
        depot.number = "0532013000";
        depot.iban = "DE89370400440532013000";
        depot.allowedGVs = java.util.List.of("HKWPD", "HKWDU");

        java.util.Set<String> shared = FinTsBankConnector.sharedIbans(new Konto[] {giro, depot});

        assertThat(shared).containsExactly("DE89370400440532013000");
        assertThat(FinTsBankConnector.depotIban(depot, shared)).as("IBAN gehört dem Konto").isEmpty();
    }

    @Test
    void depotMitEigenerIbanBehaeltSie() {
        // flatex: Depot mit eigener IBAN neben dem Verrechnungskonto
        Konto giro = new Konto();
        giro.number = "0532013000";
        giro.iban = "DE89370400440532013000";
        Konto depot = new Konto();
        depot.number = "0202051";
        depot.iban = "DE02120300000000202051";
        Konto ohneIban = new Konto();
        ohneIban.number = "4711";

        java.util.Set<String> shared = FinTsBankConnector.sharedIbans(new Konto[] {giro, depot, ohneIban});

        assertThat(shared).isEmpty();
        assertThat(FinTsBankConnector.depotIban(depot, shared)).isEqualTo("DE02120300000000202051");
        assertThat(FinTsBankConnector.depotIban(ohneIban, shared)).isEmpty();
        assertThat(FinTsBankConnector.sharedIbans(null)).isEmpty();
    }
}
