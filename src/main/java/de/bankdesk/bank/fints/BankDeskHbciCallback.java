package de.bankdesk.bank.fints;

import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.PayeeCheck;
import de.bankdesk.bank.TanContext;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import lombok.extern.slf4j.Slf4j;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.GV_Result.GVRVoP;
import org.kapott.hbci.callback.AbstractHBCICallback;
import org.kapott.hbci.exceptions.HBCI_Exception;
import org.kapott.hbci.manager.HBCIUser;
import org.kapott.hbci.manager.MatrixCode;
import org.kapott.hbci.manager.QRCode;
import org.kapott.hbci.passport.AbstractHBCIPassport;
import org.kapott.hbci.passport.AbstractPinTanPassport;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.passport.HBCIPassportInternal;
import org.kapott.hbci.structures.Konto;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;

/**
 * Beantwortet die Rückfragen von hbci4j (Aufbau nach dem offiziellen Beispiel
 * {@code UmsatzAbrufPinTan}). Zugangsdaten kommen aus dem {@link BankLogin}, TAN-Verfahren,
 * TANs und Bestätigungen über die {@link BankInteraction}.
 *
 * <p>Die PIN wird nie geloggt. Es werden nur Meldungen der Stufen Fehler/Warnung weitergegeben.
 */
@Slf4j
final class BankDeskHbciCallback extends AbstractHBCICallback {

    private final BankLogin login;
    private final BankInteraction prompter;
    private final boolean transfer;
    private String chosenTanMethod;
    /** Name des gewählten TAN-Verfahrens für die Dialoge, falls die Bank eine Liste angeboten hat. */
    private String chosenTanMethodName;
    private boolean pinRejected;

    // Ablauf der Sitzung für die Diagnose von TAN-Abfragen (nur Dialog-, Nachrichten- und Auftragscodes,
    // nie Challenge, Empfänger oder Betrag). Hintergrund: Bug „photoTAN dreimal bei einer Überweisung“.
    private int dialogs;
    private int tanRequests;
    private String currentMessage;
    private final List<String> currentTasks = new ArrayList<>();
    /** Die aktuelle Nachricht startet einen TAN-Prozess (HKTAN Prozess 4) bzw. sendet eine TAN (Prozess 2). */
    private boolean startsTanProcess;
    private boolean sendsTan;
    /** Vorbereitung im Konstruktor von {@code HBCIHandler} (Dialog 0), z. B. „System-ID“; sonst {@code null}. */
    private String initPhase;

    /**
     * @param transfer {@code true}, wenn die Sitzung eine Überweisung ausführt. Nur dann darf der
     *                 Benutzer eine Namensabweichung bei der Empfängerprüfung bestätigen.
     */
    BankDeskHbciCallback(BankLogin login, BankInteraction prompter, boolean transfer) {
        this.login = login;
        this.prompter = prompter;
        this.transfer = transfer;
    }

    /** Hat die Bank in dieser Sitzung die PIN abgelehnt ({@code WRONG_PIN})? */
    boolean pinRejected() {
        return pinRejected;
    }

    /** Anzahl der TAN-Abfragen (TAN, photoTAN, QR-TAN, App-Freigabe) in dieser Sitzung. */
    int tanRequests() {
        return tanRequests;
    }

    /** Das in dieser Sitzung verwendete TAN-Verfahren (Code), falls eines abgefragt wurde. */
    String chosenTanMethod() {
        return chosenTanMethod;
    }

    @Override
    public void callback(HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
        switch (reason) {
            // Die Passport-Datei wird (wie im Beispiel) mit der PIN geschützt.
            case NEED_PASSPHRASE_LOAD, NEED_PASSPHRASE_SAVE -> answer(retData, new String(login.pin()));
            case NEED_PT_PIN -> answer(retData, pin());
            // Die Bank hat die PIN abgelehnt (Rückmeldungen 9340/9930/9931/9942, siehe
            // AbstractPinTanPassport.checkInvalidPIN). Die Meldung von hbci4j enthält keine Details.
            case WRONG_PIN -> pinRejected = true;
            case NEED_BLZ -> answer(retData, login.bankCode());
            case NEED_USERID, NEED_CUSTOMERID -> answer(retData, login.userId());
            case NEED_PT_SECMECH -> answer(retData, chooseTanMethod(retData.toString()));
            case NEED_PT_TANMEDIA -> answer(retData, chooseTanMedium(retData.toString()));
            case NEED_PT_TAN -> {
                traceTanRequest("TAN");
                answer(retData, askTan(msg));
            }
            case NEED_PT_PHOTOTAN -> {
                traceTanRequest("photoTAN");
                answer(retData, askPhotoTan(msg, retData.toString()));
            }
            case NEED_PT_QRTAN -> {
                traceTanRequest("QR-TAN");
                answer(retData, askQrTan(msg, retData.toString()));
            }
            // Freigabe in der Banking-App: Hinweis zeigen, nach Bestätigung fragt hbci4j den Status ab.
            case NEED_PT_DECOUPLED -> {
                traceTanRequest("App-Freigabe");
                confirmDecoupled(msg);
            }
            // Empfängerprüfung: Bei Abrufen wird eine Namensabweichung nie bestätigt (das Beispiel
            // setzt hier "true" als Platzhalter). Bei Überweisungen entscheidet der Benutzer.
            case HAVE_VOP_RESULT -> {
                log.info("Empfängerprüfung: Ergebnis ist keine volle Übereinstimmung, Rückfrage {}.",
                        transfer ? "an den Benutzer" : "abgelehnt (Abruf)");
                answer(retData, Boolean.toString(transfer && confirmPayee(passport, msg)));
            }
            case HAVE_ERROR -> log.warn("FinTS-Fehler: {}", msg);
            default -> {
                // Übrige Rückfragen werden nicht beantwortet.
            }
        }
    }

    /**
     * PIN für die Bank. Nach einer Ablehnung wird dieselbe PIN nie ein zweites Mal gesendet, weil
     * jeder Fehlversuch bei der Bank zählt und die PIN nach wenigen Versuchen gesperrt wird.
     * UNGEPRÜFT (gegen echte Bank): ob hbci4j nach WRONG_PIN in derselben Sitzung erneut nach der
     * PIN fragt (AbstractPinTanPassport.clearPIN legt das nahe) oder die Sitzung mit einem Fehler endet.
     */
    private String pin() {
        if (pinRejected) {
            throw new WrongPinException(FinTsBankConnector.PIN_REJECTED);
        }
        return new String(login.pin());
    }

    /**
     * Warnung von hbci4j ({@code org.kapott.hbci.protocol.MSG}), wenn vorbelegte Werte in einer
     * Nachricht kein passendes Feld finden. GEPRÜFT (DKB, Deutsche Bank, Commerzbank, 01.12.2026):
     * erscheint bei jedem Dialogaufbau für das Segment {@code DialogInitSCA} zehnmal und ist harmlos,
     * enthält aber Werte wie Produktregistrierung und Kundensystem-ID im Klartext.
     */
    private static final String UNUSED_DATA_WARNING = "could not insert the following user-defined data into message";

    @Override
    public void log(String msg, int level, Date date, StackTraceElement trace) {
        if (shouldLog(msg, level)) {
            log.warn("hbci4j: {}", msg);
        }
    }

    /**
     * Nur Fehler und Warnungen (Stufen 1 und 2), weil höhere Stufen Protokolldaten enthalten
     * können; ohne die harmlose Warnung {@link #UNUSED_DATA_WARNING}, die Nachrichtendaten enthält.
     */
    static boolean shouldLog(String msg, int level) {
        return level <= 2 && msg != null && !msg.startsWith(UNUSED_DATA_WARNING);
    }

    /**
     * Fortschrittsmeldungen werden nicht angezeigt, aber für die Diagnose mitgeschrieben: welcher Dialog,
     * welche Nachricht und welche Aufträge gerade gesendet werden. Die Reihenfolge in hbci4j 4.1.8 ist
     * {@code SEND_TASK} (je Auftrag) → {@code MSG_CREATE} → Signatur (dabei die TAN-Abfrage) → {@code MSG_SEND}.
     */
    @Override
    public void status(HBCIPassport passport, int statusTag, Object[] o) {
        switch (statusTag) {
            case STATUS_DIALOG_INIT -> {
                dialogs++;
                initPhase = null;
            }
            // Reihenfolge bei neuem Passport (HBCIUser.fetchSysId, dann sync): System-ID, TAN-Medien (HKTAB),
            // UPD (eigener Dialog, wenn die Bank sie nicht schon mit der System-ID schickt), SEPA-Infos (HKSPA).
            case STATUS_INIT_SYSID -> initPhase = "System-ID";
            case STATUS_INIT_SYSID_DONE -> {
                initPhase = "TAN-Medien";
                if (passport != null && passport.getUPD() == null) {
                    log.info("System-ID erhalten, Benutzerdaten (UPD) folgen in einem eigenen Dialog.");
                }
            }
            case STATUS_INIT_UPD -> initPhase = "UPD";
            case STATUS_INIT_UPD_DONE -> {
                // kommt bei neuem Passport mit der System-ID oder nach dem UPD-Dialog, vor den SEPA-Infos
                if (initPhase != null && !"System-ID".equals(initPhase)) {
                    initPhase = "SEPA-Info";
                }
                skipSepaInfoIfIbansKnown(passport);
            }
            case STATUS_MSG_CREATE -> {
                currentMessage = o != null && o.length > 0 ? String.valueOf(o[0]) : null;
                dropStaleChallenge(passport);
            }
            case STATUS_SEND_TASK -> {
                if (o != null && o.length > 0 && o[0] instanceof HBCIJob job) {
                    currentTasks.add(describe(job));
                    String process = tanProcess(job);
                    startsTanProcess |= "4".equals(process);
                    sendsTan |= "2".equals(process);
                }
            }
            case STATUS_MSG_SEND -> {
                currentTasks.clear();
                startsTanProcess = false;
                sendsTan = false;
            }
            default -> {
                // übrige Fortschrittsmeldungen nicht benötigt
            }
        }
    }

    /**
     * Protokolliert eine TAN-Abfrage mit ihrem Zusammenhang (Dialog, Nachricht, Aufträge). hbci4j fragt bei
     * jeder Challenge der Bank (HITAN) beim Signieren der nächsten Nachricht; das Protokoll zeigt, zu
     * welchen Nachrichten (siehe {@link #dropStaleChallenge}).
     */
    private void traceTanRequest(String kind) {
        tanRequests++;
        log.info("TAN-Abfrage {} dieser Sitzung ({}): Dialog {}, Nachricht {}, Aufträge {}{}.", tanRequests, kind,
                dialogs, currentMessage == null ? "?" : currentMessage,
                currentTasks.isEmpty() ? "keine (Dialogaufbau)" : String.join(", ", currentTasks),
                initPhase == null ? "" : ", Vorbereitung " + initPhase);
    }

    /**
     * Neuer Passport: hbci4j holt nach der System-ID in eigenen Dialogen noch TAN-Medien und SEPA-Infos
     * ({@code HBCIUser.sync}); Banken wie die Commerzbank verlangen bei jedem Dialogaufbau eine TAN. Die SEPA-Infos
     * (HKSPA) liefern IBAN und BIC je Konto. Stehen die IBANs schon in den UPD (HIUPD ab Version 6), die mit der
     * System-ID kamen, ist der Dialog überflüssig: hbci4j überspringt ihn, wenn der Merker
     * {@link HBCIUser#UPD_KEY_FETCH_SEPAINFO} gesetzt ist, die BIC ergänzt {@code FinTsBankConnector.completeBic}.
     * Fehlen IBANs, läuft er wie bisher. Aufgerufen bei jedem {@code STATUS_INIT_UPD_DONE}; ist der Merker schon
     * gesetzt (bestehender Passport), passiert nichts.
     *
     * <p>Beobachtet (Commerzbank photoTAN, Windows, 26.12.2026): erster Abruf eines neuen Zugangs mit drei
     * photoTANs, zwei davon im Dialog 0 (vor dem Abruf). Beobachtet (Commerzbank, Linux, 26.12.2026): die System-ID
     * kommt ohne TAN und ohne UPD, beide TANs fielen danach an (TAN-Medien, UPD oder SEPA-Infos). UNGEPRÜFT: welche
     * zwei es sind und ob die UPD der Commerzbank die IBAN enthalten.
     */
    static void skipSepaInfoIfIbansKnown(HBCIPassport passport) {
        Properties upd = passport == null ? null : passport.getUPD();
        if (upd == null || upd.containsKey(HBCIUser.UPD_KEY_FETCH_SEPAINFO)) {
            return;
        }
        if (ibansKnown(passport.getAccounts())) {
            upd.setProperty(HBCIUser.UPD_KEY_FETCH_SEPAINFO, "BankDesk: IBAN aus UPD");
            passport.saveChanges();
            log.info("SEPA-Infos übersprungen: IBANs stehen schon in den Benutzerdaten der Bank.");
        } else {
            log.info("SEPA-Infos werden abgerufen: IBANs fehlen in den Benutzerdaten der Bank.");
        }
    }

    /**
     * Haben alle Zahlungsverkehrskonten (Kontoart 1–29: Kontokorrent, Spar-, Festgeld; ohne Angabe ebenso) eine
     * gültige IBAN, und gibt es mindestens eins? Depots, Kreditkarten usw. haben keine und brauchen sie nicht.
     */
    static boolean ibansKnown(Konto[] accounts) {
        boolean any = false;
        for (Konto konto : accounts == null ? new Konto[0] : accounts) {
            if (!paymentAccount(konto)) {
                continue;
            }
            if (konto.iban == null || konto.iban.isBlank() || !konto.checkIBAN()) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private static boolean paymentAccount(Konto konto) {
        if (konto.acctype == null || konto.acctype.isBlank()) {
            return true;
        }
        try {
            int type = Integer.parseInt(konto.acctype.trim());
            return type >= 1 && type <= 29;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    /**
     * Verwirft eine veraltete Challenge, bevor hbci4j die Nachricht signiert. hbci4j legt die Challenge
     * jeder HITAN-Antwort im Passport ab und fragt beim Signieren der nächsten Nachricht nach der TAN,
     * sobald dort eine liegt ({@code HBCIPassportPinTan.sign}). Bei der Empfängerprüfung antwortet die
     * Bank schon auf die erste Nachricht (HKVPP + Auftrag + HKTAN Prozess 4) mit einer Challenge; hbci4j
     * reicht den Auftrag danach mit HKVPA und einem neuen HKTAN Prozess 4 erneut ein und überspringt das
     * alte HKTAN Prozess 2, die Challenge bleibt aber liegen. Eine Nachricht, die einen TAN-Prozess
     * startet und keine TAN sendet, braucht nach FinTS (Prozessvariante 2) keine TAN; die Abfrage wäre
     * überflüssig, die Bank schickt danach eine neue Challenge.
     *
     * <p>GEPRÜFT (Commerzbank photoTAN, 07.12.2026): Ohne diese Korrektur drei Abfragen bei einer
     * Überweisung – Dialogaufbau, „VoPAuth, UebSEPA/HKCCS, HKTAN(Prozess 4)“ und „HKTAN(Prozess 2)“;
     * angenommen wurde die TAN der dritten. Mit der Korrektur zwei Abfragen (Dialogaufbau, HKTAN Prozess 2);
     * die Bank nahm die Nachricht mit HKVPA und HKTAN Prozess 4 ohne TAN an, die Überweisung wurde
     * ausgeführt (0010).
     */
    private void dropStaleChallenge(HBCIPassport passport) {
        if (!startsTanProcess || sendsTan || !(passport instanceof HBCIPassportInternal internal)
                || internal.getPersistentData(AbstractPinTanPassport.KEY_PD_CHALLENGE) == null) {
            return;
        }
        internal.setPersistentData(AbstractPinTanPassport.KEY_PD_CHALLENGE, null);
        internal.setPersistentData(AbstractPinTanPassport.KEY_PD_HHDUC, null);
        log.info("Veraltete TAN-Challenge verworfen (Nachricht {} startet einen neuen TAN-Prozess).", currentMessage);
    }

    /** Prozessschritt eines HKTAN-Auftrags ({@code 4}, {@code 2}, …) oder {@code null}. */
    static String tanProcess(HBCIJob job) {
        if (!(job instanceof HBCIJobImpl impl) || impl.getLowlevelParams() == null) {
            return null;
        }
        java.util.Properties params = impl.getLowlevelParams();
        return params.stringPropertyNames().stream()
                .filter(key -> key.endsWith(".process"))
                .findFirst()
                .map(params::getProperty)
                .orElse(null);
    }

    /** Name, Segment und bei HKTAN der Prozessschritt (4 = Auftrag einreichen, 2 = TAN senden) eines Auftrags. */
    static String describe(HBCIJob job) {
        StringBuilder text = new StringBuilder(String.valueOf(job.getName()));
        if (job instanceof HBCIJobImpl impl) {
            String code = impl.getHBCICode();
            if (code != null) {
                text.append('/').append(code);
            }
            String process = tanProcess(job);
            if (process != null) {
                text.append("(Prozess ").append(process).append(')');
            }
        }
        return text.toString();
    }

    // ---- Rückfragen -----------------------------------------------------------------------

    private String chooseTanMethod(String rawOptions) {
        // GEPRÜFT (DKB pushTAN, Commerzbank photoTAN, Deutsche Bank BestSign, 01.12.2026): Format
        // "Code:Name|Code:Name"; AbstractPinTanPassport.chooseTANMethod baut die Liste so auf und prüft
        // die Antwort gegen die Liste, ein falsch gelesener Code hätte den Abruf abgebrochen.
        List<BankInteraction.Choice> options = parseOptions(rawOptions, true);
        if (options.isEmpty()) {
            return ""; // wie im Beispiel: Standardverfahren der Bank
        }
        String code;
        if (options.size() == 1) {
            code = options.getFirst().code();
        } else if (options.stream().anyMatch(o -> o.code().equals(login.preferredTanMethod()))) {
            code = login.preferredTanMethod();
        } else {
            code = prompter.choose(context(), "TAN-Verfahren", "Welches TAN-Verfahren möchtest du verwenden?", options)
                    .map(BankInteraction.Choice::code)
                    .orElseThrow(UserCancelledException::new);
        }
        chosenTanMethod = code;
        chosenTanMethodName = options.stream().filter(o -> o.code().equals(code)).findFirst()
                .map(BankInteraction.Choice::label).orElse(null);
        return code;
    }

    private String chooseTanMedium(String rawOptions) {
        // UNGEPRÜFT (gegen echte Bank): Format "Name|Name", die Antwort ist der Name des Mediums.
        // In den Quellen von hbci4j 4.1.8 nachgelesen: HBCIDialogTanMedia/GVTANMediaList legen die
        // Namen aktiver Medien mit "|" getrennt in der UPD ab, AbstractPinTanPassport übergibt sie.
        List<BankInteraction.Choice> options = parseOptions(rawOptions, false);
        if (options.isEmpty()) {
            return "";
        }
        if (options.size() == 1) {
            return options.getFirst().code();
        }
        return prompter.choose(context(), "TAN-Medium", "Welches TAN-Medium möchtest du verwenden?", options)
                .map(BankInteraction.Choice::code)
                .orElseThrow(UserCancelledException::new);
    }

    /** Bank-Zugang und TAN-Verfahren für die Dialoge. */
    TanContext context() {
        return TanContext.of(login).withTanMethod(chosenTanMethodName);
    }

    private String askTan(String challenge) {
        String text = (challenge == null || challenge.isBlank()) ? "Bitte die TAN eingeben." : challenge;
        return prompter.askTan(context(), text).orElseThrow(UserCancelledException::new);
    }

    /** photoTAN (GEPRÜFT: Commerzbank, 01.12.2026): {@code hhduc} enthält die Bilddaten inklusive Angaben zum Bildformat. */
    private String askPhotoTan(String challenge, String hhduc) {
        MatrixCode code;
        try {
            code = new MatrixCode(hhduc);
        } catch (Exception e) {
            throw new HBCI_Exception("photoTAN-Grafik der Bank konnte nicht gelesen werden.", e);
        }
        return askImageTan(challenge, code.getImage());
    }

    /** QR-TAN: {@code hhduc} enthält die Bilddaten, der Hinweistext wird von hbci4j bereinigt. */
    private String askQrTan(String challenge, String hhduc) {
        QRCode code;
        try {
            code = new QRCode(hhduc, challenge);
        } catch (Exception e) {
            throw new HBCI_Exception("QR-Code der Bank konnte nicht gelesen werden.", e);
        }
        return askImageTan(code.getMessage(), code.getImage());
    }

    private String askImageTan(String challenge, byte[] image) {
        String text = (challenge == null || challenge.isBlank())
                ? "Bitte die Grafik mit der TAN-App scannen und die TAN eingeben." : challenge;
        return prompter.askPhotoTan(context(), text, image).orElseThrow(UserCancelledException::new);
    }

    /** App-Freigabe (decoupled; GEPRÜFT: DKB pushTAN, Deutsche Bank BestSign, 01.12.2026). */
    private void confirmDecoupled(String message) {
        String text = (message == null || message.isBlank())
                ? "Bitte den Auftrag in deiner Banking-App freigeben." : message;
        if (!prompter.confirmDecoupled(context(), text)) {
            throw new UserCancelledException();
        }
    }

    /**
     * UNGEPRÜFT: Laut Doku von {@code HAVE_VOP_RESULT} liegt das Ergebnis unter
     * {@code KEY_VOP_RESULT} im Passport; {@code GVVoP} legt dort ein {@link GVRVoP.VoPResult} ab.
     */
    private boolean confirmPayee(HBCIPassport passport, String bankText) {
        List<PayeeCheck.Item> items = new ArrayList<>();
        Object data = passport instanceof HBCIPassportInternal internal
                ? internal.getPersistentData(AbstractHBCIPassport.KEY_VOP_RESULT) : null;
        if (data instanceof GVRVoP.VoPResult result) {
            for (GVRVoP.VoPResultItem item : result.getItems()) {
                items.add(new PayeeCheck.Item(toStatus(item.getStatus()), item.getOriginal(), item.getName(),
                        item.getIban(), item.getText()));
            }
        }
        return prompter.confirmPayee(new PayeeCheck(bankText == null ? "" : bankText, items));
    }

    private static PayeeCheck.Status toStatus(GVRVoP.VoPStatus status) {
        if (status == null) {
            return PayeeCheck.Status.NOT_APPLICABLE;
        }
        return switch (status) {
            case MATCH -> PayeeCheck.Status.MATCH;
            case CLOSE_MATCH -> PayeeCheck.Status.CLOSE_MATCH;
            case NO_MATCH -> PayeeCheck.Status.NO_MATCH;
            case PENDING -> PayeeCheck.Status.PENDING;
            default -> PayeeCheck.Status.NOT_APPLICABLE;
        };
    }

    private static List<BankInteraction.Choice> parseOptions(String raw, boolean withCode) {
        List<BankInteraction.Choice> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String part : raw.split("\\|")) {
            String option = part.trim();
            if (option.isEmpty()) {
                continue;
            }
            int colon = option.indexOf(':');
            if (withCode && colon > 0) {
                result.add(new BankInteraction.Choice(option.substring(0, colon).trim(),
                        option.substring(colon + 1).trim()));
            } else {
                result.add(new BankInteraction.Choice(option, option));
            }
        }
        return result;
    }

    private static void answer(StringBuffer retData, String value) {
        retData.replace(0, retData.length(), value);
    }
}
