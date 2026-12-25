package de.bankdesk.service;

import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.Psd2PsuType;

/**
 * Eingaben des Zugangs-Dialogs (unbereinigt). Bei FinTS zählen BLZ, Benutzerkennung und FinTS-URL, bei PSD2
 * Application-ID, Redirect-URL, Land und Name der Bank, Kontoart und der private Schlüssel ({@code null} = gespeicherten
 * behalten), bei Amazon nur der Name.
 *
 * <p>Der Schlüssel wird nach dem Speichern überschrieben ({@link #wipe()}); {@link #toString()} zeigt ihn nie.
 */
public record BankAccessForm(AccessType type, String name, String bankCode, String userId, String fintsUrl,
                             String applicationId, String redirectUrl, String aspspCountry, String aspspName,
                             Psd2PsuType psuType, char[] privateKeyPem) {

    /** Vorgabe für die Redirect-URL: der lokale Rückleitungs-Server von BankDesk. */
    public static final String DEFAULT_REDIRECT_URL = "https://localhost:8765/bankdesk/callback";

    /** FinTS-Zugang. */
    public BankAccessForm(String name, String bankCode, String userId, String fintsUrl) {
        this(AccessType.FINTS, name, bankCode, userId, fintsUrl, null, null, null, null, null, null);
    }

    /** PSD2-Zugang (Enable Banking). */
    public static BankAccessForm psd2(String name, String applicationId, String redirectUrl, String aspspCountry,
                                      String aspspName, Psd2PsuType psuType, char[] privateKeyPem) {
        return new BankAccessForm(AccessType.PSD2, name, null, null, null, applicationId, redirectUrl, aspspCountry,
                aspspName, psuType, privateKeyPem);
    }

    /** PSD2-Zugang bei einer deutschen Bank als Geschäftskonto (wie vor der Auswahl von Land und Kontoart). */
    public static BankAccessForm psd2(String name, String applicationId, String redirectUrl, String aspspName,
                                      char[] privateKeyPem) {
        return psd2(name, applicationId, redirectUrl, BankAccessService.DEFAULT_COUNTRY, aspspName,
                Psd2PsuType.BUSINESS, privateKeyPem);
    }

    /** Amazon-Zugang: nur der Name, angemeldet wird beim Abruf im Browserfenster. */
    public static BankAccessForm amazon(String name) {
        return new BankAccessForm(AccessType.AMAZON, name, null, null, null, null, null, null, null, null, null);
    }

    public boolean isPsd2() {
        return type == AccessType.PSD2;
    }

    public boolean isAmazon() {
        return type == AccessType.AMAZON;
    }

    /** Überschreibt den Schlüssel im Speicher. */
    public void wipe() {
        if (privateKeyPem != null) {
            java.util.Arrays.fill(privateKeyPem, '\0');
        }
    }

    @Override
    public String toString() {
        return "BankAccessForm[type=" + type + ", name=" + name + ", key=" + (privateKeyPem == null ? "-" : "***")
                + "]";
    }
}
