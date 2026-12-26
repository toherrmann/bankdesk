package de.bankdesk.service;

import java.nio.file.Path;

/**
 * Angaben für den Dialog „Über BankDesk“.
 *
 * @param version    Programmversion (aus dem Build), in der Entwicklung mit „-SNAPSHOT“
 * @param production echte Banken (Profil {@code fints}) statt Test-Bank
 * @param dataDir    Datenordner ({@code bankdesk.home})
 */
public record AboutInfo(String version, boolean production, String java, String javaFx, String os, Path dataDir) {

    public String mode() {
        return production ? "Echtbetrieb – echte Banken" : "Testbetrieb – Test-Bank";
    }

    /** Text zum Kopieren, z. B. für eine Fehlermeldung auf GitHub; ohne persönliche Daten außer dem Datenordner. */
    public String asText() {
        return "BankDesk " + version + "\n"
                + "Betriebsart: " + mode() + "\n"
                + "Java: " + java + "\n"
                + "JavaFX: " + javaFx + "\n"
                + "Betriebssystem: " + os + "\n";
    }
}
