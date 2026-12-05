package de.bankdesk.service;

import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.BankAccess;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Gespeicherte PIN eines Bank-Zugangs: vor dem Bankaufruf laden, nach Annahme durch die Bank
 * speichern, nach einer Ablehnung löschen. Die Ablage liegt im {@link PinStore} (Schlüsselbund),
 * nie in der Datenbank.
 */
@Slf4j
@Service
public class PinService {

    private final PinStore store;
    /** Für Aufrufe aus dem JavaFX-Thread ({@link #forgetLater}), damit der Schlüsselbund ihn nicht blockiert. */
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "pin-store");
        thread.setDaemon(true);
        return thread;
    });

    public PinService(PinStore store) {
        this.store = store;
    }

    /** Kann eine PIN gespeichert werden? Schnell, darf im JavaFX-Thread aufgerufen werden. */
    public boolean isAvailable() {
        return store.isAvailable();
    }

    /**
     * Die PIN für den Bankaufruf: die eingegebene (der Aufrufer überschreibt sie) oder eine Kopie der
     * gespeicherten. Blockiert evtl.; nicht im JavaFX-Thread aufrufen.
     *
     * @throws PinRequiredException wenn keine PIN eingegeben und keine gespeichert ist
     */
    char[] resolve(BankAccess access, PinEntry entry) {
        if (entry.pin() != null) {
            return entry.pin();
        }
        return store.load(access.getBankCode(), access.getUserId()).orElseThrow(PinRequiredException::new);
    }

    /**
     * Nach Annahme der PIN durch die Bank: speichern, wenn gewünscht.
     *
     * @return Hinweis für den Benutzer, wenn das Speichern fehlschlug, sonst {@code null}
     */
    String accepted(BankAccess access, PinEntry entry, char[] pin) {
        if (!entry.save() || entry.pin() == null) {
            return null;
        }
        try {
            store.save(access.getBankCode(), access.getUserId(), pin);
            return null;
        } catch (RuntimeException e) {
            return e.getMessage() + " Sie wird beim nächsten Mal wieder abgefragt.";
        }
    }

    /**
     * Die Bank hat die PIN abgelehnt: gespeicherte PIN löschen, damit sie nicht noch einmal gesendet
     * wird. Liefert die Exception für die Oberfläche, bei einer gespeicherten PIN mit Hinweis darauf.
     */
    WrongPinException rejected(BankAccess access, PinEntry entry, WrongPinException error) {
        store.delete(access.getBankCode(), access.getUserId());
        if (entry.pin() != null) {
            return error;
        }
        log.info("Gespeicherte PIN für Zugang {} wurde abgelehnt und gelöscht.", access.getId());
        return new WrongPinException("Die gespeicherte PIN wurde abgelehnt und gelöscht. " + error.getMessage());
    }

    /** Überschreibt eine eingegebene PIN, die nicht an einen Service übergeben wurde. */
    public static void wipe(PinEntry entry) {
        wipe(entry, null);
    }

    /** Überschreibt die PIN; die eingegebene und die geladene sind dasselbe Array oder getrennte. */
    static void wipe(PinEntry entry, char[] pin) {
        if (pin != null) {
            Arrays.fill(pin, '\0');
        }
        if (entry.pin() != null) {
            Arrays.fill(entry.pin(), '\0');
        }
    }

    /** Löscht die gespeicherte PIN eines Zugangs im Hintergrund (aus dem JavaFX-Thread aufrufbar). */
    public void forgetLater(String bankCode, String userId) {
        background.execute(() -> store.delete(bankCode, userId));
    }
}
