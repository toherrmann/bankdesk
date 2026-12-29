package de.bankdesk;

import com.sun.management.HotSpotDiagnosticMXBean;
import javafx.application.Application;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

/**
 * Einstiegspunkt. Spring Boot wird nicht direkt gestartet, sondern aus
 * {@link FxApplication#init()} heraus, damit JavaFX den Haupt-Thread besitzt.
 */
@SpringBootApplication
public class BankDeskApplication {

    public static void main(String[] args) {
        // Vor allem anderen: Spring und Logback lösen ${bankdesk.home} auf (Datenbank, Logs, Passports).
        AppHome.initialize();
        prepareSharedArchive();
        Application.launch(FxApplication.class, args);
        // Nach stop() (Spring und Datenbank geschlossen) beenden, auch wenn eine Bibliothek noch einen Thread ohne
        // Daemon-Kennzeichen laufen lässt: Unter openSUSE/KDE lief der Prozess nach „Shutdown completed“ weiter
        // (Bug 16, 29.12.2026). Shutdown-Hooks (Neustart nach Update) und das CDS-Archiv laufen trotzdem.
        reportRemainingThreads();
        System.exit(0);
    }

    /** Nennt auf stderr Threads, die das Ende der JVM sonst aufgehalten hätten (Logback ist dann schon beendet). */
    static void reportRemainingThreads() {
        String names = Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && !t.isDaemon() && t != Thread.currentThread()
                        && !"DestroyJavaVM".equals(t.getName()))
                .map(Thread::getName)
                .sorted()
                .collect(Collectors.joining(", "));
        if (!names.isEmpty()) {
            System.err.println("BankDesk beendet, offene Threads: " + names);
        }
    }

    /**
     * Legt den Ordner des CDS-Archivs an (Feature 40, {@code -XX:SharedArchiveFile} aus bootRun bzw. der .cfg der
     * Pakete). Die JVM schreibt das Archiv beim Beenden, legt fehlende Ordner aber nicht an. Scheitert das, startet
     * BankDesk nur langsamer.
     */
    static void prepareSharedArchive() {
        try {
            HotSpotDiagnosticMXBean vm = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            // Mit AutoCreateSharedArchive steht der Pfad intern unter ArchiveClassesAtExit, SharedArchiveFile ist leer.
            for (String option : new String[] {"ArchiveClassesAtExit", "SharedArchiveFile"}) {
                String file = vm.getVMOption(option).getValue();
                Path parent = file.isBlank() ? null : Path.of(file).toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
            }
        } catch (IOException | RuntimeException e) {
            // ohne Archiv geht es auch, nur langsamer; Logging ist hier noch nicht eingerichtet
            System.err.println("CDS-Archiv: Ordner nicht angelegt (" + e + ")");
        }
    }
}
