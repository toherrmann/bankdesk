package de.bankdesk.fints;

import org.kapott.hbci.callback.AbstractHBCICallback;
import org.kapott.hbci.exceptions.HBCI_Exception;
import org.kapott.hbci.manager.MatrixCode;
import org.kapott.hbci.manager.QRCode;
import org.kapott.hbci.passport.HBCIPassport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Beantwortet die Rückfragen von hbci4j (Aufbau nach dem offiziellen Beispiel
 * {@code UmsatzAbrufPinTan}). Zugangsdaten kommen aus dem {@link BankConnector.BankLogin},
 * TAN-Verfahren und TANs über den {@link TanPrompter}.
 *
 * <p>Die PIN wird nie geloggt. Es werden nur Meldungen der Stufen Fehler/Warnung weitergegeben.
 */
final class BankDeskHbciCallback extends AbstractHBCICallback {

    private static final Logger LOG = LoggerFactory.getLogger(BankDeskHbciCallback.class);

    private final BankConnector.BankLogin login;
    private final TanPrompter prompter;

    BankDeskHbciCallback(BankConnector.BankLogin login, TanPrompter prompter) {
        this.login = login;
        this.prompter = prompter;
    }

    @Override
    public void callback(HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
        switch (reason) {
            // Die Passport-Datei wird (wie im Beispiel) mit der PIN geschützt.
            case NEED_PASSPHRASE_LOAD, NEED_PASSPHRASE_SAVE, NEED_PT_PIN -> answer(retData, new String(login.pin()));
            case NEED_BLZ -> answer(retData, login.bankCode());
            case NEED_USERID, NEED_CUSTOMERID -> answer(retData, login.userId());
            case NEED_PT_SECMECH -> answer(retData, chooseTanMethod(retData.toString()));
            case NEED_PT_TANMEDIA -> answer(retData, chooseTanMedium(retData.toString()));
            case NEED_PT_TAN -> answer(retData, askTan(msg));
            case NEED_PT_PHOTOTAN -> answer(retData, askPhotoTan(msg, retData.toString()));
            case NEED_PT_QRTAN -> answer(retData, askQrTan(msg, retData.toString()));
            case NEED_PT_DECOUPLED -> {
                // Bestätigung in der Banking-App: hbci4j wartet selbst, hier ist nichts zu liefern.
            }
            // Empfängerprüfung betrifft nur Überweisungen. Eine Namensabweichung wird nie
            // automatisch bestätigt (das Beispiel setzt hier "true" als Platzhalter).
            case HAVE_VOP_RESULT -> answer(retData, Boolean.toString(false));
            case HAVE_ERROR -> LOG.warn("FinTS-Fehler: {}", msg);
            default -> {
                // Übrige Rückfragen werden nicht beantwortet.
            }
        }
    }

    @Override
    public void log(String msg, int level, Date date, StackTraceElement trace) {
        // Nur Fehler und Warnungen (Stufen 1 und 2). Höhere Stufen können Protokolldaten enthalten.
        if (level <= 2) {
            LOG.warn("hbci4j: {}", msg);
        }
    }

    @Override
    public void status(HBCIPassport passport, int statusTag, Object[] o) {
        // Fortschrittsmeldungen werden nicht angezeigt.
    }

    // ---- Rückfragen -----------------------------------------------------------------------

    private String chooseTanMethod(String rawOptions) {
        // UNGEPRÜFT: Annahme, dass hbci4j die Verfahren als "Code:Name|Code:Name" liefert.
        List<TanPrompter.Choice> options = parseOptions(rawOptions, true);
        if (options.isEmpty()) {
            return ""; // wie im Beispiel: Standardverfahren der Bank
        }
        if (options.size() == 1) {
            return options.get(0).code();
        }
        return prompter.choose("TAN-Verfahren", "Welches TAN-Verfahren möchtest du verwenden?", options)
                .map(TanPrompter.Choice::code)
                .orElseThrow(UserCancelledException::new);
    }

    private String chooseTanMedium(String rawOptions) {
        // UNGEPRÜFT: Annahme "Name|Name"; die Antwort ist der Name des Mediums.
        List<TanPrompter.Choice> options = parseOptions(rawOptions, false);
        if (options.isEmpty()) {
            return "";
        }
        if (options.size() == 1) {
            return options.get(0).code();
        }
        return prompter.choose("TAN-Medium", "Welches TAN-Medium möchtest du verwenden?", options)
                .map(TanPrompter.Choice::code)
                .orElseThrow(UserCancelledException::new);
    }

    private String askTan(String challenge) {
        String text = (challenge == null || challenge.isBlank()) ? "Bitte die TAN eingeben." : challenge;
        return prompter.askTan(text).orElseThrow(UserCancelledException::new);
    }

    /** photoTAN: {@code hhduc} enthält die Bilddaten inklusive Angaben zum Bildformat. */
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
        return prompter.askPhotoTan(text, image).orElseThrow(UserCancelledException::new);
    }

    private static List<TanPrompter.Choice> parseOptions(String raw, boolean withCode) {
        List<TanPrompter.Choice> result = new ArrayList<>();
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
                result.add(new TanPrompter.Choice(option.substring(0, colon).trim(),
                        option.substring(colon + 1).trim()));
            } else {
                result.add(new TanPrompter.Choice(option, option));
            }
        }
        return result;
    }

    private static void answer(StringBuffer retData, String value) {
        retData.replace(0, retData.length(), value);
    }
}
