package de.bankdesk.ui;

/**
 * Startet BankDesk neu und zeigt dabei ein Wartefenster; ohne Starter (Entwicklung) beendet es BankDesk nur
 * ({@code AppRestart.available()}). Die Bean stellt {@code FxApplication} bereit; im FX-Thread aufrufen.
 */
@FunctionalInterface
public interface Restarter {

    void restart();
}
