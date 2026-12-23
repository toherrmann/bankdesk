package de.bankdesk.ui;

import de.bankdesk.service.LedgerAccountSuggestion;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Vorschlagsliste für Sachkonten: erscheint nur bei Buchstaben (mindestens zwei) und Treffern. */
@ExtendWith(ApplicationExtension.class)
class LedgerAccountSuggestTest {

    private static final List<LedgerAccountSuggestion> MIETE = List.of(
            new LedgerAccountSuggestion("4210", "Miete", null),
            new LedgerAccountSuggestion("4220", "Miete Garage", null));

    private final List<String> searched = new ArrayList<>();
    private final AtomicInteger defaultFired = new AtomicInteger();
    private TextField field;

    @Start
    void start(Stage stage) {
        field = new TextField();
        Button save = new Button("Speichern");
        save.setDefaultButton(true);
        save.setOnAction(e -> defaultFired.incrementAndGet());
        LedgerAccountSuggest.attach(field, text -> {
            searched.add(text);
            return text.toLowerCase().startsWith("mie") ? MIETE : List.of();
        });
        // zweites Anhängen (z. B. erneutes startEdit) darf nichts doppeln
        LedgerAccountSuggest.attach(field, text -> {
            throw new AssertionError("zweite Suche angehängt");
        });
        stage.setScene(new Scene(new VBox(field, save), 400, 200));
        stage.show();
        field.requestFocus();
    }

    private void type(FxRobot robot, String text) {
        robot.interact(() -> field.setText(text));
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void key(FxRobot robot, KeyCode code) {
        FxTestSupport.key(robot, field, code);
    }

    @Test
    void erscheintErstAbZweiBuchstabenOhneZiffern(FxRobot robot) {
        type(robot, "m");
        assertThat(LedgerAccountSuggest.isShowing(field)).isFalse();
        type(robot, "4mie");
        assertThat(LedgerAccountSuggest.isShowing(field)).isFalse();
        assertThat(searched).isEmpty();

        type(robot, "mi");
        assertThat(searched).containsExactly("mi");
        type(robot, "mie");
        assertThat(LedgerAccountSuggest.isShowing(field)).isTrue();
        assertThat(LedgerAccountSuggest.listOf(field).getItems()).isEqualTo(MIETE);
        assertThat(searched).containsExactly("mi", "mie");

        type(robot, "mie1");
        assertThat(LedgerAccountSuggest.isShowing(field)).isFalse();
    }

    @Test
    void ohneTrefferKeineListe(FxRobot robot) {
        type(robot, "mie");
        assertThat(LedgerAccountSuggest.isShowing(field)).isTrue();

        type(robot, "xyz");
        assertThat(LedgerAccountSuggest.isShowing(field)).isFalse();
    }

    @Test
    void pfeilUndEnterSetzenDieNummerOhneStandardButton(FxRobot robot) {
        type(robot, "Miete");
        key(robot, KeyCode.DOWN);
        key(robot, KeyCode.ENTER);

        assertThat(field.getText()).isEqualTo("4220");
        assertThat(LedgerAccountSuggest.isShowing(field)).isFalse();
        assertThat(defaultFired).hasValue(0);
    }

    @Test
    void escapeSchliesstNurDieListe(FxRobot robot) {
        type(robot, "Miete");
        key(robot, KeyCode.ESCAPE);

        assertThat(LedgerAccountSuggest.isShowing(field)).isFalse();
        assertThat(field.getText()).isEqualTo("Miete");
    }

    @Test
    void klickAufEinenEintragSetztDieNummer(FxRobot robot) {
        type(robot, "Miete");

        robot.clickOn("4210  Miete");

        assertThat(field.getText()).isEqualTo("4210");
    }

    @Test
    void zeileMitPlannameNurBeiSucheInAllenPlaenen() {
        assertThat(LedgerAccountSuggest.label(new LedgerAccountSuggestion("4210", "Miete", null)))
                .isEqualTo("4210  Miete");
        assertThat(LedgerAccountSuggest.label(new LedgerAccountSuggestion("4210", "Miete", "SKR03")))
                .isEqualTo("4210  Miete (SKR03)");
    }
}
