package de.bankdesk;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseModeTest {

    private static Properties systemProperty(String profiles) {
        Properties properties = new Properties();
        properties.setProperty("spring.profiles.active", profiles);
        return properties;
    }

    @Test
    void ohneProfilIstEsDerTestmodus() {
        assertThat(DatabaseMode.detect(List.of(), Map.of(), new Properties())).isEqualTo(DatabaseMode.TEST);
        assertThat(DatabaseMode.TEST.databaseName()).isEqualTo("bankdesk-test");
        assertThat(DatabaseMode.TEST.fileName()).isEqualTo("bankdesk-test.mv.db");
    }

    @Test
    void profilFintsIstProduktion() {
        assertThat(DatabaseMode.detect(List.of("--spring.profiles.active=dev, fints"), Map.of(), new Properties()))
                .isEqualTo(DatabaseMode.PRODUCTION);
        assertThat(DatabaseMode.detect(List.of(), Map.of("SPRING_PROFILES_ACTIVE", "fints"), new Properties()))
                .isEqualTo(DatabaseMode.PRODUCTION);
        assertThat(DatabaseMode.detect(List.of(), Map.of(), systemProperty("fints")))
                .isEqualTo(DatabaseMode.PRODUCTION);
        assertThat(DatabaseMode.PRODUCTION.databaseName()).isEqualTo("bankdesk");
    }

    @Test
    void andereProfileBleibenImTestmodus() {
        assertThat(DatabaseMode.detect(List.of("--spring.profiles.active=dev"), Map.of(), new Properties()))
                .isEqualTo(DatabaseMode.TEST);
        assertThat(DatabaseMode.detect(List.of("--spring.profiles.active=fintsx"), Map.of(), new Properties()))
                .isEqualTo(DatabaseMode.TEST);
    }

    @Test
    void reihenfolgeWieBeiSpringArgumenteVorSystempropertyVorUmgebung() {
        Map<String, String> env = Map.of("SPRING_PROFILES_ACTIVE", "fints");
        assertThat(DatabaseMode.detect(List.of("--spring.profiles.active=dev"), env, new Properties()))
                .isEqualTo(DatabaseMode.TEST);
        assertThat(DatabaseMode.detect(List.of(), env, systemProperty("dev"))).isEqualTo(DatabaseMode.TEST);
        assertThat(DatabaseMode.detect(List.of("--spring.profiles.active=fints"), Map.of(), systemProperty("dev")))
                .isEqualTo(DatabaseMode.PRODUCTION);
    }

    @Test
    void initializerSetztDatenbanknamenNachAktivemProfil() {
        assertThat(nameAfterInitializer()).isEqualTo("bankdesk-test");
        assertThat(nameAfterInitializer("dev", "fints")).isEqualTo("bankdesk");
    }

    private static String nameAfterInitializer(String... profiles) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            StandardEnvironment environment = new StandardEnvironment();
            environment.setActiveProfiles(profiles);
            context.setEnvironment(environment);
            DatabaseMode.asDatabaseName().initialize(context);
            return context.getEnvironment().getProperty(DatabaseMode.PROPERTY);
        }
    }
}
