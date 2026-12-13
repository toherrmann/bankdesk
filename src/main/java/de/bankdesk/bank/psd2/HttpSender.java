package de.bankdesk.bank.psd2;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** Sendet eine HTTP-Anfrage; eigenes Interface, damit Tests ohne Netz laufen. */
@FunctionalInterface
public interface HttpSender {

    Response send(HttpRequest request) throws IOException, InterruptedException;

    /** Antwort mit Statuscode und Inhalt. Der Inhalt enthält Kontodaten und wird nie geloggt. */
    record Response(int status, String body) {
        @Override
        public String toString() {
            return "Response[status=" + status + "]";
        }
    }

    /** Über den {@link HttpClient} des JDK. */
    static HttpSender of(HttpClient client) {
        return request -> {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        };
    }
}
