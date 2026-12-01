package de.bankdesk.ui;

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Kurze Hinweise in der Statusleiste des Hauptfensters (wie {@code showStatus} in faktura): der
 * {@link MainController} zeigt jede neue Meldung an und blendet sie nach einigen Sekunden aus.
 * Für Ergebnisse und Hinweise; Fehler von Bankaufrufen und Rückfragen bleiben Dialoge.
 *
 * <p>Nur im JavaFX-Thread aufrufen.
 */
@Component
public class StatusInfo {

    /**
     * Eine Meldung. {@code sequence} macht jede Meldung verschieden: JavaFX meldet Änderungen nur bei
     * ungleichen Werten ({@code equals}), gleicher Text soll aber erneut erscheinen.
     */
    public record Message(long sequence, String text, boolean warning) {
    }

    private long sequence;

    private final ReadOnlyObjectWrapper<Message> message = new ReadOnlyObjectWrapper<>();

    public ReadOnlyObjectProperty<Message> messageProperty() {
        return message.getReadOnlyProperty();
    }

    public Message getMessage() {
        return message.get();
    }

    /** Hinweis, z. B. Ergebnis eines Abrufs. */
    public void show(String title, String text) {
        message.set(new Message(++sequence, oneLine(title, text), false));
    }

    /** Hinweis, der auffallen soll (z. B. Abruf mit Warnungen). */
    public void warn(String title, String text) {
        message.set(new Message(++sequence, oneLine(title, text), true));
    }

    /** Die Statusleiste ist einzeilig: Zeilen und Aufzählungspunkte werden mit „·“ verbunden. */
    private static String oneLine(String title, String text) {
        String body = Arrays.stream(text.split("\n"))
                .map(line -> line.strip().replaceFirst("^•\\s*", ""))
                .filter(line -> !line.isEmpty())
                .collect(Collectors.joining(" · "));
        return title + ": " + body;
    }
}
