package de.bankdesk.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AppRestartTest {

    @Test
    void neustartErbtDenMerkerDesStartersNicht() {
        Map<String, String> environment = new HashMap<>(Map.of("_JPACKAGE_LAUNCHER", "0", "HOME", "/home/erika"));

        AppRestart.withoutMarker(environment);

        assertThat(environment).containsOnly(Map.entry("HOME", "/home/erika"));
    }

    @Test
    void startetDenStarterOhneMerker() {
        ProcessBuilder builder = AppRestart.command(List.of("/opt/bankdesk/bin/BankDesk"));

        assertThat(builder.command()).containsExactly("/opt/bankdesk/bin/BankDesk");
        assertThat(builder.environment()).doesNotContainKey("_JPACKAGE_LAUNCHER");
    }

    @Test
    void linuxStartetZuerstImEigenenScopeDannDirekt() {
        String launcher = "/opt/bankdesk/bin/BankDesk";

        assertThat(AppRestart.commands(launcher, "Linux")).containsExactly(
                List.of("systemd-run", "--user", "--scope", "--quiet", "--collect", "--", launcher), List.of(launcher));
        assertThat(AppRestart.commands(launcher, "Windows 11")).containsExactly(List.of(launcher));
        assertThat(AppRestart.commands(launcher, "Mac OS X")).containsExactly(List.of(launcher));
    }

    @Test
    void ohneStarterKeinNeustart() {
        assertThat(System.getProperty("jpackage.app-path")).isNull();
        assertThat(AppRestart.available()).isFalse();
    }

    @Test
    void wartetBisDasNeueBankDeskDieMerkdateiLoescht(@TempDir Path home) throws Exception {
        Path pending = Files.writeString(AppRestart.pendingFile(home), "");
        AtomicInteger polls = new AtomicInteger();

        boolean shown = AppRestart.await(pending, () -> {
            if (polls.incrementAndGet() == 3) {
                delete(pending);
            }
            return true;
        }, Duration.ofSeconds(10));

        assertThat(shown).isTrue();
        assertThat(polls).hasValue(3);
    }

    @Test
    void beendetSichDasNeueOhneFensterIstDerNeustartGescheitert(@TempDir Path home) throws Exception {
        Path pending = Files.writeString(AppRestart.pendingFile(home), "");

        assertThat(AppRestart.await(pending, () -> false, Duration.ofSeconds(10))).isFalse();
    }

    @Test
    void fensterGezeigtUndGleichBeendetZaehltAlsGestartet(@TempDir Path home) throws Exception {
        assertThat(AppRestart.await(AppRestart.pendingFile(home), () -> false, Duration.ofSeconds(10))).isTrue();
    }

    @Test
    void wartetNichtEndlos(@TempDir Path home) throws Exception {
        Path pending = Files.writeString(AppRestart.pendingFile(home), "");

        assertThat(AppRestart.await(pending, () -> true, Duration.ofMillis(300))).isFalse();
    }

    private static void delete(Path file) {
        try {
            Files.delete(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
