package de.bankdesk.service;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;

/** Neustart des installierten BankDesk, z. B. nach einem Update oder dem Zurückspielen einer Datensicherung. */
@Slf4j
@UtilityClass
public class AppRestart {

    /**
     * Startet BankDesk nach dem Beenden neu (jpackage-Starter mit seinen eigenen Argumenten). Erst beim Beenden der JVM,
     * wenn die Datenbank geschlossen ist. {@code false}, wenn kein Starter bekannt ist (Entwicklung).
     */
    public static boolean onExit() {
        String launcher = System.getProperty("jpackage.app-path");
        if (launcher == null) {
            return false;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                new ProcessBuilder(launcher).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectErrorStream(true).start();
            } catch (IOException e) {
                log.warn("Neustart fehlgeschlagen", e);
            }
        }, "bankdesk-restart"));
        return true;
    }
}
