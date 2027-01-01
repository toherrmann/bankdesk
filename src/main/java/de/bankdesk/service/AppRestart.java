package de.bankdesk.service;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.Map;

/** Neustart des installierten BankDesk, z. B. nach einem Update oder dem Zurückspielen einer Datensicherung. */
@Slf4j
@UtilityClass
public class AppRestart {

    /**
     * Merker des jpackage-Starters unter Linux: Er startet sich selbst ein zweites Mal und erkennt das an dieser
     * Variable. Erbt der Neustart sie, überspringt der Starter die Konfiguration und zeigt nur die Hilfe von java
     * (nachgestellt 01.01.2027 mit jpackage 27, gemeldet unter Fedora).
     */
    static final String LAUNCHER_MARKER = "_JPACKAGE_LAUNCHER";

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
                command(launcher).start();
            } catch (IOException e) {
                log.warn("Neustart fehlgeschlagen", e);
            }
        }, "bankdesk-restart"));
        return true;
    }

    static ProcessBuilder command(String launcher) {
        ProcessBuilder builder = new ProcessBuilder(launcher).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectErrorStream(true);
        withoutMarker(builder.environment());
        return builder;
    }

    static void withoutMarker(Map<String, String> environment) {
        environment.remove(LAUNCHER_MARKER);
    }
}
