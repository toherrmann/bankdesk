package de.bankdesk.service.update;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Netzzugriffe der Update-Prüfung; eigenes Interface, damit Tests ohne Netz laufen. */
public interface UpdateHttp {

    /** Lädt einen Text (JSON, Prüfsummen). Status ungleich 200 ist ein Fehler. */
    String get(URI uri) throws IOException, InterruptedException;

    /**
     * Lädt eine Datei.
     *
     * @param progress  geladene Bytes bisher
     * @param cancelled {@code true} = abbrechen ({@link CancellationException})
     */
    void download(URI uri, Path target, LongConsumer progress, BooleanSupplier cancelled)
            throws IOException, InterruptedException;

    /** Über den {@link HttpClient} des JDK; folgt Weiterleitungen nur von https nach https. */
    static UpdateHttp jdk(String userAgent) {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        return new UpdateHttp() {
            @Override
            public String get(URI uri) throws IOException, InterruptedException {
                HttpResponse<String> response = client.send(request(uri, Duration.ofSeconds(20)),
                        HttpResponse.BodyHandlers.ofString());
                check(response.statusCode());
                return response.body();
            }

            @Override
            public void download(URI uri, Path target, LongConsumer progress, BooleanSupplier cancelled)
                    throws IOException, InterruptedException {
                HttpResponse<InputStream> response = client.send(request(uri, Duration.ofMinutes(30)),
                        HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream in = response.body()) {
                    check(response.statusCode());
                    try (OutputStream out = Files.newOutputStream(target)) {
                        byte[] buffer = new byte[64 * 1024];
                        long total = 0;
                        int read;
                        while ((read = in.read(buffer)) >= 0) {
                            if (cancelled.getAsBoolean()) {
                                throw new CancellationException("Download abgebrochen");
                            }
                            out.write(buffer, 0, read);
                            total += read;
                            progress.accept(total);
                        }
                    }
                }
            }

            private HttpRequest request(URI uri, Duration timeout) {
                return HttpRequest.newBuilder(uri)
                        .header("Accept", "application/vnd.github+json, application/octet-stream;q=0.9, */*;q=0.8")
                        .header("User-Agent", userAgent)
                        .timeout(timeout)
                        .GET()
                        .build();
            }

            private static void check(int status) throws IOException {
                if (status != 200) {
                    throw new IOException(status == 404 ? "Kein Release auf GitHub gefunden (HTTP 404)."
                            : "GitHub antwortet mit HTTP " + status + ".");
                }
            }
        };
    }
}
