package de.bankdesk.ui;

import de.bankdesk.bank.UserCancelledException;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.Region;
import javafx.stage.Window;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Führt Bankaufrufe im Hintergrund aus – alle nacheinander in einem einzigen Thread, damit nie
 * zwei Sitzungen gleichzeitig auf dieselbe Passport-Datei zugreifen. Fortschritt und Status
 * stehen als Properties bereit (Statusleiste des Hauptfensters); Fehler erscheinen als Dialog,
 * ein Abbruch durch den Benutzer nur in der Statusleiste.
 *
 * <p>Alle Methoden werden im JavaFX-Thread aufgerufen; die Callbacks laufen ebenfalls dort.
 */
@Slf4j
@Component
public class BankTaskRunner {

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "bank-task");
        thread.setDaemon(true);
        return thread;
    });

    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper("");

    public ReadOnlyBooleanProperty runningProperty() {
        return running.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty statusProperty() {
        return status.getReadOnlyProperty();
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Startet {@code work} im Hintergrund. Läuft bereits ein Bankaufruf, wird nichts gestartet.
     *
     * @param owner       Fenster für Fehlermeldungen
     * @param description Statustext während des Aufrufs, z. B. "Konten werden abgerufen …"
     * @param onSuccess   läuft im JavaFX-Thread mit dem Ergebnis
     * @param onFinished  läuft im JavaFX-Thread nach Erfolg, Fehler und Abbruch (z. B. Ansicht neu laden)
     */
    public <T> void run(Window owner, String description, Callable<T> work, Consumer<T> onSuccess,
                        Runnable onFinished) {
        run(owner, description, work, onSuccess, error -> false, onFinished);
    }

    /**
     * Wie {@link #run(Window, String, Callable, Consumer, Runnable)}, mit {@code handleError} für Fehler,
     * die der Aufrufer selbst behandelt (z. B. PIN fehlt oder wurde abgelehnt): Liefert er {@code true},
     * erscheint kein Fehlerdialog. Er läuft im JavaFX-Thread, solange der Aufruf noch als laufend gilt;
     * einen Dialog oder neuen Aufruf deshalb per {@code Platform.runLater} starten.
     */
    public <T> void run(Window owner, String description, Callable<T> work, Consumer<T> onSuccess,
                        Predicate<Throwable> handleError, Runnable onFinished) {
        if (running.get()) {
            log.debug("Bankaufruf „{}“ nicht gestartet, es läuft bereits einer.", description);
            return;
        }
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(e -> {
            log.info("Bankaufruf abgeschlossen: {}", description);
            finish("Fertig.");
            onSuccess.accept(task.getValue());
            onFinished.run();
        });
        task.setOnFailed(e -> {
            Throwable error = task.getException();
            if (error instanceof UserCancelledException) {
                log.info("Bankaufruf vom Benutzer abgebrochen: {}", description);
                finish("Abgebrochen.");
                onFinished.run();
            } else if (error != null && handleError.test(error)) {
                // Nur der Typ: der Aufrufer zeigt die Meldung selbst an.
                log.info("Bankaufruf beendet ({}), wird vom Aufrufer behandelt: {}",
                        error.getClass().getSimpleName(), description);
                finish("");
                onFinished.run();
            } else {
                // Exceptions enthalten nie PIN oder TAN (siehe security.md), der Stacktrace darf ins Log.
                log.error("Bankaufruf fehlgeschlagen: {}", description, error);
                finish("Fehlgeschlagen.");
                showError(owner, error);
                onFinished.run();
            }
        });

        log.info("Bankaufruf gestartet: {}", description);
        running.set(true);
        status.set(description);
        executor.execute(task);
    }

    public <T> void run(Window owner, String description, Callable<T> work, Consumer<T> onSuccess) {
        run(owner, description, work, onSuccess, () -> { });
    }

    /** Statusleiste: ein Aufruf wurde vor dem Start abgebrochen (z. B. PIN-Dialog). */
    public void markCancelled() {
        if (!running.get()) {
            status.set("Abgebrochen.");
        }
    }

    private void finish(String text) {
        running.set(false);
        status.set(text);
    }

    private static void showError(Window owner, Throwable error) {
        String message = error != null && error.getMessage() != null ? error.getMessage() : "Unbekannter Fehler.";
        Runnable show = () -> {
            Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
            alert.initOwner(owner);
            alert.setTitle("BankDesk");
            alert.setHeaderText("Bankaufruf fehlgeschlagen");
            // Höhe nach dem Text, sonst kürzt JavaFX lange Meldungen mit „…“ (z. B. Schlüssel für Enable Banking).
            alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
            alert.showAndWait();
        };
        // Nicht direkt im Event-Handler blockieren, damit onFinished sofort laufen kann.
        Platform.runLater(show);
    }
}
