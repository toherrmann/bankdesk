package de.bankdesk.bank;

import java.util.List;

/**
 * Ergebnis der Empfängerprüfung (Verification of Payee) vor einer Überweisung. Wird dem Benutzer
 * vorgelegt, wenn der eingegebene Name nicht genau zum Konto passt.
 *
 * @param text Hinweistext der Bank (kann leer sein)
 */
public record PayeeCheck(String text, List<Item> items) {

    public PayeeCheck {
        items = List.copyOf(items);
    }

    public enum Status {
        MATCH("Name stimmt überein"),
        CLOSE_MATCH("Name stimmt nur ungefähr überein"),
        NO_MATCH("Name stimmt nicht überein"),
        NOT_APPLICABLE("Prüfung nicht möglich"),
        PENDING("Prüfung noch nicht abgeschlossen");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * @param enteredName vom Benutzer eingegebener Name
     * @param nameAtBank  Name laut Empfängerbank, falls geliefert (bei {@code CLOSE_MATCH})
     */
    public record Item(Status status, String enteredName, String nameAtBank, String iban, String text) {
    }
}
