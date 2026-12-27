package de.bankdesk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Vorstart (Feature 40): Spring wartet an der ersten Verbindung, bis das Masterpasswort geprüft ist. */
class DatabaseGateTest {

    @TempDir
    Path dir;

    /** Testmodus ohne Profil: Datei bankdesk-test im Datenordner. */
    private String url(boolean encrypted) {
        return "jdbc:h2:file:" + dir.resolve("bankdesk-test").toAbsolutePath() + (encrypted ? ";CIPHER=AES" : "");
    }

    private static CompletableFuture<ConfigurableApplicationContext> startInBackground(DatabaseGate gate, String url,
                                                                                    String... extraArgs) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return new SpringApplicationBuilder(MasterPasswordTest.DatabaseOnly.class)
                        .web(WebApplicationType.NONE)
                        .logStartupInfo(false)
                        .initializers(gate.initializer())
                        .run(Stream.concat(Stream.of("--spring.datasource.url=" + url,
                                "--spring.datasource.username=bankdesk", "--spring.datasource.password="),
                                Stream.of(extraArgs)).toArray(String[]::new));
            } catch (RuntimeException e) {
                gate.fail(e);
                throw e;
            }
        });
    }

    @Test
    void springWartetAufDasPasswortUndLaeuftDannFertig() throws Exception {
        DatabaseGate gate = new DatabaseGate(dir);
        CompletableFuture<ConfigurableApplicationContext> started = startInBackground(gate, url(true));

        // Ohne Passwort kommt der Start nicht über die erste Verbindung (Flyway) hinaus.
        Thread.sleep(1500);
        assertThat(started).isNotDone();

        gate.verify("richtig mit leerzeichen".toCharArray());

        try (ConfigurableApplicationContext context = started.get(60, TimeUnit.SECONDS)) {
            Integer one = context.getBean(JdbcTemplate.class).queryForObject("SELECT 1", Integer.class);
            assertThat(one).isEqualTo(1);
        }
        assertThat(DatabaseKey.isEncrypted(dir.resolve("bankdesk-test.mv.db"))).isTrue();
    }

    @Test
    void falschesPasswortLaesstDieSperreZu() throws Exception {
        try (Connection ignored = DriverManager.getConnection(url(true), "bankdesk",
                new String(DatabaseKey.jdbcPassword("richtig-123".toCharArray(), DatabaseMode.TEST)))) {
            // Datenbank mit Passwort anlegen
        }
        DatabaseGate gate = new DatabaseGate(dir);
        CompletableFuture<ConfigurableApplicationContext> started = startInBackground(gate, url(true));

        Throwable wrong = catchThrowable(() -> gate.verify("falsch-456".toCharArray()));

        assertThat(MasterPassword.isWrongPassword(wrong)).isTrue();
        assertThat(started).isNotDone();

        gate.verify("richtig-123".toCharArray());
        try (ConfigurableApplicationContext context = started.get(60, TimeUnit.SECONDS)) {
            assertThat(context.isActive()).isTrue();
        }
    }

    @Test
    void klartextDateiWirdVorDemOeffnenVerschluesselt() throws Exception {
        try (Connection connection = DriverManager.getConnection(url(false), "bankdesk", "richtig-123")) {
            connection.createStatement().execute("CREATE TABLE marke (text VARCHAR(20))");
        }
        assertThat(DatabaseKey.isEncrypted(dir.resolve("bankdesk-test.mv.db"))).isFalse();
        DatabaseGate gate = new DatabaseGate(dir);
        // Nur die Umstellung zählt: ohne Flyway und Schemaprüfung, die eigene Tabelle passt zu keiner Migration.
        CompletableFuture<ConfigurableApplicationContext> started = startInBackground(gate, url(true),
                "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=none");

        gate.verify("richtig-123".toCharArray());

        try (ConfigurableApplicationContext context = started.get(60, TimeUnit.SECONDS)) {
            Integer count = context.getBean(JdbcTemplate.class).queryForObject(
                    "SELECT COUNT(*) FROM marke", Integer.class);
            assertThat(count).isZero();
        }
        assertThat(DatabaseKey.isEncrypted(dir.resolve("bankdesk-test.mv.db"))).isTrue();
    }

    @Test
    void abbruchBeendetDenWartendenStart() {
        DatabaseGate gate = new DatabaseGate(dir);
        CompletableFuture<ConfigurableApplicationContext> started = startInBackground(gate, url(true));

        gate.abort();

        Throwable error = catchThrowable(() -> started.get(60, TimeUnit.SECONDS));
        assertThat(error).isNotNull();
        assertThat(catchThrowable(() -> gate.verify("egal-123".toCharArray())))
                .isNotInstanceOf(SQLException.class);
    }

    @Test
    void gescheiterterStartErreichtVerify() {
        DatabaseGate gate = new DatabaseGate(dir);
        gate.fail(new IllegalStateException("Konfiguration kaputt"));

        assertThat(catchThrowable(() -> gate.verify("egal-123".toCharArray())))
                .isInstanceOf(IllegalStateException.class).hasMessage("Konfiguration kaputt");
    }
}
