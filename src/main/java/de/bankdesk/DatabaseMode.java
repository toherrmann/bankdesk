package de.bankdesk;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Test- und Produktionsdatenbank: Mit der Mock-Bank (ohne Profil {@code fints}) läuft BankDesk im
 * Testmodus auf {@code data/bankdesk-test}, mit echter FinTS-Anbindung (Profil {@code fints}) auf
 * {@code data/bankdesk}. So mischen sich Testdaten und echte Bankdaten nie.
 */
@Slf4j
public enum DatabaseMode {

    TEST("bankdesk-test"),
    PRODUCTION("bankdesk");

    /** Name der Datenbank, eingesetzt in {@code spring.datasource.url} (application.yaml). */
    static final String PROPERTY = "bankdesk.db.name";
    static final String PRODUCTION_PROFILE = "fints";

    private static final String PROFILES_PROPERTY = "spring.profiles.active";
    private static final String PROFILES_ARGUMENT = "--" + PROFILES_PROPERTY + "=";
    private static final String PROFILES_VARIABLE = "SPRING_PROFILES_ACTIVE";

    private final String databaseName;

    DatabaseMode(String databaseName) {
        this.databaseName = databaseName;
    }

    public String databaseName() {
        return databaseName;
    }

    /** Dateiname der H2-Datenbank im Datenordner. */
    public String fileName() {
        return databaseName + ".mv.db";
    }

    /** Modus nach den aktiven Profilen, wie Spring sie aufgelöst hat. */
    static DatabaseMode of(Environment environment) {
        return environment.acceptsProfiles(Profiles.of(PRODUCTION_PROFILE)) ? PRODUCTION : TEST;
    }

    /**
     * Modus vor dem Start von Spring (für den Masterpasswort-Dialog), aus denselben Quellen und in
     * derselben Rangfolge wie bei Spring: Kommandozeile vor Systemproperty vor Umgebungsvariable.
     */
    static DatabaseMode detect(List<String> args, Map<String, String> env, Properties systemProperties) {
        String profiles = args.stream()
                .filter(arg -> arg.startsWith(PROFILES_ARGUMENT))
                .map(arg -> arg.substring(PROFILES_ARGUMENT.length()))
                .reduce((first, second) -> second)
                .orElseGet(() -> systemProperties.getProperty(PROFILES_PROPERTY, env.get(PROFILES_VARIABLE)));
        boolean production = profiles != null && Arrays.stream(profiles.split(","))
                .map(String::strip)
                .anyMatch(PRODUCTION_PROFILE::equals);
        return production ? PRODUCTION : TEST;
    }

    /** Setzt {@value #PROPERTY} mit höchster Priorität passend zu den aktiven Profilen. */
    static ApplicationContextInitializer<ConfigurableApplicationContext> asDatabaseName() {
        return context -> {
            DatabaseMode mode = of(context.getEnvironment());
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("bankdesk-datenbank", Map.of(PROPERTY, mode.databaseName)));
            log.info("Datenbank: {} ({})", mode.databaseName, mode == PRODUCTION ? "Produktion" : "Test");
        };
    }
}
