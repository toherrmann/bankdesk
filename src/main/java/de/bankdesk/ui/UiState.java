package de.bankdesk.ui;

import de.bankdesk.AppHome;
import de.bankdesk.service.PropertiesFile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * Zustand der Oberfläche über Neustarts (Feature 43): Lage und Größe des Hauptfensters, Spaltenbreiten der Tabellen,
 * Trenner der geteilten Bereiche, in {@code ${bankdesk.home}/ui-state.properties}. Eigene Datei statt Datenbank oder
 * {@code settings.properties} (Entscheidung des Benutzers, 29.12.2026): gehört zum Rechner und Bildschirm, nicht zu
 * den Bankdaten, gilt für beide Starter. Nur Maße, nichts Geheimes. Fehlt die Datei oder ist sie kaputt, gelten die
 * Vorgaben; löschen setzt die Ansicht zurück.
 *
 * <p>Gelesen wird beim ersten Zugriff, geändert nur im Speicher, geschrieben mit {@link #save()} beim Beenden. Nur im
 * FX-Thread benutzen. Mit {@code bankdesk.ui-state.enabled=false} (Tests, Demo) nie die Datei.
 */
@Slf4j
@Component
public class UiState {

    static final String MAIN_WINDOW = "window.main";
    static final String TABLE = "table.";
    static final String SPLIT = "split.";

    /** Lage und Größe des Hauptfensters (zuletzt nicht maximiert) und ob es maximiert war. */
    public record WindowBounds(double x, double y, double width, double height, boolean maximized) {
    }

    private final PropertiesFile file;
    private Properties values;
    private boolean changed;

    @Autowired
    public UiState(@Value("${bankdesk.ui-state.enabled:true}") boolean enabled) {
        this(enabled ? AppHome.home().resolve("ui-state.properties") : null);
    }

    /** {@code null}: nur im Speicher. */
    UiState(Path path) {
        this.file = path == null ? null : new PropertiesFile(path, "BankDesk: Zustand der Oberfläche (löschen setzt "
                + "Fenstergröße und Spaltenbreiten zurück)");
    }

    public Optional<WindowBounds> mainWindow() {
        String value = values().getProperty(MAIN_WINDOW);
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(",");
        try {
            if (parts.length == 5) {
                WindowBounds bounds = new WindowBounds(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                        Double.parseDouble(parts[2]), Double.parseDouble(parts[3]), Boolean.parseBoolean(parts[4]));
                if (bounds.width() > 0 && bounds.height() > 0) {
                    return Optional.of(bounds);
                }
            }
        } catch (NumberFormatException e) {
            // unten: wie ohne Eintrag
        }
        log.debug("Ungültige Fensterangabe in ui-state.properties ignoriert");
        return Optional.empty();
    }

    public void setMainWindow(WindowBounds bounds) {
        set(MAIN_WINDOW, String.join(",", number(bounds.x()), number(bounds.y()), number(bounds.width()),
                number(bounds.height()), Boolean.toString(bounds.maximized())));
    }

    /** Gespeicherte Breiten je Spalten-ID; leer ohne Eintrag. Ungültige Teile werden übersprungen. */
    public Map<String, Double> columnWidths(String tableId) {
        Map<String, Double> widths = new LinkedHashMap<>();
        String value = values().getProperty(TABLE + tableId);
        if (value == null) {
            return widths;
        }
        for (String part : value.split(",")) {
            int colon = part.lastIndexOf(':');
            if (colon <= 0) {
                continue;
            }
            try {
                double width = Double.parseDouble(part.substring(colon + 1));
                if (width > 0) {
                    widths.put(part.substring(0, colon).trim(), width);
                }
            } catch (NumberFormatException e) {
                // Teil überspringen
            }
        }
        return widths;
    }

    public void setColumnWidths(String tableId, Map<String, Double> widths) {
        List<String> parts = new ArrayList<>();
        widths.forEach((column, width) -> parts.add(column + ":" + number(width)));
        set(TABLE + tableId, String.join(",", parts));
    }

    /** Gespeicherte Trennerpositionen (Anteile 0–1); leer ohne Eintrag oder bei ungültigen Werten. */
    public List<Double> dividers(String splitId) {
        String value = values().getProperty(SPLIT + splitId);
        List<Double> positions = new ArrayList<>();
        if (value == null) {
            return positions;
        }
        try {
            for (String part : value.split(",")) {
                double position = Double.parseDouble(part);
                if (position <= 0 || position >= 1) {
                    return List.of();
                }
                positions.add(position);
            }
        } catch (NumberFormatException e) {
            return List.of();
        }
        return positions;
    }

    public void setDividers(String splitId, List<Double> positions) {
        set(SPLIT + splitId, String.join(",", positions.stream()
                .map(p -> String.format(Locale.ROOT, "%.4f", p)).toList()));
    }

    /** Schreibt die Datei, wenn sich seit dem Laden etwas geändert hat. */
    public void save() {
        if (file != null && changed) {
            file.store(values());
            changed = false;
        }
    }

    private void set(String key, String value) {
        if (!value.equals(values().getProperty(key))) {
            values().setProperty(key, value);
            changed = true;
        }
    }

    private Properties values() {
        if (values == null) {
            values = file == null ? new Properties() : file.load();
        }
        return values;
    }

    /** Ganze Pixel genügen; ohne Tausendertrennzeichen und unabhängig von der Sprache. */
    private static String number(double value) {
        return Long.toString(Math.round(value));
    }
}
