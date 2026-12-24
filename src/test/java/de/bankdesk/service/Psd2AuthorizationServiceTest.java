package de.bankdesk.service;

import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.mock.MockPsd2Connector;
import de.bankdesk.bank.psd2.AuthorizationWait;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.BankAccessRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DataJpaTest
@Import({Psd2AuthorizationService.class, MockPsd2Connector.class, FixedClockConfig.class})
class Psd2AuthorizationServiceTest {

    /** Kein localhost: so startet kein Rückleitungs-Server, die Rückleitung kommt über „Adresse einfügen“. */
    private static final String REDIRECT = "https://bankdesk.example.invalid/callback";

    @Autowired private Psd2AuthorizationService service;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private Clock clock;
    @MockitoSpyBean private Psd2Connector psd2;
    @MockitoBean private Psd2KeyStore keyStore;
    @MockitoBean private BankInteraction interaction;

    private BankAccess access;

    @BeforeEach
    void setUp() {
        BankAccess psd2Access = new BankAccess();
        psd2Access.setName("ING Geschäft");
        psd2Access.setAccessType(AccessType.PSD2);
        psd2Access.setPsd2ApplicationId("app-123");
        psd2Access.setPsd2AspspName("Mock-PSD2-Bank");
        psd2Access.setPsd2AspspCountry("DE");
        psd2Access.setPsd2RedirectUrl(REDIRECT);
        access = accessRepository.save(psd2Access);
        when(keyStore.load("app-123")).thenAnswer(i -> Optional.of("pem".toCharArray()));
    }

    private BankAccess reload() {
        return accessRepository.findById(access.getId()).orElseThrow();
    }

    @Test
    void mockBankGibtSofortFreiOhneBrowser() {
        LocalDateTime validUntil = service.authorize(access.getId());

        assertThat(reload().getPsd2SessionId()).isEqualTo(MockPsd2Connector.SESSION_ID);
        assertThat(reload().getPsd2ValidUntil()).isEqualTo(validUntil);
        verifyNoInteractions(interaction);
    }

    @Test
    void freigabeImBrowserUndEingefuegteAdresse() {
        doReturn(new Psd2Connector.Authorization(URI.create("https://bank.example/login"), "st-1"))
                .when(psd2).startAuthorization(any(), any(), anyString(), any(), anyString());
        when(interaction.awaitBrowserAuthorization(any(), any(), anyBoolean())).thenAnswer(i -> {
            AuthorizationWait wait = i.getArgument(1);
            return wait.acceptPastedUrl(REDIRECT + "?code=code-7&state=st-1");
        });

        service.authorize(access.getId());

        verify(interaction).awaitBrowserAuthorization(eq(URI.create("https://bank.example/login")), any(), eq(false));
        verify(psd2).createSession(any(), eq("code-7"));
        assertThat(reload().getPsd2SessionId()).isEqualTo(MockPsd2Connector.SESSION_ID);
    }

    @Test
    void abbruchLaesstDenZugangUnveraendert() {
        doReturn(new Psd2Connector.Authorization(URI.create("https://bank.example/login"), "st-1"))
                .when(psd2).startAuthorization(any(), any(), anyString(), any(), anyString());
        when(interaction.awaitBrowserAuthorization(any(), any(), anyBoolean())).thenReturn(false);

        assertThatThrownBy(() -> service.authorize(access.getId())).isInstanceOf(UserCancelledException.class);

        verify(psd2, never()).createSession(any(), any());
        assertThat(reload().getPsd2SessionId()).isNull();
    }

    @Test
    void ablehnungDerBankWirdGemeldet() {
        doReturn(new Psd2Connector.Authorization(URI.create("https://bank.example/login"), "st-1"))
                .when(psd2).startAuthorization(any(), any(), anyString(), any(), anyString());
        when(interaction.awaitBrowserAuthorization(any(), any(), anyBoolean())).thenAnswer(i -> {
            AuthorizationWait wait = i.getArgument(1);
            return wait.acceptPastedUrl(REDIRECT + "?error=access_denied&state=st-1");
        });

        assertThatThrownBy(() -> service.authorize(access.getId()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("access_denied");
        assertThat(reload().getPsd2SessionId()).isNull();
    }

    @Test
    void gueltigkeitHoechstensWieDieBankErlaubt() {
        doReturn(List.of(new Psd2Connector.Aspsp("Mock-PSD2-Bank", "DE", Duration.ofDays(90))))
                .when(psd2).aspsps(any(), eq("DE"));

        service.authorize(access.getId());

        ArgumentCaptor<Instant> validUntil = ArgumentCaptor.forClass(Instant.class);
        verify(psd2).startAuthorization(any(), any(), eq(REDIRECT), validUntil.capture(), eq("business"));
        assertThat(validUntil.getValue()).isEqualTo(clock.instant().plus(Duration.ofDays(90)));
    }

    @Test
    void privatkontoWirdAlsPersonalFreigegeben() {
        BankAccess stored = reload();
        stored.setPsd2AspspName(MockPsd2Connector.PAYPAL);
        stored.setPsd2PsuType(de.bankdesk.domain.Psd2PsuType.PERSONAL);
        accessRepository.save(stored);

        service.authorize(access.getId());

        verify(psd2).startAuthorization(any(), argThat(a -> MockPsd2Connector.PAYPAL.equals(a.name())), eq(REDIRECT),
                any(), eq("personal"));
        assertThat(reload().getPsd2SessionId()).isEqualTo(MockPsd2Connector.PAYPAL_SESSION_ID);
    }

    @Test
    void ohneSchluesselKeinBankkontakt() {
        when(keyStore.isAvailable()).thenReturn(true);
        when(keyStore.load("app-123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.authorize(access.getId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Application-ID app-123").hasMessageContaining("erneut laden");
        verify(psd2, never()).startAuthorization(any(), any(), any(), any(), any());
    }

    @Test
    void ohneSchluesselbundEigeneMeldung() {
        when(keyStore.isAvailable()).thenReturn(false);
        when(keyStore.load("app-123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.authorize(access.getId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Schlüsselbund des Systems ist nicht erreichbar");
        verify(psd2, never()).startAuthorization(any(), any(), any(), any(), any());
    }

    @Test
    void neueFreigabeBeendetDieAlteSession() {
        access.setPsd2SessionId("alte-session");
        accessRepository.save(access);

        service.authorize(access.getId());

        verify(psd2).deleteSession(any(), eq("alte-session"));
        assertThat(reload().getPsd2SessionId()).isEqualTo(MockPsd2Connector.SESSION_ID);
    }

    @Test
    void mockBankMitAbfrageInDerRedirectUrl() {
        access.setPsd2RedirectUrl("https://localhost:8765/cb?mandant=1");
        accessRepository.save(access);

        service.authorize(access.getId());

        verifyNoInteractions(interaction);
        assertThat(reload().getPsd2SessionId()).isEqualTo(MockPsd2Connector.SESSION_ID);
    }

    @Test
    void belegterPortBrichtAbOhneBrowser() throws Exception {
        try (java.net.ServerSocket busy = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getByName("127.0.0.1"))) {
            access.setPsd2RedirectUrl("https://localhost:" + busy.getLocalPort() + "/cb");
            accessRepository.save(access);
            doReturn(true).when(psd2).needsBrowser();

            assertThatThrownBy(() -> service.authorize(access.getId()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("belegt");

            // weder Freigabe bei Enable Banking noch Browser
            verify(psd2, never()).startAuthorization(any(), any(), anyString(), any(), anyString());
            verify(interaction, never()).awaitBrowserAuthorization(any(), any(), anyBoolean());
            assertThat(reload().getPsd2SessionId()).isNull();
        }
    }

    @Test
    void imBrowserLaeuftDerServerVorDerFreigabeUndNimmtDieRueckleitungAn() throws Exception {
        int port;
        try (java.net.ServerSocket probe = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getByName("127.0.0.1"))) {
            port = probe.getLocalPort();
        }
        access.setPsd2RedirectUrl("https://localhost:" + port + "/cb");
        accessRepository.save(access);
        doReturn(true).when(psd2).needsBrowser();
        doReturn(new Psd2Connector.Authorization(URI.create("https://bank.example/login"), "st-1"))
                .when(psd2).startAuthorization(any(), any(), anyString(), any(), anyString());
        when(interaction.awaitBrowserAuthorization(any(), any(), anyBoolean())).thenAnswer(call -> {
            de.bankdesk.bank.psd2.AuthorizationWait wait = call.getArgument(1);
            assertThat(wait.accept("code=fremd&state=anders")).isFalse();
            return wait.accept("code=abc&state=st-1");
        });

        service.authorize(access.getId());

        verify(interaction).awaitBrowserAuthorization(any(), any(), org.mockito.ArgumentMatchers.eq(true));
        verify(psd2).createSession(any(), org.mockito.ArgumentMatchers.eq("abc"));
        assertThat(reload().getPsd2SessionId()).isNotNull();
    }

    @Test
    void redirectUrlOhnePortBrichtAbOhneFreigabe() {
        access.setPsd2RedirectUrl("https://localhost/cb");
        accessRepository.save(access);
        doReturn(true).when(psd2).needsBrowser();

        assertThatThrownBy(() -> service.authorize(access.getId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Port von 1024");

        verify(psd2, never()).startAuthorization(any(), any(), anyString(), any(), anyString());
        verify(interaction, never()).awaitBrowserAuthorization(any(), any(), anyBoolean());
    }
}
