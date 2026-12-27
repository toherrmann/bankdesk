package de.bankdesk;

import com.sun.management.HotSpotDiagnosticMXBean;
import javafx.application.Application;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;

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
