package de.bankdesk.demo;

import javafx.application.Platform;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Hilfen, um aus dem Aufnahme-Thread Code im JavaFX-Thread auszuführen. */
final class Fx {

    private Fx() {
    }

    /** Führt aus und wartet auf das Ergebnis. Nicht für Aktionen, die einen modalen Dialog öffnen. */
    static <T> T call(Supplier<T> action) {
        if (Platform.isFxApplicationThread()) {
            return action.get();
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                future.complete(action.get());
            } catch (Throwable e) {
                future.completeExceptionally(e);
            }
        });
        try {
            return future.get(30, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            StringBuilder dump = new StringBuilder("JavaFX-Thread hängt:\n");
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                if (thread.getName().contains("JavaFX") || thread.getName().contains("bank")) {
                    dump.append(thread.getName()).append('\n');
                    for (StackTraceElement element : stack) {
                        dump.append("    at ").append(element).append('\n');
                    }
                }
            });
            throw new IllegalStateException(dump.toString(), e);
        } catch (Exception e) {
            throw new IllegalStateException("JavaFX-Aufruf fehlgeschlagen", e);
        }
    }

    static void run(Runnable action) {
        call(() -> {
            action.run();
            return null;
        });
    }

    /** Startet ohne zu warten, z. B. einen Button, der einen modalen Dialog öffnet ({@code showAndWait}). */
    static void later(Runnable action) {
        Platform.runLater(action);
    }

    /** Wartet, bis der JavaFX-Thread alle anstehenden Ereignisse und ein Layout erledigt hat. */
    static void settle() {
        for (int i = 0; i < 3; i++) {
            run(() -> { });
        }
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
