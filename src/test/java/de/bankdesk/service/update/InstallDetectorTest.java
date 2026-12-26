package de.bankdesk.service.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class InstallDetectorTest {

    @TempDir
    Path appDir;

    private static Properties system(String os, boolean packaged) {
        Properties properties = new Properties();
        properties.setProperty("os.name", os);
        properties.setProperty("os.arch", "amd64");
        if (packaged) {
            properties.setProperty("jpackage.app-path", "/opt/bankdesk/bin/BankDesk");
        }
        return properties;
    }

    private static final InstallDetector.Commands NOTHING = command -> Optional.empty();

    @Test
    void ohneJpackageIstEsEntwicklung() {
        assertThat(InstallDetector.detect(system("Linux", false), Optional.of(appDir), NOTHING)).isEqualTo(InstallKind.NONE);
    }

    @Test
    void markierungBedeutetPortabel() throws IOException {
        Files.createFile(appDir.resolve("portable"));

        assertThat(InstallDetector.detect(system("Windows 11", true), Optional.of(appDir), NOTHING))
                .isEqualTo(InstallKind.PORTABLE);
    }

    @Test
    void windowsUndMacOhneMarkierung() {
        assertThat(InstallDetector.detect(system("Windows 11", true), Optional.of(appDir), NOTHING)).isEqualTo(InstallKind.MSI);
        assertThat(InstallDetector.detect(system("Mac OS X", true), Optional.of(appDir), NOTHING)).isEqualTo(InstallKind.DMG);
    }

    @Test
    void linuxNachPaketverwaltung() {
        InstallDetector.Commands dpkg = command -> command.getFirst().equals("dpkg-query")
                ? Optional.of("install ok installed") : Optional.empty();
        InstallDetector.Commands removed = command -> command.getFirst().equals("dpkg-query")
                ? Optional.of("deinstall ok config-files") : Optional.empty();
        InstallDetector.Commands rpm = command -> command.equals(List.of("rpm", "-q", "bankdesk"))
                ? Optional.of("bankdesk-1.0.0-1.x86_64") : Optional.empty();

        assertThat(InstallDetector.detect(system("Linux", true), Optional.of(appDir), dpkg)).isEqualTo(InstallKind.DEB);
        assertThat(InstallDetector.detect(system("Linux", true), Optional.of(appDir), removed)).isEqualTo(InstallKind.PORTABLE);
        assertThat(InstallDetector.detect(system("Linux", true), Optional.of(appDir), rpm)).isEqualTo(InstallKind.RPM);
        assertThat(InstallDetector.detect(system("Linux", true), Optional.empty(), NOTHING)).isEqualTo(InstallKind.PORTABLE);
    }

    @Test
    void namenWieInDenReleasePaketen() {
        Properties mac = system("Mac OS X", true);
        mac.setProperty("os.arch", "aarch64");

        assertThat(InstallDetector.os(mac)).isEqualTo("macos");
        assertThat(InstallDetector.arch(mac)).isEqualTo("arm64");
        assertThat(InstallDetector.os(system("Windows 11", true))).isEqualTo("windows");
        assertThat(InstallDetector.arch(system("Linux", true))).isEqualTo("x64");
    }

    @Test
    void suchtProgrammeImPath() throws IOException {
        Path program = Files.createFile(appDir.resolve("pkexec"));
        program.toFile().setExecutable(true);

        assertThat(InstallDetector.onPath("pkexec", "/nicht/da" + java.io.File.pathSeparator + appDir)).isTrue();
        assertThat(InstallDetector.onPath("dnf", appDir.toString())).isFalse();
        assertThat(InstallDetector.onPath("pkexec", null)).isFalse();
    }
}
