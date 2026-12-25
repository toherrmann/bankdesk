package de.bankdesk.service;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.psd2.CallbackServer;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.bank.psd2.Psd2Credentials;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Psd2PsuType;
import de.bankdesk.repo.BankAccessRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bank-Zugänge anlegen, ändern, löschen. FinTS-Zugänge über {@link #save}, PSD2-Zugänge (Enable Banking) über
 * {@link #savePsd2}; dabei kommt der private Schlüssel in den Schlüsselbund ({@link Psd2KeyStore}).
 */
@Slf4j
@Service
public class BankAccessService {

    /** Ländercode für die Bankenliste von Enable Banking; vorerst nur deutsche Banken. */
    /** Land der Bank, wenn keins gewählt ist. */
    public static final String DEFAULT_COUNTRY = "DE";

    private final BankAccessRepository repository;
    private final BankConnector connector;
    private final PinService pins;
    private final Psd2Connector psd2;
    private final Psd2KeyStore psd2Keys;

    /** Aufräumen nach Löschen/Zurücksetzen (Session bei Enable Banking beenden, Schlüssel löschen). */
    /** Schützt „Schlüssel speichern + Zugang schreiben“ gegen „noch genutzt? sonst Schlüssel löschen“. */
    private final Object keyLock = new Object();
    private final ExecutorService cleanup = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "psd2-cleanup");
        thread.setDaemon(true);
        return thread;
    });

    public BankAccessService(BankAccessRepository repository, BankConnector connector, PinService pins,
                             Psd2Connector psd2, Psd2KeyStore psd2Keys) {
        this.repository = repository;
        this.connector = connector;
        this.pins = pins;
        this.psd2 = psd2;
        this.psd2Keys = psd2Keys;
    }

    @Transactional(readOnly = true)
    public List<BankAccess> findAll() {
        return repository.findAllByOrderByNameAscIdAsc();
    }

    @Transactional(readOnly = true)
    public Optional<BankAccess> find(long id) {
        return repository.findById(id);
    }

    /** Prüft die Eingaben für einen neuen Zugang. Leere Liste = alles in Ordnung. */
    public List<String> validate(BankAccessForm form) {
        return validate(null, form);
    }

    /**
     * Prüft die Eingaben. Leere Liste = alles in Ordnung.
     *
     * @param id bestehender Zugang oder {@code null}; bei PSD2 ist ein Schlüssel nur Pflicht, wenn noch keiner zur
     *           Application-ID gespeichert sein kann (neuer Zugang oder andere Application-ID)
     */
    @Transactional(readOnly = true)
    public List<String> validate(Long id, BankAccessForm form) {
        List<String> errors = new ArrayList<>();
        if (trim(form.name()).isEmpty()) {
            errors.add("Bitte einen Namen eingeben.");
        }
        if (form.isPsd2()) {
            validatePsd2(id, form, errors);
            return errors;
        }
        if (form.isAmazon()) {
            return errors;
        }
        if (!bankCode(form).matches("\\d{8}")) {
            errors.add("Die BLZ muss aus genau 8 Ziffern bestehen.");
        }
        if (trim(form.userId()).isEmpty()) {
            errors.add("Bitte die Benutzerkennung eingeben.");
        }
        String url = trim(form.fintsUrl());
        if (!url.startsWith("https://")) {
            errors.add("Die FinTS-URL muss mit https:// beginnen.");
        } else if (!hasHost(url)) {
            errors.add("Die FinTS-URL ist ungültig.");
        }
        return errors;
    }

    private void validatePsd2(Long id, BankAccessForm form, List<String> errors) {
        String applicationId = trim(form.applicationId());
        if (applicationId.isEmpty()) {
            errors.add("Bitte die Application-ID von Enable Banking eingeben.");
        }
        String url = trim(form.redirectUrl());
        if (!url.startsWith("https://") || !hasHost(url)) {
            errors.add("Die Redirect-URL muss eine gültige https-Adresse sein.");
        } else if (CallbackServer.supports(URI.create(url)) && !CallbackServer.usablePort(URI.create(url))) {
            errors.add("Die Redirect-URL braucht einen Port von " + CallbackServer.MIN_PORT + " bis "
                    + CallbackServer.MAX_PORT + ", z. B. " + BankAccessForm.DEFAULT_REDIRECT_URL
                    + ". Bitte dieselbe Adresse auch bei der Application in Enable Banking eintragen.");
        } else if (!CallbackServer.supports(URI.create(url))) {
            // Erlaubt (Adresse wird dann eingefügt), aber ungewöhnlich: kein Fehler.
            log.info("PSD2-Zugang mit Redirect-URL ohne localhost; Rückleitung nur per „Adresse einfügen“.");
        }
        if (!country(form).matches("[A-Z]{2}")) {
            errors.add("Bitte das Land der Bank auswählen.");
        }
        if (trim(form.aspspName()).isEmpty()) {
            errors.add("Bitte die Bank auswählen.");
        }
        if (form.psuType() == null) {
            errors.add("Bitte die Kontoart (privat oder geschäftlich) auswählen.");
        }
        BankAccess existing = id == null ? null : repository.findById(id).orElse(null);
        boolean keyNeeded = existing == null || !applicationId.equals(existing.getPsd2ApplicationId());
        if (form.privateKeyPem() == null) {
            if (keyNeeded) {
                errors.add("Bitte den privaten Schlüssel (.pem) laden.");
            }
        } else if (!containsPemHeader(form.privateKeyPem())) {
            errors.add("Die Schlüsseldatei ist keine PEM-Datei.");
        }
        if (form.privateKeyPem() != null && !psd2Keys.isAvailable()) {
            errors.add("Ohne Schlüsselbund des Systems lässt sich der Schlüssel nicht speichern.");
        }
    }

    private static String country(BankAccessForm form) {
        String country = trim(form.aspspCountry());
        return country.isEmpty() ? DEFAULT_COUNTRY : country.toUpperCase();
    }

    /**
     * Bank aus der Liste von Enable Banking.
     *
     * @param psuTypes angebotene Kontoarten; leer = keine Angabe
     */
    public record Psd2Bank(String name, Set<Psd2PsuType> psuTypes) {
    }

    /** Legt einen FinTS- oder Amazon-Zugang an ({@code id == null}) oder ändert ihn. */
    @Transactional
    public BankAccess save(Long id, BankAccessForm form) {
        if (form.isPsd2()) {
            throw new IllegalArgumentException("PSD2-Zugänge werden mit savePsd2 gespeichert.");
        }
        List<String> errors = validate(id, form);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        BankAccess access = id == null ? new BankAccess()
                : repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
        AccessType type = form.isAmazon() ? AccessType.AMAZON : AccessType.FINTS;
        if (id != null && access.getAccessType() != type) {
            throw new IllegalStateException("Die Art eines Zugangs lässt sich nicht ändern.");
        }
        if (form.isAmazon()) {
            access.setAccessType(AccessType.AMAZON);
            access.setName(trim(form.name()));
            BankAccess saved = repository.save(access);
            log.info("Amazon-Zugang {} {}.", saved.getId(), id == null ? "angelegt" : "geändert");
            return saved;
        }
        if (id != null && (!bankCode(form).equals(access.getBankCode())
                || !trim(form.userId()).equals(access.getUserId()))) {
            // Die gespeicherte PIN gehört zu den alten Zugangsdaten.
            pins.forgetLater(access.getBankCode(), access.getUserId());
        }
        access.setName(trim(form.name()));
        access.setBankCode(bankCode(form));
        access.setUserId(trim(form.userId()));
        access.setFintsUrl(trim(form.fintsUrl()));
        BankAccess saved = repository.save(access);
        log.info("Bank-Zugang {} {} (BLZ {}).", saved.getId(), id == null ? "angelegt" : "geändert", saved.getBankCode());
        return saved;
    }

    /**
     * Legt einen PSD2-Zugang an ({@code id == null}) oder ändert ihn. Ein mitgegebener Schlüssel kommt in den
     * Schlüsselbund und wird danach im Formular überschrieben. Ändern sich Application-ID oder Bank, gilt die
     * bisherige Freigabe nicht mehr und wird verworfen.
     *
     * <p>Blockiert (Schlüsselbund, evtl. mit Entsperr-Dialog); nicht im JavaFX-Thread aufrufen.
     */
    public BankAccess savePsd2(Long id, BankAccessForm form) {
        try {
            return savePsd2Locked(id, form);
        } finally {
            form.wipe();
        }
    }

    /**
     * Schlüssel speichern und Zugang schreiben unter {@link #keyLock}: sonst könnte das Aufräumen eines gelöschten
     * Zugangs derselben Application den gerade gespeicherten Schlüssel als „nicht mehr genutzt“ löschen.
     */
    private BankAccess savePsd2Locked(Long id, BankAccessForm form) {
        synchronized (keyLock) {
            if (!form.isPsd2()) {
                throw new IllegalArgumentException("Kein PSD2-Formular.");
            }
            List<String> errors = validate(id, form);
            if (!errors.isEmpty()) {
                throw new ValidationException(errors);
            }
            BankAccess access = id == null ? new BankAccess()
                    : repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
            if (id != null && !access.isPsd2()) {
                throw new IllegalStateException("Ein FinTS-Zugang lässt sich nicht in einen PSD2-Zugang ändern.");
            }
            String applicationId = trim(form.applicationId());
            if (form.privateKeyPem() != null) {
                psd2Keys.save(applicationId, form.privateKeyPem());
            }
            String oldApplicationId = access.getPsd2ApplicationId();
            String oldSession = access.getPsd2SessionId();
            // Andere Bank, anderes Land oder andere Kontoart: die bisherige Freigabe gilt nicht mehr.
            boolean consentInvalid = id != null && (!applicationId.equals(oldApplicationId)
                    || !trim(form.aspspName()).equals(access.getPsd2AspspName())
                    || !country(form).equals(access.getPsd2AspspCountry() == null ? DEFAULT_COUNTRY
                            : access.getPsd2AspspCountry())
                    || form.psuType() != (access.getPsd2PsuType() == null ? Psd2PsuType.BUSINESS
                            : access.getPsd2PsuType()));
            access.setAccessType(AccessType.PSD2);
            access.setName(trim(form.name()));
            access.setPsd2ApplicationId(applicationId);
            access.setPsd2AspspName(trim(form.aspspName()));
            access.setPsd2AspspCountry(country(form));
            access.setPsd2PsuType(form.psuType());
            access.setPsd2RedirectUrl(trim(form.redirectUrl()));
            if (consentInvalid) {
                access.setPsd2SessionId(null);
                access.setPsd2ValidUntil(null);
            }
            BankAccess saved = repository.save(access);
            if (consentInvalid) {
                cleanupLater(oldApplicationId, oldSession, !applicationId.equals(oldApplicationId));
            }
            log.info("PSD2-Zugang {} {}.", saved.getId(), id == null ? "angelegt" : "geändert");
            return saved;
        }
    }

    /**
     * Namen der Banken, die Enable Banking für diese Application anbietet. Ohne {@code privateKeyPem} wird der
     * gespeicherte Schlüssel genommen. Blockiert (Netz, Schlüsselbund); nicht im JavaFX-Thread aufrufen.
     */
    public List<Psd2Bank> psd2Banks(String applicationId, char[] privateKeyPem, String country) {
        String id = trim(applicationId);
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Bitte zuerst die Application-ID eingeben.");
        }
        char[] key = privateKeyPem != null ? privateKeyPem.clone() : psd2Keys.load(id).orElseThrow(
                // Ohne geladene Datei geht es nur um einen eingerichteten Zugang (neue sperrt der Dialog vorher).
                () -> Psd2KeyStore.missingKey(id, psd2Keys.isAvailable()));
        Psd2Credentials credentials = new Psd2Credentials(id, key);
        try {
            String wanted = country == null || country.isBlank() ? DEFAULT_COUNTRY : country.trim().toUpperCase();
            Map<String, Psd2Bank> banks = new LinkedHashMap<>();
            for (Psd2Connector.Aspsp aspsp : psd2.aspsps(credentials, wanted)) {
                if (aspsp.name() != null && !banks.containsKey(aspsp.name())) {
                    Set<Psd2PsuType> types = EnumSet.noneOf(Psd2PsuType.class);
                    aspsp.psuTypes().forEach(t -> Psd2PsuType.fromApiValue(t).ifPresent(types::add));
                    banks.put(aspsp.name(), new Psd2Bank(aspsp.name(), Set.copyOf(types)));
                }
            }
            return banks.values().stream()
                    .sorted(Comparator.comparing(b -> b.name().toLowerCase()))
                    .toList();
        } finally {
            credentials.wipe();
        }
    }

    /**
     * Löscht den Zugang samt Konten, Umsätzen, Überweisungsprotokoll, lokalen Bankdaten und gespeicherter PIN. Bei
     * PSD2 wird im Hintergrund die Freigabe bei Enable Banking beendet und der Schlüssel gelöscht, sofern kein
     * anderer Zugang dieselbe Application nutzt.
     */
    @Transactional
    public void delete(long id) {
        repository.findById(id).ifPresent(access -> {
            String bankCode = access.getBankCode();
            String userId = access.getUserId();
            boolean psd2Access = access.isPsd2();
            boolean fintsAccess = access.isFints();
            String applicationId = access.getPsd2ApplicationId();
            String session = access.getPsd2SessionId();
            repository.deleteWithDependentsById(id);
            if (psd2Access) {
                cleanupLater(applicationId, session, true);
            } else if (fintsAccess) {
                connector.deleteLocalData(bankCode, userId);
                pins.forgetLater(bankCode, userId);
            }
            log.info("Bank-Zugang {} gelöscht.", id);
        });
    }

    /**
     * Löscht die lokal gespeicherten Bankdaten eines Zugangs (hbci4j-Passport), z. B. wenn sie
     * sich nach einer PIN-Änderung nicht mehr öffnen lassen. Konten und Umsätze bleiben erhalten;
     * beim nächsten Abruf werden die Bankdaten neu angelegt. Bei PSD2 wird die Freigabe verworfen (und im
     * Hintergrund bei Enable Banking beendet); der nächste Abruf verlangt eine neue Freigabe.
     */
    @Transactional
    public void resetLocalData(long id) {
        BankAccess access = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
        if (access.isPsd2()) {
            String session = access.getPsd2SessionId();
            access.setPsd2SessionId(null);
            access.setPsd2ValidUntil(null);
            cleanupLater(access.getPsd2ApplicationId(), session, false);
        } else if (access.isFints()) {
            connector.deleteLocalData(access.getBankCode(), access.getUserId());
        }
        log.info("Lokale Bankdaten von Zugang {} zurückgesetzt.", id);
    }

    /** Kann eine PIN gespeichert werden (Schlüsselbund vorhanden)? */
    public boolean canStorePin() {
        return pins.isAvailable();
    }

    /** Löscht die gespeicherte PIN eines Zugangs (im Hintergrund); beim nächsten Abruf wird sie abgefragt. */
    @Transactional(readOnly = true)
    public void forgetPin(long id) {
        BankAccess access = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
        if (!access.isFints()) {
            return; // PSD2 und Amazon kennen keine PIN
        }
        pins.forgetLater(access.getBankCode(), access.getUserId());
        log.info("Gespeicherte PIN von Zugang {} wird gelöscht.", id);
    }

    /**
     * Im Hintergrund: Session bei Enable Banking beenden und, wenn gewünscht und von keinem Zugang mehr genutzt, den
     * Schlüssel aus dem Schlüsselbund löschen. Fehler werden nur geloggt.
     *
     * <p>Bewusst ohne {@code BankTaskRunner}, Fortschritt und Fehlerdialog: Der Zugang ist schon gelöscht oder
     * zurückgesetzt, der Benutzer kann nichts mehr tun, und eine Freigabe läuft bei der Bank ohnehin ab. Würde das
     * über den Runner laufen, blockierte es den nächsten Abruf.
     */
    private void cleanupLater(String applicationId, String session, boolean deleteUnusedKey) {
        if (applicationId == null) {
            return;
        }
        Runnable work = () -> {
            try {
                if (session != null) {
                    psd2Keys.load(applicationId).ifPresent(key -> {
                        Psd2Credentials credentials = new Psd2Credentials(applicationId, key);
                        try {
                            psd2.deleteSession(credentials, session);
                        } finally {
                            credentials.wipe();
                        }
                    });
                }
                if (deleteUnusedKey) {
                    synchronized (keyLock) {
                        if (!repository.existsByPsd2ApplicationId(applicationId)) {
                            psd2Keys.delete(applicationId);
                        }
                    }
                }
            } catch (RuntimeException e) {
                log.warn("Aufräumen nach PSD2-Zugang fehlgeschlagen ({}).", e.getClass().getSimpleName());
            }
        };
        // Erst nach dem Commit: sonst sieht die Prüfung „noch genutzt?“ den gerade gelöschten Zugang noch.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cleanup.execute(work);
                }
            });
        } else {
            cleanup.execute(work);
        }
    }

    /** Beginnt der Text mit einem PEM-Kopf? Ohne Kopie als String (der ließe sich nicht überschreiben). */
    private static boolean containsPemHeader(char[] pem) {
        char[] header = "-----BEGIN".toCharArray();
        outer:
        for (int i = 0; i + header.length <= pem.length; i++) {
            for (int j = 0; j < header.length; j++) {
                if (pem[i + j] != header[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static String bankCode(BankAccessForm form) {
        return form.bankCode() == null ? "" : form.bankCode().replaceAll("\\s", "");
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasHost(String url) {
        try {
            return new URI(url).getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
