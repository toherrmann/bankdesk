package de.bankdesk.ui;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spaltenbreiten und Trenner werden über die {@code fx:id} gespeichert (Feature 43, {@link UiStateBinder}). Ohne ID
 * würde nichts gemerkt; zwei gleiche IDs von Tabellen oder SplitPanes teilten sich ihre Werte.
 */
class FxmlIdsTest {

    @Test
    void tabellenSpaltenUndSplitPanesHabenEindeutigeIds() throws Exception {
        File[] files = Objects.requireNonNull(new File("src/main/resources/fxml").listFiles((d, n) -> n.endsWith(".fxml")));
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        // fx:id ohne Namensraum lesen: die Dateien nutzen http://javafx.com/fxml und …/fxml/1
        List<String> missing = new ArrayList<>();
        Map<String, String> owners = new HashMap<>();
        List<String> duplicates = new ArrayList<>();
        int tables = 0;
        for (File file : files) {
            var document = factory.newDocumentBuilder().parse(file);
            for (String tag : List.of("TableView", "TableColumn", "SplitPane")) {
                NodeList elements = document.getElementsByTagName(tag);
                for (int i = 0; i < elements.getLength(); i++) {
                    Element element = (Element) elements.item(i);
                    if (element.hasAttribute("fx:constant")) {
                        continue; // <columnResizePolicy><TableView fx:constant=…/>
                    }
                    String id = element.getAttribute("fx:id");
                    if (id.isEmpty()) {
                        missing.add(file.getName() + ": " + tag);
                    } else if (!tag.equals("TableColumn")) {
                        tables++;
                        String other = owners.putIfAbsent(id, file.getName());
                        if (other != null) {
                            duplicates.add(id + " (" + other + ", " + file.getName() + ")");
                        }
                    }
                }
            }
        }

        assertThat(tables).isGreaterThan(10);
        assertThat(missing).isEmpty();
        assertThat(duplicates).isEmpty();
    }
}
