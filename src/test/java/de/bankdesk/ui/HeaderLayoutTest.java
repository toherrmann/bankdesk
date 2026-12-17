package de.bankdesk.ui;

import de.bankdesk.ui.HeaderLayout.Mode;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kordamp.ikonli.javafx.FontIcon;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import static org.assertj.core.api.Assertions.assertThat;

/** Kopfzeile wie in {@code main.fxml}: acht Navigations-Buttons, Platzhalter, Trennlinie, Logo. */
@ExtendWith(ApplicationExtension.class)
class HeaderLayoutTest {

    private static final String[][] NAV = {{"Bank-Zugänge", "fas-university"}, {"Konten", "fas-wallet"},
            {"Umsätze", "fas-list-alt"}, {"Depot", "fas-chart-line"}, {"Daueraufträge", "fas-redo-alt"},
            {"Kontoauszüge", "fas-file-pdf"}, {"Kontenpläne", "fas-book"}, {"Regeln", "fas-filter"}};

    private HBox header;
    private HBox logo;

    @Start
    void start(Stage stage) {
        header = new HBox();
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("app-header");
        for (String[] nav : NAV) {
            ToggleButton button = new ToggleButton(nav[0], new FontIcon(nav[1]));
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.getStyleClass().add("nav-button");
            header.getChildren().add(button);
        }
        Region filler = new Region();
        HBox.setHgrow(filler, Priority.ALWAYS);
        Region divider = new Region();
        divider.getStyleClass().add("header-divider");
        Label title = new Label("BankDesk");
        title.getStyleClass().add("app-title");
        Label subtitle = new Label("Online-Banking @Home");
        subtitle.getStyleClass().add("app-subtitle");
        FontIcon icon = new FontIcon("fas-landmark");
        icon.getStyleClass().add("app-logo");
        logo = new HBox(10, icon, new VBox(1, title, subtitle));
        logo.setMinWidth(Region.USE_PREF_SIZE);
        header.getChildren().addAll(filler, divider, logo);
        Scene scene = new Scene(new Group(header));
        scene.getStylesheets().add(getClass().getResource("/css/bankdesk.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
        HeaderLayout.install(header);
    }

    private Mode resize(FxRobot robot, double width) {
        robot.interact(() -> {
            header.resize(width, header.prefHeight(width));
            header.layout();
        });
        return HeaderLayout.modeOf(header);
    }

    /** Das Logo liegt ganz in der Kopfzeile (innerhalb des Innenabstands). */
    private void assertLogoVisible() {
        Bounds bounds = logo.getBoundsInParent();
        assertThat(bounds.getMaxX()).isLessThanOrEqualTo(header.getWidth() - header.getInsets().getRight() + 0.5);
    }

    @Test
    void stufenNachBreite() {
        assertThat(HeaderLayout.modeFor(1500, 1500, 1100)).isEqualTo(Mode.WIDE);
        assertThat(HeaderLayout.modeFor(1499, 1500, 1100)).isEqualTo(Mode.COMPACT);
        assertThat(HeaderLayout.modeFor(1100, 1500, 1100)).isEqualTo(Mode.COMPACT);
        assertThat(HeaderLayout.modeFor(1099, 1500, 1100)).isEqualTo(Mode.ICONS);
    }

    @Test
    void standardbreiteZeigtAllesMitText(FxRobot robot) {
        assertThat(resize(robot, 1600)).isEqualTo(Mode.WIDE);
        assertLogoVisible();
    }

    @Test
    void schmalerKompaktUndAmSchmalstenNurIcons(FxRobot robot) {
        assertThat(resize(robot, 1200)).isEqualTo(Mode.COMPACT);
        assertLogoVisible();

        assertThat(resize(robot, 900)).isEqualTo(Mode.ICONS);
        assertLogoVisible();
        assertThat(header.lookup(".app-subtitle").isVisible()).isFalse();

        assertThat(resize(robot, 1600)).isEqualTo(Mode.WIDE);
        assertThat(header.lookup(".app-subtitle").isVisible()).isTrue();
    }

    @Test
    void navigationHatTooltipsMitDemText() {
        assertThat(header.getChildren()).filteredOn(ToggleButton.class::isInstance)
                .extracting(node -> ((ToggleButton) node).getTooltip().getText())
                .startsWith("Bank-Zugänge", "Konten");
    }
}
