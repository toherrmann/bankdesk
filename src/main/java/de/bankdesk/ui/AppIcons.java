package de.bankdesk.ui;

import javafx.scene.image.Image;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

import java.util.List;
import java.util.Objects;

/** Programmsymbol für Fenster (Titelleiste, Taskleiste); erzeugt mit {@code ./gradlew appIcons}. */
@UtilityClass
public class AppIcons {

    private static List<Image> images;

    public static void apply(Stage stage) {
        stage.getIcons().setAll(images());
    }

    private static synchronized List<Image> images() {
        if (images == null) {
            images = List.of(16, 32, 64, 128, 256).stream()
                    .map(size -> new Image(Objects.requireNonNull(
                            AppIcons.class.getResource("/icons/bankdesk-" + size + ".png")).toExternalForm()))
                    .toList();
        }
        return images;
    }
}
