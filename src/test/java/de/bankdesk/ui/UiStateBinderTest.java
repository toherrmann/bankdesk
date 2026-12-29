package de.bankdesk.ui;

import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;
import org.assertj.core.data.Offset;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spaltenbreiten und Trenner wie zuletzt; übernommen wird nur, was der Benutzer gezogen hat (Feature 43). */
@ExtendWith(ApplicationExtension.class)
class UiStateBinderTest {

    private final UiState state = new UiState((Path) null);
    private Stage stage;

    @AfterEach
    void close(FxRobot robot) {
        if (stage != null) {
            robot.interact(stage::close);
        }
    }

    private static TableView<String> table() {
        TableView<String> table = new TableView<>();
        table.setId("testTable");
        TableColumn<String, String> date = new TableColumn<>("Datum");
        date.setId("dateColumn");
        date.setPrefWidth(100);
        TableColumn<String, String> purpose = new TableColumn<>("Zweck");
        purpose.setId("purposeColumn");
        purpose.setPrefWidth(200);
        TableColumn<String, String> withoutId = new TableColumn<>("ohne ID");
        withoutId.setPrefWidth(80);
        table.getColumns().addAll(List.of(date, purpose, withoutId));
        return table;
    }

    /** Zeigt den Inhalt in einem eigenen Fenster; bindet vorher wie DialogService. */
    private Runnable show(FxRobot robot, javafx.scene.Parent root) {
        Runnable[] capture = new Runnable[1];
        robot.interact(() -> {
            capture[0] = UiStateBinder.bind(root, state);
            stage = new Stage();
            stage.setScene(new Scene(root, 800, 400));
            stage.show();
        });
        WaitForAsyncUtils.waitForFxEvents();
        return capture[0];
    }

    private static void fire(Node target, javafx.event.EventType<MouseEvent> type) {
        Event.fireEvent(target, new MouseEvent(type, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, false, new PickResult(target, 5, 5)));
    }

    /** Ziehen: Maus in {@code area} drücken, Maße ändern, loslassen. */
    private static void drag(FxRobot robot, Node area, Runnable resize) {
        robot.interact(() -> {
            fire(area, MouseEvent.MOUSE_PRESSED);
            resize.run();
        });
        WaitForAsyncUtils.waitForFxEvents();
        robot.interact(() -> fire(area, MouseEvent.MOUSE_RELEASED));
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    void gespeicherteBreitenWerdenGesetzt(FxRobot robot) {
        state.setColumnWidths("testTable", Map.of("dateColumn", 140.0, "unbekannt", 50.0));
        TableView<String> table = table();

        robot.interact(() -> UiStateBinder.bind(new StackPane(table), state));

        assertThat(table.getColumns().get(0).getPrefWidth()).isEqualTo(140);
        assertThat(table.getColumns().get(1).getPrefWidth()).isEqualTo(200);
        assertThat(table.getColumns().get(2).getPrefWidth()).isEqualTo(80);
    }

    @Test
    void gezogeneSpaltenWerdenUebernommen(FxRobot robot) {
        TableView<String> table = table();
        Runnable capture = show(robot, new StackPane(table));
        Node header = robot.from(table).lookup(".column-header-background").query();

        drag(robot, header, () -> table.getColumns().get(1).setPrefWidth(260));
        robot.interact(capture);

        assertThat(state.columnWidths("testTable")).containsExactly(
                Map.entry("dateColumn", 100.0), Map.entry("purposeColumn", 260.0));
    }

    @Test
    void ohneZiehenImKopfWirdNichtsUebernommen(FxRobot robot) {
        TableView<String> table = table();
        Runnable capture = show(robot, new StackPane(table));

        // Breite ändert sich ohne Benutzer (z. B. Controller oder Spaltenregel)
        robot.interact(() -> table.getColumns().get(1).setPrefWidth(300));
        // Mausdruck in den Zeilen, nicht im Kopf
        drag(robot, robot.from(table).lookup(".placeholder").query(),
                () -> table.getColumns().get(0).setPrefWidth(150));
        robot.interact(capture);

        assertThat(state.columnWidths("testTable")).isEmpty();
    }

    @Test
    void tabelleInSplitPaneWirdVorDemAnzeigenGefunden(FxRobot robot) {
        state.setColumnWidths("testTable", Map.of("purposeColumn", 333.0));
        TableView<String> table = table();
        SplitPane pane = new SplitPane(new Label("links"), table);

        robot.interact(() -> UiStateBinder.bind(new StackPane(pane), state));

        assertThat(table.getColumns().get(1).getPrefWidth()).isEqualTo(333);
    }

    @Test
    void trennerWieZuletztUndGezogenerWirdUebernommen(FxRobot robot) {
        state.setDividers("testSplit", List.of(0.7));
        SplitPane pane = new SplitPane(new StackPane(new Label("links")), new StackPane(new Label("rechts")));
        pane.setId("testSplit");
        pane.setDividerPositions(0.3);
        Runnable capture = show(robot, new StackPane(pane));

        assertThat(UiStateBinder.hasSavedDivider(pane)).isTrue();
        assertThat(pane.getDividerPositions()[0]).isCloseTo(0.7, Offset.offset(0.01));

        Node divider = robot.from(pane).lookup(".split-pane-divider").query();
        drag(robot, divider, () -> pane.setDividerPositions(0.45));
        robot.interact(capture);

        assertThat(state.dividers("testSplit")).singleElement()
                .satisfies(position -> assertThat(position).isCloseTo(0.45, Offset.offset(0.001)));
    }

    @Test
    void trennerOhneZiehenBleibtUngespeichert(FxRobot robot) {
        SplitPane pane = new SplitPane(new StackPane(new Label("links")), new StackPane(new Label("rechts")));
        pane.setId("testSplit");
        pane.setDividerPositions(0.3);
        Runnable capture = show(robot, new StackPane(pane));

        robot.interact(() -> pane.setDividerPositions(0.5));
        robot.interact(capture);

        assertThat(UiStateBinder.hasSavedDivider(pane)).isFalse();
        assertThat(state.dividers("testSplit")).isEmpty();
    }

    @Test
    void gebundeneBreiteWirdWederGesetztNochGespeichert(FxRobot robot) {
        // z. B. Füllspalte der Kontenliste: Breite an den übrigen Platz gebunden
        state.setColumnWidths("testTable", Map.of("dateColumn", 140.0, "purposeColumn", 250.0));
        TableView<String> table = table();
        TableColumn<String, ?> bound = table.getColumns().get(1);
        bound.prefWidthProperty().bind(table.widthProperty().divide(4));

        Runnable capture = show(robot, new StackPane(table));
        Node header = robot.from(table).lookup(".column-header-background").query();
        drag(robot, header, () -> table.getColumns().get(0).setPrefWidth(160));
        robot.interact(capture);

        assertThat(table.getColumns().get(0).getPrefWidth()).isEqualTo(160);
        assertThat(state.columnWidths("testTable")).containsOnlyKeys("dateColumn");
    }
}
