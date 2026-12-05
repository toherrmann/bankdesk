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
        URL folder = DialogLayoutTest.class.getResource("/fxml");
        List<Path> dialogs;
        try (Stream<Path> files = Files.list(Path.of(folder.toURI()))) {
            dialogs = files.filter(p -> p.getFileName().toString().endsWith("-dialog.fxml")).sorted().toList();
        }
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
}
