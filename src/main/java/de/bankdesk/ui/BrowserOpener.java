package de.bankdesk.ui;

import java.net.URI;

/**
 * Öffnet eine Adresse im Standard-Browser. Die Bean stellt {@code FxApplication} bereit (über die
 * {@code HostServices} von JavaFX); im FX-Thread aufrufen.
 */
@FunctionalInterface
public interface BrowserOpener {

    void open(URI uri);
}
