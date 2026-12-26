package de.bankdesk;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class AppHomeTest {

    private static Properties installed(String os, String userHome) {
        Properties properties = new Properties();
        properties.setProperty("jpackage.app-path", "/opt/bankdesk/bin/BankDesk");
        properties.setProperty("os.name", os);
        properties.setProperty("user.home", userHome);
        return properties;
    }

    @Test
    void ohneInstallationIstEsDerArbeitsordner() {
        assertThat(AppHome.resolve(new Properties(), Map.of())).isEqualTo(Path.of("").toAbsolutePath());
    }

    @Test
    void systempropertyGehtVor() {
        Properties properties = installed("Linux", "/home/erika");
        properties.setProperty("bankdesk.home", "/srv/bankdesk/../daten");
        assertThat(AppHome.resolve(properties, Map.of("XDG_DATA_HOME", "/xdg"))).isEqualTo(Path.of("/srv/daten"));
    }

    @Test
    void leereSystempropertyZaehltNicht() {
        Properties properties = new Properties();
        properties.setProperty("bankdesk.home", " ");
        assertThat(AppHome.resolve(properties, Map.of())).isEqualTo(Path.of("").toAbsolutePath());
    }

    @Test
    void linuxNachXdg() {
        assertThat(AppHome.resolve(installed("Linux", "/home/erika"), Map.of()))
                .isEqualTo(Path.of("/home/erika/.local/share/bankdesk"));
        assertThat(AppHome.resolve(installed("Linux", "/home/erika"), Map.of("XDG_DATA_HOME", "/daten")))
                .isEqualTo(Path.of("/daten/bankdesk"));
    }

    @Test
    void macOsInApplicationSupport() {
        assertThat(AppHome.resolve(installed("Mac OS X", "/Users/erika"), Map.of()))
                .isEqualTo(Path.of("/Users/erika/Library/Application Support/BankDesk"));
    }

    @Test
    void windowsInLocalAppData() {
        assertThat(AppHome.resolve(installed("Windows 11", "/home/erika"), Map.of("LOCALAPPDATA", "/lokal")))
                .isEqualTo(Path.of("/lokal/BankDesk"));
        assertThat(AppHome.resolve(installed("Windows 11", "/home/erika"), Map.of()))
                .isEqualTo(Path.of("/home/erika/AppData/Local/BankDesk"));
    }
}
