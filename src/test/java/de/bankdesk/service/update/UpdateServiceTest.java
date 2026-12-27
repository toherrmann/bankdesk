package de.bankdesk.service.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Ohne Netz: {@link UpdateHttp} liefert feste Antworten; Release-JSON im Aufbau von GitHub (erfundene Version 1.1.0). */
class UpdateServiceTest {

    private static final String BASE = "https://github.com/toherrmann/bankdesk/releases/download/v1.1.0/";
    private static final byte[] DEB = "deb-paket".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path home;

    private final Map<URI, String> texts = new HashMap<>();
    private final Map<URI, byte[]> files = new HashMap<>();
    private final List<URI> requested = new java.util.ArrayList<>();

    private final UpdateHttp http = new UpdateHttp() {
        @Override
        public String get(URI uri) throws IOException {
            requested.add(uri);
            String text = texts.get(uri);
            if (text == null) {
                throw new IOException("HTTP 404");
            }
            return text;
        }

        @Override
        public void download(URI uri, Path target, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
            requested.add(uri);
            if (cancelled.getAsBoolean()) {
                throw new CancellationException();
            }
            byte[] data = files.get(uri);
            Files.write(target, data);
            progress.accept(data.length);
        }
    };

    private UpdateService service(String version, InstallKind kind, String os, String arch, String path) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/update/release-latest.json")) {
            texts.put(UpdateService.LATEST_API, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        return new UpdateService(http, version, kind, os, arch, home.resolve("updates"), path);
    }

    private void sums(String hash) {
        texts.put(URI.create(BASE + "SHA256SUMS.txt"), hash + "  BankDesk-1.1.0-linux-x64.deb\n"
                + "0".repeat(64) + "  BankDesk-1.1.0-linux-x64.rpm\n");
        files.put(URI.create(BASE + "BankDesk-1.1.0-linux-x64.deb"), DEB);
    }

    private static String sha256(byte[] data) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
    }

    @Test
    void meldetNeuereVersionMitPassendemPaket() throws Exception {
        UpdateCheck check = service("1.0.0", InstallKind.MSI, "windows", "x64", null).check();

        assertThat(check.updateAvailable()).isTrue();
        assertThat(check.installable()).isTrue();
        assertThat(check.release().version()).isEqualTo(new Version(1, 1, 0));
        assertThat(check.release().published()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(check.release().notes()).isEqualTo("## Neu\n- Update-Funktion");
        assertThat(check.asset()).get().extracting(ReleaseInfo.Asset::name).isEqualTo("BankDesk-1.1.0-windows-x64.msi");
        assertThat(requested).containsExactly(UpdateService.LATEST_API);
    }

    @Test
    void paketJeSystem() throws Exception {
        assertThat(service("1.0.0", InstallKind.DMG, "macos", "arm64", null).check().asset()).get()
                .extracting(ReleaseInfo.Asset::name).isEqualTo("BankDesk-1.1.0-macos-arm64.dmg");
        assertThat(service("1.0.0", InstallKind.RPM, "linux", "x64", null).check().asset()).get()
                .extracting(ReleaseInfo.Asset::name).isEqualTo("BankDesk-1.1.0-linux-x64.rpm");
        UpdateCheck portable = service("1.0.0", InstallKind.PORTABLE, "linux", "x64", null).check();
        assertThat(portable.updateAvailable()).isTrue();
        assertThat(portable.installable()).isFalse();
        // macOS mit Intel: kein Paket im Release
        assertThat(service("1.0.0", InstallKind.DMG, "macos", "x64", null).check().installable()).isFalse();
    }

    @Test
    void aktuelleOderNeuereVersionOhneUpdate() throws Exception {
        assertThat(service("1.1.0", InstallKind.DEB, "linux", "x64", null).check().updateAvailable()).isFalse();
        assertThat(service("1.2.0", InstallKind.DEB, "linux", "x64", null).check().updateAvailable()).isFalse();
        UpdateService development = service("1.0.0-SNAPSHOT", InstallKind.NONE, "linux", "x64", null);
        assertThat(development.checksOnStart()).isFalse();
        assertThat(development.check().updateAvailable()).isFalse();
        assertThat(development.lastCheck()).isPresent();
    }

    @Test
    void laedtUndPrueftDiePruefsumme() throws Exception {
        UpdateService service = service("1.0.0", InstallKind.DEB, "linux", "x64", null);
        sums(sha256(DEB));
        Files.createDirectories(home.resolve("updates"));
        Files.writeString(home.resolve("updates/BankDesk-1.0.5-linux-x64.deb"), "alt");
        long[] loaded = {0};

        Path file = service.download(service.check(), bytes -> loaded[0] = bytes, () -> false);

        assertThat(file).isEqualTo(home.resolve("updates/BankDesk-1.1.0-linux-x64.deb"));
        assertThat(Files.readAllBytes(file)).isEqualTo(DEB);
        assertThat(loaded[0]).isEqualTo(DEB.length);
        assertThat(home.resolve("updates/BankDesk-1.0.5-linux-x64.deb")).doesNotExist();
    }

    @Test
    void falschePruefsummeVerwirftDenDownload() throws Exception {
        UpdateService service = service("1.0.0", InstallKind.DEB, "linux", "x64", null);
        sums("a".repeat(64));

        UpdateCheck check = service.check();
        assertThatThrownBy(() -> service.download(check, bytes -> { }, () -> false))
                .isInstanceOf(IOException.class).hasMessageContaining("Prüfsumme");
        try (var left = Files.list(home.resolve("updates"))) {
            assertThat(left).isEmpty();
        }
    }

    @Test
    void ohnePruefsummeKeinDownload() throws Exception {
        UpdateService service = service("1.0.0", InstallKind.DEB, "linux", "x64", null);
        texts.put(URI.create(BASE + "SHA256SUMS.txt"), "0".repeat(64) + "  andere-datei.deb\n");

        UpdateCheck check = service.check();
        assertThatThrownBy(() -> service.download(check, bytes -> { }, () -> false))
                .hasMessageContaining("Keine Prüfsumme");
        assertThat(requested).doesNotContain(URI.create(BASE + "BankDesk-1.1.0-linux-x64.deb"));
    }

    @Test
    void abbruchLoeschtTeildownload() throws Exception {
        UpdateService service = service("1.0.0", InstallKind.DEB, "linux", "x64", null);
        sums(sha256(DEB));

        UpdateCheck check = service.check();
        assertThatThrownBy(() -> service.download(check, bytes -> { }, () -> true))
                .isInstanceOf(CancellationException.class);
        try (var left = Files.list(home.resolve("updates"))) {
            assertThat(left).isEmpty();
        }
    }

    @Test
    void nurDownloadsAusDenEigenenReleases() {
        assertThatThrownBy(() -> UpdateService.requireReleaseDownload(URI.create("https://example.org/toherrmann/bankdesk/releases/download/v1/x.deb")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> UpdateService.requireReleaseDownload(URI.create("http://github.com/toherrmann/bankdesk/releases/download/v1/x.deb")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> UpdateService.requireReleaseDownload(URI.create("https://github.com/andere/bankdesk/releases/download/v1/x.deb")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> UpdateService.requireReleaseDownload(URI.create("https://github.com/toherrmann/bankdesk/releases/download/../../x.deb")))
                .isInstanceOf(IOException.class);
    }

    @Test
    void liestPruefsummenImFormatVonSha256sum() {
        String sums = "ABCDEF" + "0".repeat(58) + "  a.deb\n" + "1".repeat(64) + " *b.msi\r\nkaputt\n";

        assertThat(UpdateService.checksumFor(sums, "a.deb")).contains("abcdef" + "0".repeat(58));
        assertThat(UpdateService.checksumFor(sums, "b.msi")).contains("1".repeat(64));
        assertThat(UpdateService.checksumFor(sums, "c.rpm")).isEmpty();
    }

    @Test
    void installBefehlJeArt() throws Exception {
        Path bin = Files.createDirectories(home.resolve("bin"));
        for (String program : List.of("pkexec", "apt-get")) {
            Files.createFile(bin.resolve(program)).toFile().setExecutable(true);
        }
        Path file = home.resolve("updates/paket");

        List<String> deb = service("1.0.0", InstallKind.DEB, "linux", "x64", bin.toString()).installCommand(file);
        assertThat(deb).containsExactly("pkexec", "apt-get", "install", "-y", file.toString());
        assertThat(UpdateService.waitsForInstaller(deb)).isTrue();
        // ohne dnf: Software-Center des Systems
        assertThat(service("1.0.0", InstallKind.RPM, "linux", "x64", bin.toString()).installCommand(file))
                .containsExactly("xdg-open", file.toString());
        List<String> msi = service("1.0.0", InstallKind.MSI, "windows", "x64", null).installCommand(file);
        // ausführliches Protokoll, weil BankDesk sich vor der Installation beendet
        assertThat(msi).containsExactly("msiexec", "/i", file.toString(), "/l*v",
                home.resolve("updates/install.log").toAbsolutePath().toString());
        assertThat(UpdateService.waitsForInstaller(msi)).isFalse();
        assertThat(service("1.0.0", InstallKind.DMG, "macos", "arm64", null).installCommand(file))
                .containsExactly("open", file.toString());
    }
}
