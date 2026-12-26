package de.bankdesk.service;

import de.bankdesk.AppHome;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.Properties;

/** Angaben und Adressen für den Dialog „Über BankDesk“. Nur lokale Werte, kein Netzzugriff. */
@Service
public class AboutService {

    public static final String WEBSITE = "https://toherrmann.github.io/bankdesk/";
    public static final String REPOSITORY = "https://github.com/toherrmann/bankdesk";
    public static final String ISSUES = REPOSITORY + "/issues";
    public static final String LICENSES = REPOSITORY + "/blob/master/THIRD-PARTY-NOTICES.md";
    public static final String SECURITY = REPOSITORY + "/blob/master/SECURITY.md";
    /** Unterstützung per PayPal; der QR-Code {@code /images/paypal-qr.png} enthält genau diese Adresse (erzeugt mit {@code ./gradlew appIcons}, geprüft in {@code PaypalQrTest}). */
    public static final String PAYPAL = "https://www.paypal.me/TorstenBankDesk";

    private final Environment environment;

    public AboutService(Environment environment) {
        this.environment = environment;
    }

    public AboutInfo info() {
        return of(environment.getProperty("bankdesk.version", "Entwicklung"),
                environment.matchesProfiles("fints"), System.getProperties());
    }

    static AboutInfo of(String version, boolean production, Properties system) {
        String java = system.getProperty("java.runtime.version", system.getProperty("java.version", "?"))
                + " (" + system.getProperty("java.vendor", "?") + ")";
        String javaFx = system.getProperty("javafx.runtime.version", "?");
        String os = system.getProperty("os.name", "?") + " " + system.getProperty("os.version", "")
                + " (" + system.getProperty("os.arch", "?") + ")";
        return new AboutInfo(version, production, java, javaFx, os.replace("  ", " "), AppHome.home());
    }
}
