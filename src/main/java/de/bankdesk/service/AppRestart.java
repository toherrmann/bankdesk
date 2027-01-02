package de.bankdesk.service;

import de.bankdesk.AppHome;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Neustart des installierten BankDesk, z. B. nach einem Update oder dem Zurückspielen einer Datensicherung. Das alte
 * BankDesk legt eine Merkdatei an, startet das neue und wartet, bis dieses sie mit seinem ersten Fenster löscht
 * ({@link #windowShown()}). So lange kann es ein Wartefenster zeigen und bemerkt einen gescheiterten Start.
 */
@Slf4j
@UtilityClass
public class AppRestart {

    /**
     * Merker des jpackage-Starters unter Linux: Er startet sich selbst ein zweites Mal und erkennt das an dieser
     * Variable. Erbt der Neustart sie, überspringt der Starter die Konfiguration und zeigt nur die Hilfe von java
     * (nachgestellt 01.01.2027 mit jpackage 27, gemeldet unter Fedora).
     */
    static final String LAUNCHER_MARKER = "_JPACKAGE_LAUNCHER";
    static final String PENDING_FILE = "neustart.signal";
    private static final Duration TIMEOUT = Duration.ofSeconds(90);
    private static final long POLL_MILLIS = 150;

    /** {@code false}, wenn kein Starter bekannt ist (Entwicklung). */
    public static boolean available() {
        return launcher() != null;
    }

    /**
     * Startet BankDesk neu (jpackage-Starter mit seinen eigenen Argumenten) und wartet auf sein erstes Fenster. Erst
     * aufrufen, wenn die Datenbank geschlossen ist; nie im FX-Thread.
     *
     * @return {@code true}, sobald das neue BankDesk ein Fenster zeigt
     */
    public static boolean startAndAwaitWindow() throws InterruptedException {
        Path pending = pendingFile(AppHome.home());
        try {
            for (List<String> command : commands(launcher(), System.getProperty("os.name", ""))) {
                if (startAndAwait(command, pending)) {
                    return true;
                }
            }
            return false;
        } finally {
            delete(pending);
        }
    }

    private static boolean startAndAwait(List<String> command, Path pending) throws InterruptedException {
        try {
            Files.writeString(pending, "");
            Process process = command(command).start();
            boolean shown = await(pending, process::isAlive, TIMEOUT);
            if (!shown) {
                log.warn("Neustart mit {}: kein Fenster, Prozess {}", command.getFirst(),
                        process.isAlive() ? "läuft noch" : "beendet mit " + process.exitValue());
                process.destroy(); // nie zwei BankDesk nebeneinander
            }
            return shown;
        } catch (IOException e) {
            log.warn("Neustart mit {} fehlgeschlagen", command.getFirst(), e);
            return false;
        }
    }

    /**
     * Befehle der Reihe nach, der nächste nur, wenn der vorige kein Fenster brachte. Unter Linux zuerst in einem eigenen
     * systemd-Scope: Läuft BankDesk als systemd-Dienst, beendet systemd mit dem alten Prozess sonst auch den neuen
     * (nachgestellt 01.01.2027 mit systemd-run). GEPRÜFT (Fedora mit GNOME, 02.01.2027): Der Neustart klappt mit 1.3.2,
     * mit 1.3.1 (ohne Scope) nicht; ob GNOME BankDesk als Dienst startet, ist nicht festgestellt.
     */
    static List<List<String>> commands(String launcher, String os) {
        List<String> direct = List.of(launcher);
        return os.toLowerCase(Locale.ROOT).startsWith("linux")
                ? List.of(List.of("systemd-run", "--user", "--scope", "--quiet", "--collect", "--", launcher), direct)
                : List.of(direct);
    }

    /** Meldet dem alten BankDesk das erste Fenster. {@code true}, wenn dieses BankDesk durch einen Neustart läuft. */
    public static boolean windowShown() {
        return delete(pendingFile(AppHome.home()));
    }

    static Path pendingFile(Path home) {
        return home.resolve(PENDING_FILE);
    }

    static boolean await(Path pending, BooleanSupplier alive, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            boolean running = alive.getAsBoolean(); // vor der Datei lesen: Fenster gezeigt und gleich beendet zählt
            if (Files.notExists(pending)) {
                return true;
            }
            if (!running) {
                return false;
            }
            Thread.sleep(POLL_MILLIS);
        }
        return false;
    }

    static ProcessBuilder command(List<String> command) {
        ProcessBuilder builder = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectErrorStream(true);
        withoutMarker(builder.environment());
        return builder;
    }

    static void withoutMarker(Map<String, String> environment) {
        environment.remove(LAUNCHER_MARKER);
    }

    private static String launcher() {
        return System.getProperty("jpackage.app-path");
    }

    private static boolean delete(Path file) {
        try {
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Merkdatei des Neustarts nicht gelöscht: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
