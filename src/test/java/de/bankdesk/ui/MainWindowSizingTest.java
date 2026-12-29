package de.bankdesk.ui;

import javafx.geometry.Dimension2D;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Das Hauptfenster passt auf den nutzbaren Bereich des Bildschirms (ohne Taskleiste). */
class MainWindowSizingTest {

    @Test
    void grosserBildschirmBekommtDieVorgabegroesse() {
        Rectangle2D window = MainWindowSizing.fit(new Rectangle2D(0, 0, 2560, 1400));

        assertThat(window.getWidth()).isEqualTo(MainWindowSizing.PREFERRED_WIDTH);
        assertThat(window.getHeight()).isEqualTo(MainWindowSizing.PREFERRED_HEIGHT);
        // mittig im nutzbaren Bereich
        assertThat(window.getMinX()).isEqualTo(480);
        assertThat(window.getMinY()).isEqualTo(250);
    }

    @Test
    void fullHdMit125ProzentNutztNeunzigProzentDerFlaeche() {
        // 1920 × 1080 bei 125 %: 1536 × 864 logisch, abzüglich 48 px Taskleiste unten
        Rectangle2D window = MainWindowSizing.fit(new Rectangle2D(0, 0, 1536, 816));

        assertThat(window.getWidth()).isEqualTo(1382);
        assertThat(window.getHeight()).isEqualTo(734);
        assertThat(window.getMaxX()).isLessThanOrEqualTo(1536);
        assertThat(window.getMaxY()).isLessThanOrEqualTo(816);
    }

    @Test
    void kleinerBildschirmBekommtMindestgroesseInnerhalbDesBildschirms() {
        // 1920 × 1080 bei 150 %: 1280 × 720 logisch, abzüglich Panel oben
        Rectangle2D window = MainWindowSizing.fit(new Rectangle2D(0, 32, 1280, 688));

        assertThat(window.getWidth()).isEqualTo(1152);
        assertThat(window.getHeight()).isEqualTo(MainWindowSizing.MIN_HEIGHT);
        assertThat(window.getMinY()).isGreaterThanOrEqualTo(32);
        assertThat(window.getMaxY()).isLessThanOrEqualTo(720);
    }

    @Test
    void bildschirmKleinerAlsMindestgroesseWirdGanzGenutzt() {
        Rectangle2D window = MainWindowSizing.fit(new Rectangle2D(0, 0, 1000, 560));

        assertThat(window).isEqualTo(new Rectangle2D(0, 0, 1000, 560));
    }

    @Test
    void fensterUntenUeberDemRandWirdHochgeschoben() {
        // GTK: Titelleiste kam nach dem Setzen der Größe dazu, das Fenster endet unter dem Bildschirmrand
        Rectangle2D screen = new Rectangle2D(0, 27, 1366, 741);
        Rectangle2D window = new Rectangle2D(171, 80, 1229, 704);

        Rectangle2D inside = MainWindowSizing.inside(window, screen);

        assertThat(inside).isEqualTo(new Rectangle2D(137, 64, 1229, 704));
        assertThat(inside.getMaxY()).isLessThanOrEqualTo(screen.getMaxY());
    }

    @Test
    void zuHohesFensterWirdAufDenBildschirmVerkleinert() {
        Rectangle2D screen = new Rectangle2D(0, 27, 1366, 741);

        Rectangle2D inside = MainWindowSizing.inside(new Rectangle2D(100, 50, 1200, 800), screen);

        assertThat(inside).isEqualTo(new Rectangle2D(100, 27, 1200, 741));
    }

    @Test
    void fensterImBildschirmBleibtUnveraendert() {
        Rectangle2D screen = new Rectangle2D(0, 0, 1920, 1040);
        Rectangle2D window = new Rectangle2D(160, 70, 1600, 900);

        assertThat(MainWindowSizing.inside(window, screen)).isEqualTo(window);
    }

    @Test
    void bildschirmMitDerGroesstenUeberschneidungGewinnt() {
        // Zweitbildschirm steht in der Liste vorn, das Fenster ragt nur wenige Pixel hinein
        List<Rectangle2D> screens = List.of(new Rectangle2D(1920, 0, 1366, 768), new Rectangle2D(0, 0, 1920, 1080));
        Rectangle2D window = new Rectangle2D(400, 100, 1530, 800);

        assertThat(MainWindowSizing.largestOverlap(window, screens)).isEqualTo(1);
    }

    @Test
    void ohneUeberschneidungKeinBildschirm() {
        List<Rectangle2D> screens = List.of(new Rectangle2D(0, 0, 1920, 1080));

        assertThat(MainWindowSizing.largestOverlap(new Rectangle2D(3000, 0, 800, 600), screens)).isEqualTo(-1);
    }

    @Test
    void abweichungUnterEinemPixelZaehltNicht() {
        Rectangle2D window = new Rectangle2D(100, 12.8, 1200, 700);

        assertThat(MainWindowSizing.nearlyEqual(new Rectangle2D(100, 13, 1200, 700), window)).isTrue();
        assertThat(MainWindowSizing.nearlyEqual(new Rectangle2D(100, 14, 1200, 700), window)).isFalse();
    }

    @Test
    void mindestgroesseAufKleinemBildschirmBegrenzt() {
        Dimension2D minimum = MainWindowSizing.minimumFor(new Rectangle2D(1920, 0, 1024, 600));

        assertThat(minimum).isEqualTo(new Dimension2D(1024, 600));
    }

    @Test
    void mindestgroesseAufGrossemBildschirmUnveraendert() {
        Dimension2D minimum = MainWindowSizing.minimumFor(new Rectangle2D(0, 0, 1920, 1040));

        assertThat(minimum).isEqualTo(new Dimension2D(MainWindowSizing.MIN_WIDTH, MainWindowSizing.MIN_HEIGHT));
    }

    @Test
    void zweiterBildschirmBehaeltSeinenVersatz() {
        Rectangle2D window = MainWindowSizing.fit(new Rectangle2D(1920, 0, 2560, 1400));

        assertThat(window.getMinX()).isEqualTo(1920 + 480);
    }

    // --- Feature 43: gespeicherte Lage und Größe ---

    private static final Rectangle2D FULL_HD = new Rectangle2D(0, 0, 1920, 1080);
    private static final Rectangle2D FULL_HD_VISUAL = new Rectangle2D(0, 0, 1920, 1040);

    @Test
    void gespeicherteMasseWerdenUebernommen() {
        var restored = MainWindowSizing.restored(new UiState.WindowBounds(100, 50, 1700, 900, false),
                List.of(FULL_HD), List.of(FULL_HD_VISUAL));

        assertThat(restored).contains(new Rectangle2D(100, 50, 1700, 900));
    }

    @Test
    void aufAbgestecktemZweitbildschirmGiltDieVorgabe() {
        var restored = MainWindowSizing.restored(new UiState.WindowBounds(2200, 100, 1600, 900, false),
                List.of(FULL_HD), List.of(FULL_HD_VISUAL));

        assertThat(restored).isEmpty();
    }

    @Test
    void groesserAlsDerBildschirmWirdEingepasst() {
        // zuletzt auf 2560 × 1440, jetzt Full HD
        var restored = MainWindowSizing.restored(new UiState.WindowBounds(200, 100, 2400, 1300, false),
                List.of(FULL_HD), List.of(FULL_HD_VISUAL));

        assertThat(restored).contains(new Rectangle2D(0, 0, 1920, 1040));
    }

    @Test
    void kleinerAlsDieMindestgroesseWirdVergroessert() {
        var restored = MainWindowSizing.restored(new UiState.WindowBounds(10, 10, 400, 300, false),
                List.of(FULL_HD), List.of(FULL_HD_VISUAL));

        assertThat(restored).contains(new Rectangle2D(10, 10, MainWindowSizing.MIN_WIDTH, MainWindowSizing.MIN_HEIGHT));
    }

    @Test
    void zweiterBildschirmMitDemGroesstenTeil() {
        Rectangle2D second = new Rectangle2D(1920, 0, 2560, 1440);
        var restored = MainWindowSizing.restored(new UiState.WindowBounds(1800, 100, 2000, 1000, false),
                List.of(FULL_HD, second), List.of(FULL_HD_VISUAL, second));

        // überwiegend auf dem zweiten: dorthin geschoben
        assertThat(restored).contains(new Rectangle2D(1920, 100, 2000, 1000));
    }
}
