package de.bankdesk.service.backup;

import de.bankdesk.AppHome;
import de.bankdesk.BankDeskApplication;
import de.bankdesk.DatabaseKey;
import de.bankdesk.DatabaseMode;
import de.bankdesk.TestData;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.AccountSyncService;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.PinEntry;
import de.bankdesk.service.SyncSummary;
import de.bankdesk.ui.BrowserOpener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Ganze Anwendung mit Mock-Bank auf verschlüsselten Datei-Datenbanken: sichern, zurückspielen, neu starten, abrufen. */
class BackupEndToEndTest {

    @TempDir private Path dir;
    private String previousHome;

    @BeforeEach
    void rememberHome() {
        previousHome = System.getProperty(AppHome.PROPERTY);
    }

    @AfterEach
    void restoreHome() {
        if (previousHome == null) {
            System.clearProperty(AppHome.PROPERTY);
        } else {
            System.setProperty(AppHome.PROPERTY, previousHome);
        }
    }

    @Test
    void sichernZurueckspielenUndUmziehen() throws Exception {
        Path file = dir.resolve("s.zip.enc");
        long bookings;
        long accessId;
        try (ConfigurableApplicationContext app = start("alt", "erstes-passwort")) {
            accessId = app.getBean(BankAccessRepository.class).save(TestData.access("Mockbank")).getId();
            assertThat(sync(app, accessId).newBookings()).isPositive();
            bookings = app.getBean(BookingRepository.class).count();
            app.getBean(BackupService.class).create(file, "sicherung".toCharArray());

            app.getBean(BankAccessService.class).delete(accessId);
            assertThat(app.getBean(BookingRepository.class).count()).isZero();
            app.getBean(BackupService.class).restore(file, "sicherung".toCharArray());
        }
        assertThat(DatabaseKey.isEncrypted(dir.resolve("alt/data/bankdesk-test.mv.db"))).isTrue();
        assertThat(dir.resolve("alt/data/vor-wiederherstellung")).isNotEmptyDirectory();
        try (ConfigurableApplicationContext app = start("alt", "erstes-passwort")) {
            assertRestored(app, accessId, bookings);
        }
        // neuer Rechner: anderer Datenordner, anderes Masterpasswort
        try (ConfigurableApplicationContext app = start("neu", "zweites-passwort")) {
            app.getBean(BackupService.class).restore(file, "sicherung".toCharArray());
        }
        try (ConfigurableApplicationContext app = start("neu", "zweites-passwort")) {
            assertRestored(app, accessId, bookings);
        }
    }

    private static void assertRestored(ConfigurableApplicationContext app, long accessId, long bookings) {
        assertThat(app.getBean(BookingRepository.class).count()).isEqualTo(bookings);
        SyncSummary summary = sync(app, accessId);
        assertThat(summary.newAccounts()).isZero();
        assertThat(summary.newBookings()).isZero();
        // neue Datensätze bekommen freie IDs
        BankAccessRepository accesses = app.getBean(BankAccessRepository.class);
        long before = accesses.count();
        for (int i = 0; i < 60; i++) {
            accesses.save(TestData.access("Neu " + i));
        }
        assertThat(accesses.count()).isEqualTo(before + 60);
    }

    private static SyncSummary sync(ConfigurableApplicationContext app, long accessId) {
        return app.getBean(AccountSyncService.class).synchronize(accessId, new PinEntry("1234".toCharArray(), false), true);
    }

    private ConfigurableApplicationContext start(String name, String masterPassword) throws Exception {
        Path home = Files.createDirectories(dir.resolve(name));
        System.setProperty(AppHome.PROPERTY, home.toString());
        BankInteraction interaction = mock(BankInteraction.class);
        when(interaction.askTan(any(), anyString())).thenReturn(Optional.of("123456"));
        return new SpringApplicationBuilder(BankDeskApplication.class).headless(false)
                .initializers(ctx -> {
                    ctx.getBeanFactory().registerSingleton("browserOpener", (BrowserOpener) uri -> { });
                    ((GenericApplicationContext) ctx).registerBean("testInteraction", BankInteraction.class,
                            () -> interaction, definition -> definition.setPrimary(true));
                })
                // Argumente statt properties(): die gehen der application.yaml der Tests vor
                .run("--spring.datasource.url=jdbc:h2:file:" + home.resolve("data/bankdesk-test") + ";CIPHER=AES",
                        "--spring.datasource.username=bankdesk", "--spring.datasource.password="
                                + new String(DatabaseKey.jdbcPassword(masterPassword.toCharArray(), DatabaseMode.TEST)),
                        "--bankdesk.statements.dir=" + home.resolve("auszuege"));
    }
}
