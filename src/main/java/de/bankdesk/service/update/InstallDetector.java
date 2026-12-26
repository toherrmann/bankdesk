package de.bankdesk.service.update;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Erkennt, wie BankDesk installiert ist. jpackage setzt im installierten Programm {@code jpackage.app-path}; ohne sie läuft
 * BankDesk aus dem Quellcode. Portable Archive enthalten im App-Ordner die Datei {@value #PORTABLE_MARKER}
 * ({@code src/packaging/portable}), Installer nicht.
 */
@Slf4j
@UtilityClass
public class InstallDetector {

    static final String PORTABLE_MARKER = "portable";

    /** Führt ein Programm aus; Ausgabe bei Exit-Code 0, sonst leer. */
    @FunctionalInterface
    public interface Commands {
        Optional<String> output(List<String> command);
    }

    /** Echte Programme des Systems, höchstens 5 s. */
    public static final Commands SYSTEM = command -> {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Optional.empty();
            }
            return process.exitValue() == 0 ? Optional.of(output) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    };

    public static InstallKind detect(Properties system, Optional<Path> appDir, Commands commands) {
        if (system.getProperty("jpackage.app-path") == null) {
            return InstallKind.NONE;
        }
        if (appDir.map(dir -> Files.exists(dir.resolve(PORTABLE_MARKER))).orElse(false)) {
            return InstallKind.PORTABLE;
        }
        return switch (os(system)) {
            case "windows" -> InstallKind.MSI;
            case "macos" -> InstallKind.DMG;
            default -> {
                if (commands.output(List.of("dpkg-query", "-W", "-f=${Status}", "bankdesk"))
                        .filter(status -> status.contains("ok installed")).isPresent()) {
                    yield InstallKind.DEB;
                }
                yield commands.output(List.of("rpm", "-q", "bankdesk")).isPresent() ? InstallKind.RPM : InstallKind.PORTABLE;
            }
        };
    }

    /** Betriebssystem wie in den Dateinamen der Release-Pakete: {@code windows}, {@code macos}, {@code linux}. */
    public static String os(Properties system) {
        String name = system.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.startsWith("windows")) {
            return "windows";
        }
        return name.startsWith("mac") ? "macos" : "linux";
    }

    /** Architektur wie in den Dateinamen der Release-Pakete: {@code x64}, {@code arm64}. */
    public static String arch(Properties system) {
        String arch = system.getProperty("os.arch", "");
        return switch (arch) {
            case "amd64", "x86_64" -> "x64";
            case "aarch64", "arm64" -> "arm64";
            default -> arch;
        };
    }

    /** App-Ordner im Paket: die Jars liegen in {@code <App-Ordner>/lib}. Leer, wenn BankDesk nicht aus einer Jar läuft. */
    public static Optional<Path> appDir() {
        try {
            CodeSource source = InstallDetector.class.getProtectionDomain().getCodeSource();
            if (source == null) {
                return Optional.empty();
            }
            Path location = Path.of(source.getLocation().toURI());
            if (!Files.isRegularFile(location) || location.getParent() == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(location.getParent().getParent());
        } catch (URISyntaxException | RuntimeException e) {
            log.debug("App-Ordner nicht bestimmbar", e);
            return Optional.empty();
        }
    }

    /** Liegt ein ausführbares Programm dieses Namens im {@code PATH}? */
    public static boolean onPath(String program, String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        for (String dir : path.split(File.pathSeparator)) {
            if (!dir.isBlank() && Files.isExecutable(Path.of(dir, program))) {
                return true;
            }
        }
        return false;
    }
}
