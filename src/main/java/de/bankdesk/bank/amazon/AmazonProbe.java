package de.bankdesk.bank.amazon;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Strukturprobe (Diagnose, {@code bankdesk.amazon.probe=true}): schreibt je gelesener Seite Text und DOM-Gerüst in
 * eine Datei, damit sich der Parser an den echten Aufbau anpassen lässt. Ziffern werden zu {@code 9}, E-Mail-Adressen
 * zu {@code x@x}; Artikeltitel bleiben lesbar. Die Dateien liegen unter {@code data/} (nicht im Repository), ins Log
 * kommt nur ihre Anzahl.
 */
@Slf4j
@Component
public class AmazonProbe {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern DIGIT = Pattern.compile("\\d");

    private final boolean enabled;
    private final Path dir;

    public AmazonProbe(@Value("${bankdesk.amazon.probe:false}") boolean enabled,
                       @Value("${bankdesk.amazon.probe-dir:${bankdesk.home:.}/data/amazon-probe}") String dir) {
        if (enabled) {
            log.info("Amazon-Strukturprobe aktiv, Ordner {}.", dir);
        }
        this.enabled = enabled;
        this.dir = Path.of(dir).toAbsolutePath().normalize();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Path dir() {
        return dir;
    }

    /** Schreibt die Seite als {@code <name>.txt}; ohne Probe nichts. */
    public void write(String name, AmazonPage page) {
        if (!enabled) {
            return;
        }
        String content = "Adresse: " + mask(page.url() == null ? "" : page.url().getPath()) + "\n"
                + "Titel: " + mask(page.title()) + "\n\n"
                + "=== Text ===\n" + mask(page.text()) + "\n\n"
                + "=== Gerüst ===\n" + mask(page.structure()) + "\n";
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(name + ".txt"), content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Strukturprobe ließ sich nicht schreiben.", e);
        }
        log.info("Amazon-Strukturprobe: Seite „{}“ geschrieben.", name);
    }

    /** Ziffern → 9, E-Mail-Adressen → x@x. */
    static String mask(String text) {
        if (text == null) {
            return "";
        }
        return DIGIT.matcher(EMAIL.matcher(text).replaceAll("x@x")).replaceAll("9");
    }
}
