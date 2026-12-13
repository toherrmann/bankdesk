package de.bankdesk.service;

import com.github.javakeyring.Keyring;
import com.github.javakeyring.PasswordAccessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * {@link Psd2KeyStore} im Schlüsselbund des Betriebssystems über java-keyring, wie {@link KeyringPinStore}.
 * Eintrag: Dienst {@value KeyringPinStore#SERVICE}, Name {@code psd2/<Application-ID>}. Ob ein Schlüsselbund da
 * ist (und ob er in Tests abgeschaltet ist), entscheidet {@link KeyringPinStore}.
 *
 * <p>java-keyring nimmt und liefert den Schlüssel als {@code String}; ein Überschreiben im Speicher ist dafür nicht
 * möglich.
 */
@Slf4j
@Component
public class KeyringPsd2KeyStore implements Psd2KeyStore {

    private final PinStore pinStore;

    public KeyringPsd2KeyStore(PinStore pinStore) {
        this.pinStore = pinStore;
    }

    @Override
    public boolean isAvailable() {
        return pinStore.isAvailable();
    }

    @Override
    public Optional<char[]> load(String applicationId) {
        if (!isAvailable()) {
            return Optional.empty();
        }
        try (Keyring keyring = Keyring.create()) {
            String pem = keyring.getPassword(KeyringPinStore.SERVICE, key(applicationId));
            return pem == null || pem.isEmpty() ? Optional.empty() : Optional.of(pem.toCharArray());
        } catch (PasswordAccessException e) {
            log.debug("Kein PSD2-Schlüssel im Schlüsselbund gefunden.");
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Schlüsselbund ließ sich nicht lesen ({}).", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public void save(String applicationId, char[] privateKeyPem) {
        if (!isAvailable()) {
            throw new IllegalStateException("Kein Schlüsselbund verfügbar.");
        }
        try (Keyring keyring = Keyring.create()) {
            keyring.setPassword(KeyringPinStore.SERVICE, key(applicationId), new String(privateKeyPem));
            log.info("PSD2-Schlüssel im Schlüsselbund gespeichert.");
        } catch (Exception e) {
            log.warn("PSD2-Schlüssel ließ sich nicht speichern ({}).", e.getClass().getSimpleName());
            throw new IllegalStateException("Der Schlüssel ließ sich nicht im Schlüsselbund speichern.");
        }
    }

    @Override
    public void delete(String applicationId) {
        if (!isAvailable()) {
            return;
        }
        try (Keyring keyring = Keyring.create()) {
            keyring.deletePassword(KeyringPinStore.SERVICE, key(applicationId));
            log.info("PSD2-Schlüssel aus dem Schlüsselbund gelöscht.");
        } catch (PasswordAccessException e) {
            log.debug("Kein PSD2-Schlüssel zum Löschen.");
        } catch (Exception e) {
            log.warn("PSD2-Schlüssel ließ sich nicht löschen ({}).", e.getClass().getSimpleName());
        }
    }

    static String key(String applicationId) {
        return "psd2/" + applicationId;
    }
}
