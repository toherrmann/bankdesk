package de.bankdesk.service;

import com.github.javakeyring.Keyring;
import com.github.javakeyring.PasswordAccessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * {@link PinStore} im Schlüsselbund des Betriebssystems über java-keyring: Secret Service unter
 * Linux (z. B. GNOME Keyring, KWallet), Keychain unter macOS, Credential Manager unter Windows.
 * Eintrag: Dienst {@value #SERVICE}, Name {@code <BLZ>/<Benutzerkennung>}.
 *
 * <p>java-keyring nimmt und liefert die PIN als {@code String}; ein Überschreiben im Speicher ist
 * dafür nicht möglich. Mit {@code bankdesk.pin-store.enabled=false} (z. B. in Tests) wird der
 * Schlüsselbund nie angesprochen.
 */
@Slf4j
@Component
public class KeyringPinStore implements PinStore {

    static final String SERVICE = "BankDesk";

    /** Prüft im Hintergrund, ob ein Schlüsselbund da ist (unter Linux über D-Bus). */
    private final CompletableFuture<Boolean> available;

    public KeyringPinStore(@Value("${bankdesk.pin-store.enabled:true}") boolean enabled) {
        available = enabled
                ? CompletableFuture.supplyAsync(KeyringPinStore::probe, task -> Thread.ofVirtual().start(task))
                : CompletableFuture.completedFuture(false);
    }

    private static boolean probe() {
        try (Keyring keyring = Keyring.create()) {
            log.info("Schlüsselbund für die PIN: {}.", keyring.getKeyringStorageType());
            return true;
        } catch (Exception | LinkageError e) {
            log.info("Kein Schlüsselbund verfügbar ({}); die PIN wird bei jedem Abruf abgefragt.",
                    e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean isAvailable() {
        try {
            return available.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public Optional<char[]> load(String bankCode, String userId) {
        if (!isAvailable()) {
            return Optional.empty();
        }
        try (Keyring keyring = Keyring.create()) {
            String pin = keyring.getPassword(SERVICE, key(bankCode, userId));
            return pin == null || pin.isEmpty() ? Optional.empty() : Optional.of(pin.toCharArray());
        } catch (PasswordAccessException e) {
            // java-keyring meldet so auch einen fehlenden Eintrag.
            log.debug("Keine gespeicherte PIN für BLZ {} gefunden.", bankCode);
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Schlüsselbund ließ sich nicht lesen (BLZ {}, {}).", bankCode, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public void save(String bankCode, String userId, char[] pin) {
        if (!isAvailable()) {
            throw new IllegalStateException("Kein Schlüsselbund verfügbar.");
        }
        try (Keyring keyring = Keyring.create()) {
            keyring.setPassword(SERVICE, key(bankCode, userId), new String(pin));
            log.info("PIN für BLZ {} im Schlüsselbund gespeichert.", bankCode);
        } catch (Exception e) {
            // Nur der Typ: die Meldung könnte den Eintragsnamen mit der Benutzerkennung enthalten.
            log.warn("PIN für BLZ {} ließ sich nicht speichern ({}).", bankCode, e.getClass().getSimpleName());
            throw new IllegalStateException("Die PIN ließ sich nicht im Schlüsselbund speichern.");
        }
    }

    @Override
    public void delete(String bankCode, String userId) {
        if (!isAvailable()) {
            return;
        }
        try (Keyring keyring = Keyring.create()) {
            keyring.deletePassword(SERVICE, key(bankCode, userId));
            log.info("Gespeicherte PIN für BLZ {} gelöscht.", bankCode);
        } catch (PasswordAccessException e) {
            log.debug("Keine gespeicherte PIN für BLZ {} zum Löschen.", bankCode);
        } catch (Exception e) {
            log.warn("PIN für BLZ {} ließ sich nicht löschen ({}).", bankCode, e.getClass().getSimpleName());
        }
    }

    static String key(String bankCode, String userId) {
        return bankCode + "/" + userId;
    }
}
