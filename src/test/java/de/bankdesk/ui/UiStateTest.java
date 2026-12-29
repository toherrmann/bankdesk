package de.bankdesk.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Zustand der Oberfläche in ui-state.properties (Feature 43). */
class UiStateTest {

    @TempDir
    Path dir;

    @Test
    void speichertUndLiestFensterSpaltenUndTrenner() {
        Path file = dir.resolve("ui-state.properties");
        UiState state = new UiState(file);
        state.setMainWindow(new UiState.WindowBounds(120.4, 80, 1960, 800, true));
        Map<String, Double> widths = new LinkedHashMap<>();
        widths.put("dateColumn", 110.0);
        widths.put("purposeColumn", 420.6);
        state.setColumnWidths("bookingTable", widths);
        state.setDividers("bookingsSplit", List.of(0.31234));
        state.save();

        UiState loaded = new UiState(file);
        assertThat(loaded.mainWindow()).contains(new UiState.WindowBounds(120, 80, 1960, 800, true));
        assertThat(loaded.columnWidths("bookingTable")).containsExactly(
                Map.entry("dateColumn", 110.0), Map.entry("purposeColumn", 421.0));
        assertThat(loaded.dividers("bookingsSplit")).containsExactly(0.3123);
        assertThat(loaded.columnWidths("accountTable")).isEmpty();
    }

    @Test
    void ohneAenderungWirdNichtsGeschrieben() {
        Path file = dir.resolve("ui-state.properties");
        UiState state = new UiState(file);
        state.mainWindow();
        state.save();

        assertThat(file).doesNotExist();
    }

    @Test
    void ungueltigeWerteGeltenAlsNichtGespeichert() throws Exception {
        Path file = dir.resolve("ui-state.properties");
        Files.writeString(file, """
                window.main=1,2,drei,4,false
                table.bookingTable=dateColumn:110,kaputt,purposeColumn:x,:50,amountColumn:-3
                split.bookingsSplit=1.5
                unbekannt.schluessel=egal
                """);
        UiState state = new UiState(file);

        assertThat(state.mainWindow()).isEmpty();
        assertThat(state.columnWidths("bookingTable")).containsExactly(Map.entry("dateColumn", 110.0));
        assertThat(state.dividers("bookingsSplit")).isEmpty();
    }

    @Test
    void kaputteDateiGiltAlsLeer() throws Exception {
        Path file = dir.resolve("ui-state.properties");
        // ungültige Unicode-Escape-Sequenz: Properties.load wirft IllegalArgumentException
        Files.writeString(file, "window.main=\\u12G4\n");

        assertThat(new UiState(file).mainWindow()).isEmpty();
    }

    @Test
    void abgeschaltetSchreibtNie() {
        UiState state = new UiState((Path) null);
        state.setMainWindow(new UiState.WindowBounds(0, 0, 1200, 800, false));
        state.save();

        assertThat(state.mainWindow()).isPresent();
        assertThat(dir).isEmptyDirectory();
    }
}
