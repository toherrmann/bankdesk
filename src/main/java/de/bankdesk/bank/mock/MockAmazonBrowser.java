package de.bankdesk.bank.mock;

import de.bankdesk.bank.amazon.AmazonBrowser;
import de.bankdesk.bank.amazon.AmazonPage;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Amazon ohne Netz für Entwicklung, Tests und Demo: liefert erfundene Seiten, ist immer „angemeldet“.
 * UNGEPRÜFT: Aufbau wird nach der Strukturprobe dem echten angeglichen.
 */
@Component
@Profile("!fints")
public class MockAmazonBrowser implements AmazonBrowser {

    @Override
    public AmazonPage open(URI url) {
        return new AmazonPage(url, "Mock-Amazon", "Mock-Amazon: " + url.getPath(), "");
    }

    @Override
    public AmazonPage requestLogin(URI target) {
        return open(target);
    }
}
