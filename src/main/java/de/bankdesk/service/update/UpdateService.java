package de.bankdesk.service.update;

import de.bankdesk.AppHome;
import de.bankdesk.service.AboutService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;

/**
 * Sucht auf GitHub nach einer neueren Version und installiert sie (Feature 34). Netzzugriffe nur zu GitHub: die Abfrage
 * des neuesten Releases über api.github.com (ohne persönliche Angaben) und Downloads aus den Releases von
 * {@code toherrmann/bankdesk}. Jedes Paket wird gegen {@code SHA256SUMS.txt} desselben Releases geprüft. Alle Methoden
 * mit Netz- oder Prozesszugriff blockieren und laufen nie im FX-Thread.
 */
@Slf4j
@Service
public class UpdateService {

    public static final String RELEASES_PAGE = AboutService.REPOSITORY + "/releases/latest";
    static final URI LATEST_API = URI.create("https://api.github.com/repos/toherrmann/bankdesk/releases/latest");
    static final String DOWNLOAD_PATH = "/toherrmann/bankdesk/releases/download/";
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    private final UpdateHttp http;
    private final String installedVersion;
    private final InstallKind kind;
    private final String os;
    private final String arch;
    private final Path updateDir;
    private final String path;
    private volatile UpdateCheck lastCheck;

    @Autowired
    public UpdateService(Environment environment) {
        String version = environment.getProperty("bankdesk.version", "Entwicklung");
        Properties system = System.getProperties();
        this(UpdateHttp.jdk("BankDesk/" + version), version,
                InstallDetector.detect(system, InstallDetector.appDir(), InstallDetector.SYSTEM),
                InstallDetector.os(system), InstallDetector.arch(system), AppHome.home().resolve("updates"),
                System.getenv("PATH"));
    }

    UpdateService(UpdateHttp http, String installedVersion, InstallKind kind, String os, String arch, Path updateDir,
                  String path) {
        this.http = http;
        this.installedVersion = installedVersion;
        this.kind = kind;
        this.os = os;
        this.arch = arch;
        this.updateDir = updateDir;
        this.path = path;
        log.info("Installationsart {}, {}-{}", kind, os, arch);
    }

    public InstallKind installKind() {
        return kind;
    }

    /** Installierte Version; leer bei Entwicklungsständen. */
    public Optional<Version> installedVersion() {
        return Version.parse(installedVersion);
    }

    /** Beim Start prüfen? Nur im installierten Programm mit Release-Version. */
    public boolean checksOnStart() {
        return kind != InstallKind.NONE && installedVersion().isPresent();
    }

    /** Ergebnis der letzten Prüfung in diesem Programmlauf. */
    public Optional<UpdateCheck> lastCheck() {
        return Optional.ofNullable(lastCheck);
    }

    /** Fragt das neueste Release ab. Blockiert. */
    public UpdateCheck check() throws IOException, InterruptedException {
        ReleaseInfo release = ReleaseInfo.parse(http.get(LATEST_API));
        UpdateCheck result = new UpdateCheck(installedVersion(), release, kind, release.assetFor(os, arch, kind));
        lastCheck = result;
        log.info("Update-Prüfung: installiert {}, neuestes Release {}{}", installedVersion, release.version(),
                result.updateAvailable() ? " (Update verfügbar)" : "");
        return result;
    }

    /**
     * Lädt das Paket nach {@code ${bankdesk.home}/updates} und prüft die Prüfsumme. Ältere Downloads dort werden gelöscht.
     * Blockiert; bei Abbruch {@link java.util.concurrent.CancellationException}.
     */
    public Path download(UpdateCheck check, LongConsumer progress, BooleanSupplier cancelled)
            throws IOException, InterruptedException {
        ReleaseInfo.Asset asset = check.asset()
                .orElseThrow(() -> new IOException("Im Release " + check.release().version() + " fehlt das Paket für dieses System."));
        ReleaseInfo.Asset sums = check.release().asset(ReleaseInfo.CHECKSUMS)
                .orElseThrow(() -> new IOException("Im Release fehlt " + ReleaseInfo.CHECKSUMS + "."));
        requireReleaseDownload(asset.url());
        requireReleaseDownload(sums.url());
        if (!SAFE_NAME.matcher(asset.name()).matches()) {
            throw new IOException("Unerwarteter Dateiname im Release: " + asset.name());
        }
        String expected = checksumFor(http.get(sums.url()), asset.name())
                .orElseThrow(() -> new IOException("Keine Prüfsumme für " + asset.name() + " im Release."));

        Files.createDirectories(updateDir);
        deleteOldDownloads();
        Path partial = updateDir.resolve(asset.name() + ".part");
        Path target = updateDir.resolve(asset.name());
        try {
            http.download(asset.url(), partial, progress, cancelled);
            String actual = sha256(partial);
            if (!actual.equalsIgnoreCase(expected)) {
                log.warn("Prüfsumme von {} stimmt nicht, Download verworfen", asset.name());
                throw new IOException("Die Prüfsumme von " + asset.name()
                        + " stimmt nicht mit SHA256SUMS.txt überein. Der Download wurde verworfen.");
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
            log.info("Update {} geladen ({} Bytes), Prüfsumme stimmt", asset.name(), Files.size(target));
            return target;
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    /**
     * Befehl, der das geladene Paket installiert (bzw. den Installer des Systems öffnet). Unter Windows schreibt
     * msiexec ein ausführliches Protokoll nach {@code updates/install.log}: BankDesk beendet sich vor der Installation
     * und kann Fehler nicht selbst melden (z. B. 1723 mit Smart App Control beim Update von 1.1.0 oder älter).
     */
    public List<String> installCommand(Path file) {
        String name = file.toAbsolutePath().toString();
        return switch (kind) {
            case MSI -> List.of("msiexec", "/i", name, "/l*v", installLog().toString());
            case DMG -> List.of("open", name);
            case DEB -> onPath("pkexec") && onPath("apt-get")
                    ? List.of("pkexec", "apt-get", "install", "-y", name) : List.of("xdg-open", name);
            case RPM -> onPath("pkexec") && onPath("dnf")
                    ? List.of("pkexec", "dnf", "install", "-y", name) : List.of("xdg-open", name);
            case PORTABLE, NONE -> throw new IllegalStateException("Keine Installation für " + kind);
        };
    }

    /**
     * Installiert der Befehl selbst und lässt sich abwarten (Linux mit {@code pkexec})? Sonst öffnet er nur den Installer
     * des Systems, und BankDesk beendet sich, damit seine Dateien ersetzt werden können.
     */
    public static boolean waitsForInstaller(List<String> command) {
        return "pkexec".equals(command.getFirst());
    }

    /** Startet den Installer, ohne zu warten. */
    public void startInstaller(List<String> command) throws IOException {
        log.info("Installer für {} gestartet", kind);
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }

    /** Protokoll der letzten Installation; ein neuer Download löscht es. */
    public Path installLog() {
        return updateDir.resolve("install.log").toAbsolutePath();
    }

    /** Führt die Installation aus und wartet (Passwortabfrage über pkexec). Ausgabe in {@code updates/install.log}. */
    public int runInstaller(List<String> command) throws IOException, InterruptedException {
        Files.createDirectories(updateDir);
        Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(installLog().toFile()).start();
        int exit = process.waitFor();
        log.info("Installation für {} beendet mit Code {}", kind, exit);
        return exit;
    }

    /**
     * Startet BankDesk nach dem Beenden neu (jpackage-Starter mit seinen eigenen Argumenten). Erst beim Beenden der JVM,
     * wenn die Datenbank geschlossen ist. {@code false}, wenn kein Starter bekannt ist.
     */
    public boolean restartOnExit() {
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

    /** Nur Downloads aus den Releases dieses Repositorys, nur per https. */
    static void requireReleaseDownload(URI url) throws IOException {
        String rawPath = url.getRawPath();
        if (!"https".equalsIgnoreCase(url.getScheme()) || !"github.com".equalsIgnoreCase(url.getHost())
                || url.getPort() != -1 || url.getRawUserInfo() != null || rawPath == null
                || !rawPath.startsWith(DOWNLOAD_PATH) || rawPath.contains("..") || rawPath.contains("%")) {
            throw new IOException("Unerwartete Download-Adresse: " + url);
        }
    }

    /** Prüfsumme aus einer Datei im Format von {@code sha256sum} ({@code <hex>  <name>} bzw. {@code <hex> *<name>}). */
    static Optional<String> checksumFor(String sums, String name) {
        for (String line : sums.split("\\R")) {
            String[] parts = line.strip().split("\\s+", 2);
            if (parts.length == 2 && parts[0].matches("[0-9a-fA-F]{64}")) {
                String file = parts[1].startsWith("*") ? parts[1].substring(1) : parts[1];
                if (file.strip().equals(name)) {
                    return Optional.of(parts[0].toLowerCase(Locale.ROOT));
                }
            }
        }
        return Optional.empty();
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void deleteOldDownloads() throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(updateDir)) {
            for (Path file : files) {
                if (Files.isRegularFile(file)) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    private boolean onPath(String program) {
        return InstallDetector.onPath(program, path);
    }
}
