package de.bankdesk.bank.psd2;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Wartet auf die Rückleitung nach der Freigabe bei der Bank: entweder über den {@link CallbackServer} oder über eine
 * vom Benutzer eingefügte Adresse. Angenommen wird nur eine Rückleitung mit dem erwarteten {@code state}.
 *
 * <p>Weder {@code code} noch {@code state} werden geloggt oder in {@link #toString()} ausgegeben.
 */
public final class AuthorizationWait {

    private final String expectedState;
    private final CompletableFuture<String> code = new CompletableFuture<>();

    public AuthorizationWait(String expectedState) {
        this.expectedState = expectedState;
    }

    /** Wird mit dem Code erfüllt, mit einem Fehler beendet (Bank lehnt ab, Zeitlimit) oder abgebrochen. */
    public CompletableFuture<String> code() {
        return code;
    }

    /**
     * Wertet die Abfrageparameter einer Rückleitung aus.
     *
     * @return {@code true}, wenn die Rückleitung zu dieser Freigabe gehört (Code übernommen oder Ablehnung der Bank)
     */
    public boolean accept(String rawQuery) {
        if (!expectedState.equals(queryParam(rawQuery, "state").orElse(null))) {
            return false;
        }
        Optional<String> error = queryParam(rawQuery, "error");
        if (error.isPresent()) {
            // Nur der Fehlercode, nicht die Beschreibung der Bank.
            code.completeExceptionally(new IllegalStateException(
                    "Die Bank hat die Freigabe nicht erteilt (" + error.get() + ")."));
            return true;
        }
        Optional<String> value = queryParam(rawQuery, "code").filter(c -> !c.isBlank());
        if (value.isEmpty()) {
            return false;
        }
        code.complete(value.get());
        return true;
    }

    /** Vom Benutzer eingefügte Adresse aus der Adresszeile des Browsers. {@code false} = passt nicht. */
    public boolean acceptPastedUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            return accept(URI.create(url.trim()).getRawQuery());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Freigabe aufgeben (Zeitlimit, Abbruch). */
    public void fail(RuntimeException reason) {
        code.completeExceptionally(reason);
    }

    static Optional<String> queryParam(String rawQuery, String key) {
        if (rawQuery == null) {
            return Optional.empty();
        }
        for (String pair : rawQuery.split("&")) {
            int i = pair.indexOf('=');
            if (i > 0 && pair.substring(0, i).equals(key)) {
                return Optional.of(URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return "AuthorizationWait[done=" + code.isDone() + "]";
    }
}
