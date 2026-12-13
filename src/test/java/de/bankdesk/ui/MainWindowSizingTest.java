package de.bankdesk.ui;

import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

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
    void zweiterBildschirmBehaeltSeinenVersatz() {
        Rectangle2D window = MainWindowSizing.fit(new Rectangle2D(1920, 0, 2560, 1400));

        assertThat(window.getMinX()).isEqualTo(1920 + 480);
    }
}
