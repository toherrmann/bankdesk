package de.bankdesk;

import javafx.application.Application;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Einstiegspunkt. Spring Boot wird nicht direkt gestartet, sondern aus
 * {@link FxApplication#init()} heraus, damit JavaFX den Haupt-Thread besitzt.
 */
@SpringBootApplication
public class BankDeskApplication {

    public static void main(String[] args) {
        // Vor allem anderen: Spring und Logback lösen ${bankdesk.home} auf (Datenbank, Logs, Passports).
        AppHome.initialize();
        Application.launch(FxApplication.class, args);
    }
}
