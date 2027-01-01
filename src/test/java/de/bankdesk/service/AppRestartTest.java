package de.bankdesk.service;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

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
        ProcessBuilder builder = AppRestart.command("/opt/bankdesk/bin/BankDesk");

        assertThat(builder.command()).containsExactly("/opt/bankdesk/bin/BankDesk");
        assertThat(builder.environment()).doesNotContainKey("_JPACKAGE_LAUNCHER");
    }

    @Test
    void ohneStarterKeinNeustart() {
        assertThat(System.getProperty("jpackage.app-path")).isNull();
        assertThat(AppRestart.onExit()).isFalse();
    }
}
