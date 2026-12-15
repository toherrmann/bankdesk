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

    /** Ergebnis der Prüfung einer Rückleitung. */
    public sealed interface Outcome {
        /** Gehört nicht zu dieser Freigabe (anderer {@code state}, kein Code). */
        record NoMatch() implements Outcome {
        }

        /** Freigabe erteilt. */
        record Code(String value) implements Outcome {
            @Override
            public String toString() {
                return "Code[…]";
            }
        }

        /** Die Bank hat die Freigabe nicht erteilt; nur der Fehlercode, nicht die Beschreibung. */
        record Rejected(String error) implements Outcome {
        }
    }

    /** {@code null}, solange die Freigabe noch nicht gestartet ist: dann passt keine Rückleitung. */
    private volatile String expectedState;
    private final CompletableFuture<String> code = new CompletableFuture<>();

    public AuthorizationWait(String expectedState) {
        this.expectedState = expectedState;
    }

    /** Ohne {@code state}: der Rückleitungs-Server kann so vor der Freigabe starten; siehe {@link #expect}. */
    public AuthorizationWait() {
        this(null);
    }

    /** Setzt den {@code state} der gestarteten Freigabe. */
    public void expect(String state) {
        this.expectedState = state;
    }

    /** Wird mit dem Code erfüllt, mit einem Fehler beendet (Bank lehnt ab, Zeitlimit) oder abgebrochen. */
    public CompletableFuture<String> code() {
        return code;
    }

    /** Prüft die Abfrageparameter einer Rückleitung, ohne die Freigabe abzuschließen. */
    public Outcome check(String rawQuery) {
        String expected = expectedState;
        if (expected == null || !expected.equals(queryParam(rawQuery, "state").orElse(null))) {
            return new Outcome.NoMatch();
        }
        Optional<String> error = queryParam(rawQuery, "error");
        if (error.isPresent()) {
            return new Outcome.Rejected(error.get());
        }
        return queryParam(rawQuery, "code").filter(c -> !c.isBlank())
                .<Outcome>map(Outcome.Code::new)
                .orElse(new Outcome.NoMatch());
    }

    /** Schließt die Freigabe mit dem Ergebnis von {@link #check} ab ({@link Outcome.NoMatch} ändert nichts). */
    public void complete(Outcome outcome) {
        switch (outcome) {
            case Outcome.Code c -> code.complete(c.value());
            case Outcome.Rejected r -> code.completeExceptionally(new IllegalStateException(
                    "Die Bank hat die Freigabe nicht erteilt (" + r.error() + ")."));
            case Outcome.NoMatch n -> { }
        }
    }

    /**
     * Prüft eine Rückleitung und schließt die Freigabe gleich ab.
     *
     * @return {@code true}, wenn die Rückleitung zu dieser Freigabe gehört (Code übernommen oder Ablehnung der Bank)
     */
    public boolean accept(String rawQuery) {
        Outcome outcome = check(rawQuery);
        complete(outcome);
        return !(outcome instanceof Outcome.NoMatch);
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

    /**
     * Wert eines Abfrageparameters, prozentkodiert wie in einer URI: ein wörtliches {@code +} bleibt ein {@code +}.
     * Ungültige Kodierung zählt als fehlender Parameter.
     */
    static Optional<String> queryParam(String rawQuery, String key) {
        if (rawQuery == null) {
            return Optional.empty();
        }
        for (String pair : rawQuery.split("&")) {
            int i = pair.indexOf('=');
            if (i > 0 && pair.substring(0, i).equals(key)) {
                try {
                    return Optional.of(URLDecoder.decode(pair.substring(i + 1).replace("+", "%2B"),
                            StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return "AuthorizationWait[done=" + code.isDone() + "]";
    }
}
