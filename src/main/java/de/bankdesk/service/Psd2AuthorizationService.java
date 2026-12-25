package de.bankdesk.service;

import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.psd2.AuthorizationWait;
import de.bankdesk.bank.psd2.CallbackServer;
import de.bankdesk.bank.psd2.PortInUseException;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.bank.psd2.Psd2Connector.Aspsp;
import de.bankdesk.bank.psd2.Psd2Connector.Authorization;
import de.bankdesk.bank.psd2.Psd2Connector.Session;
import de.bankdesk.bank.psd2.Psd2Credentials;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Psd2PsuType;
import de.bankdesk.repo.BankAccessRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Holt die Freigabe (Consent) für einen PSD2-Zugang: Freigabe bei Enable Banking starten, Anmeldeseite der Bank im
 * Browser öffnen, auf die Rückleitung warten ({@link CallbackServer} oder eingefügte Adresse), Session anlegen und
 * am Zugang speichern.
 *
 * <p>Blockiert bis zu {@link #TIMEOUT}; nicht im JavaFX-Thread aufrufen. Während des Wartens ist keine
 * Transaktion offen. Code, {@code state} und Session-ID werden nie geloggt.
 */
@Slf4j
@Service
public class Psd2AuthorizationService {

    /** Gewünschte Gültigkeit der Freigabe; begrenzt durch die Höchstdauer der Bank. */
    static final Duration WANTED_VALIDITY = Duration.ofDays(180);
    /** So lange wird auf die Rückleitung gewartet. */
    static final Duration TIMEOUT = Duration.ofMinutes(10);

    private final BankAccessRepository accessRepository;
    private final Psd2Connector psd2;
    private final Psd2KeyStore keys;
    private final BankInteraction interaction;
    private final TransactionTemplate tx;
    private final Clock clock;

    public Psd2AuthorizationService(BankAccessRepository accessRepository, Psd2Connector psd2, Psd2KeyStore keys,
                                    BankInteraction interaction, PlatformTransactionManager transactionManager,
                                    Clock clock) {
        this.accessRepository = accessRepository;
        this.psd2 = psd2;
        this.keys = keys;
        this.interaction = interaction;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Holt die Freigabe und speichert die Session am Zugang.
     *
     * @return Ende der Gültigkeit
     * @throws UserCancelledException Abbruch durch den Benutzer
     */
    public LocalDateTime authorize(long accessId) {
        BankAccess access = tx.execute(s -> accessRepository.findById(accessId)
                .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden.")));
        if (!access.isPsd2()) {
            throw new IllegalArgumentException("Der Zugang ist kein PSD2-Zugang.");
        }
        if (access.getPsd2RedirectUrl() == null || access.getPsd2AspspName() == null) {
            throw new IllegalStateException("Der PSD2-Zugang ist unvollständig eingerichtet (Bank, Redirect-URL).");
        }
        char[] key = keys.load(access.getPsd2ApplicationId()).orElseThrow(
                () -> Psd2KeyStore.missingKey(access.getPsd2ApplicationId(), keys.isAvailable()));
        Psd2Credentials credentials = new Psd2Credentials(access.getPsd2ApplicationId(), key);
        String oldSession = access.getPsd2SessionId();
        try {
            Aspsp aspsp = aspsp(credentials, access);
            Duration validity = aspsp.maxConsentValidity() != null
                    && aspsp.maxConsentValidity().compareTo(WANTED_VALIDITY) < 0
                    ? aspsp.maxConsentValidity() : WANTED_VALIDITY;
            URI redirectUrl = URI.create(access.getPsd2RedirectUrl());
            String code;
            // Server zuerst: bei belegtem Port wird gar keine Freigabe bei Enable Banking angelegt.
            AuthorizationWait wait = new AuthorizationWait();
            CallbackServer server = psd2.needsBrowser() ? startServer(redirectUrl, wait) : null;
            try {
                Psd2PsuType psuType = access.getPsd2PsuType() != null ? access.getPsd2PsuType() : Psd2PsuType.BUSINESS;
                Authorization authorization = psd2.startAuthorization(credentials, aspsp, redirectUrl.toString(),
                        clock.instant().plus(validity), psuType.apiValue());
                wait.expect(authorization.state());
                code = awaitCode(authorization, redirectUrl, wait, server);
            } finally {
                if (server != null) {
                    server.close();
                }
            }
            Session session = psd2.createSession(credentials, code);
            LocalDateTime validUntil = session.validUntil() != null ? session.validUntil()
                    : LocalDateTime.now(clock).plus(validity);
            tx.executeWithoutResult(s -> {
                BankAccess stored = accessRepository.findById(accessId)
                        .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
                stored.setPsd2SessionId(session.sessionId());
                stored.setPsd2ValidUntil(validUntil);
            });
            log.info("PSD2-Freigabe für Zugang {} gespeichert, gültig bis {}.", accessId, validUntil.toLocalDate());
            if (oldSession != null && !oldSession.equals(session.sessionId())) {
                // Die alte Freigabe soll nicht unbemerkt weiter gelten; Fehler loggt der Connector nur.
                psd2.deleteSession(credentials, oldSession);
            }
            return validUntil;
        } finally {
            credentials.wipe();
        }
    }

    /** Bank aus der Liste von Enable Banking, wegen der Höchstdauer der Freigabe; sonst ohne Angabe. */
    private Aspsp aspsp(Psd2Credentials credentials, BankAccess access) {
        String country = access.getPsd2AspspCountry() == null ? "DE" : access.getPsd2AspspCountry();
        try {
            return psd2.aspsps(credentials, country).stream()
                    .filter(a -> a.name().equals(access.getPsd2AspspName()))
                    .findFirst()
                    .orElse(new Aspsp(access.getPsd2AspspName(), country, null));
        } catch (RuntimeException e) {
            log.warn("Bankenliste von Enable Banking nicht lesbar ({}); Freigabe ohne Höchstdauer.",
                    e.getClass().getSimpleName());
            return new Aspsp(access.getPsd2AspspName(), country, null);
        }
    }

    /**
     * Startet den Rückleitungs-Server, wenn die Redirect-URL auf localhost zeigt; sonst oder bei anderen Fehlern
     * {@code null} (Rückleitung per „Adresse einfügen“).
     *
     * @throws IllegalStateException wenn der Port belegt ist: dann kein Browser, sonst ginge der Code an das Programm,
     *                               das den Port hält
     */
    private static CallbackServer startServer(URI redirectUrl, AuthorizationWait wait) {
        if (!CallbackServer.supports(redirectUrl)) {
            return null;
        }
        if (!CallbackServer.usablePort(redirectUrl)) {
            // Kein Browser: ohne eigenen Server ginge die Rückleitung an das, was dort lauscht (z. B. auf 443).
            throw new IllegalStateException("Die Freigabe kann nicht starten: Die Redirect-URL braucht einen Port von "
                    + CallbackServer.MIN_PORT + " bis " + CallbackServer.MAX_PORT + ". Bitte im Zugang und bei der "
                    + "Application in Enable Banking ändern, z. B. auf " + BankAccessForm.DEFAULT_REDIRECT_URL + ".");
        }
        try {
            return CallbackServer.start(redirectUrl, wait);
        } catch (PortInUseException e) {
            log.warn("Freigabe abgebrochen: {}", e.getMessage());
            throw new IllegalStateException("Die Freigabe kann nicht starten: " + e.getMessage()
                    + " Bitte das andere Programm beenden oder in Enable Banking und im Zugang eine "
                    + "Redirect-URL mit einem freien Port eintragen.", e);
        } catch (IOException e) {
            log.warn("Rückleitungs-Server nicht gestartet ({}); Adresse muss eingefügt werden.", e.getMessage());
            return null;
        }
    }

    private String awaitCode(Authorization authorization, URI redirectUrl, AuthorizationWait wait,
                             CallbackServer server) {
        // Liefert der Anbieter direkt die Rückleitung (Mock-Bank), braucht es keinen Browser.
        if (isRedirect(authorization.url(), redirectUrl) && wait.accept(authorization.url().getRawQuery())) {
            return code(wait);
        }
        wait.code().orTimeout(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        if (!interaction.awaitBrowserAuthorization(authorization.url(), wait, server != null)) {
            wait.fail(new UserCancelledException());
            throw new UserCancelledException();
        }
        return code(wait);
    }

    private static boolean isRedirect(URI url, URI redirectUrl) {
        return url.getScheme() != null && url.getScheme().equalsIgnoreCase(redirectUrl.getScheme())
                && url.getHost() != null && url.getHost().equalsIgnoreCase(redirectUrl.getHost())
                && url.getPort() == redirectUrl.getPort()
                && Objects.equals(url.getPath(), redirectUrl.getPath());
    }

    private static String code(AuthorizationWait wait) {
        try {
            return wait.code().join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof TimeoutException) {
                throw new IllegalStateException("Die Freigabe bei der Bank kam nicht innerhalb von "
                        + TIMEOUT.toMinutes() + " Minuten zurück.");
            }
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw e;
        }
    }
}
