package de.bankdesk.ui;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dialoge haben eine feste Größe (nicht größenveränderbar, Fenster passt sich der Szene an). Ein
 * umbrechendes Label ({@code wrapText="true"}) behält dort ohne {@code minHeight="-Infinity"}
 * (USE_PREF_SIZE) die Mindesthöhe einer Zeile, und JavaFX schneidet den Rest mit „…“ ab – z. B. den
 * Freigabetext der Bank im TAN-Dialog. Headless fällt das nicht auf (andere Schriftmetriken),
 * deshalb wird die Einstellung in allen Dialog-FXMLs geprüft.
 */
class DialogLayoutTest {

    @Test
    void umbrechendeLabelsInDialogenWerdenNichtAbgeschnitten() throws Exception {
        List<Path> dialogs = dialogs();
        assertThat(dialogs).hasSizeGreaterThanOrEqualTo(6);

        List<String> missing = new ArrayList<>();
        for (Path dialog : dialogs) {
            NodeList labels = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(dialog.toFile()).getElementsByTagName("Label");
            for (int i = 0; i < labels.getLength(); i++) {
                Element label = (Element) labels.item(i);
                if ("true".equals(label.getAttribute("wrapText")) && !"-Infinity".equals(label.getAttribute("minHeight"))) {
                    String id = label.getAttribute("fx:id");
                    missing.add(dialog.getFileName() + ": " + (id.isEmpty() ? label.getAttribute("text") : "#" + id));
                }
            }
        }
        assertThat(missing).as("umbrechende Labels ohne minHeight=\"-Infinity\"").isEmpty();
    }

    /**
     * Radio-Buttons und Checkboxen dürfen in Dialogen nicht schmaler als ihr Text werden, sonst schneidet
     * JavaFX ihn mit „…“ ab (z. B. „Vorhandenen Kontenplan“ im Import-Dialog in einer zu schmalen
     * Rasterspalte). Headless fällt das nicht auf, deshalb {@code minWidth="-Infinity"} (USE_PREF_SIZE).
     */
    @Test
    void radioButtonsUndCheckboxenInDialogenWerdenNichtAbgeschnitten() throws Exception {
        List<String> missing = new ArrayList<>();
        for (Path dialog : dialogs()) {
            var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(dialog.toFile());
            for (String tag : List.of("RadioButton", "CheckBox")) {
                NodeList controls = document.getElementsByTagName(tag);
                for (int i = 0; i < controls.getLength(); i++) {
                    Element control = (Element) controls.item(i);
                    if (!"-Infinity".equals(control.getAttribute("minWidth"))) {
                        missing.add(dialog.getFileName() + ": " + control.getAttribute("text"));
                    }
                }
            }
        }
        assertThat(missing).as("Radio-Buttons/Checkboxen ohne minWidth=\"-Infinity\"").isEmpty();
    }

    private static List<Path> dialogs() throws Exception {
        URL folder = DialogLayoutTest.class.getResource("/fxml");
        try (Stream<Path> files = Files.list(Path.of(folder.toURI()))) {
            return files.filter(p -> p.getFileName().toString().endsWith("-dialog.fxml")).sorted().toList();
        }
    }
}
