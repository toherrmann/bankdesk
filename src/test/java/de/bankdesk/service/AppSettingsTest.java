package de.bankdesk.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AppSettingsTest {

    @TempDir
    Path home;

    @Test
    void updatePruefungStandardmaessigAn() {
        assertThat(new AppSettings(home.resolve("settings.properties")).checkUpdatesOnStart()).isTrue();
    }

    @Test
    void speichertDieEinstellung() {
        Path file = home.resolve("unterordner/settings.properties");
        new AppSettings(file).setCheckUpdatesOnStart(false);

        assertThat(file).exists();
        assertThat(new AppSettings(file).checkUpdatesOnStart()).isFalse();
    }
}
