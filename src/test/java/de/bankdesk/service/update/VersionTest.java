package de.bankdesk.service.update;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VersionTest {

    @Test
    void liestReleaseVersionen() {
        assertThat(Version.parse("1.2.3")).contains(new Version(1, 2, 3));
        assertThat(Version.parse("v10.0.12")).contains(new Version(10, 0, 12));
    }

    @Test
    void entwicklungsstaendeSindKeineVersion() {
        assertThat(Version.parse("1.0.0-SNAPSHOT")).isEmpty();
        assertThat(Version.parse("Entwicklung")).isEmpty();
        assertThat(Version.parse(null)).isEmpty();
    }

    @Test
    void vergleichtNumerisch() {
        assertThat(new Version(1, 10, 0).isNewerThan(new Version(1, 9, 9))).isTrue();
        assertThat(new Version(2, 0, 0).isNewerThan(new Version(1, 99, 99))).isTrue();
        assertThat(new Version(1, 0, 0).isNewerThan(new Version(1, 0, 0))).isFalse();
        assertThat(new Version(1, 0, 0).isNewerThan(new Version(1, 0, 1))).isFalse();
    }
}
