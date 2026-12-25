package de.bankdesk.domain;

import java.util.Optional;

/** Kontoart eines PSD2-Zugangs, wie sie Enable Banking bei der Freigabe verlangt ({@code psu_type}). */
public enum Psd2PsuType {

    /** Privatkonto (z. B. PayPal-Privatkonto). */
    PERSONAL("personal", "Privat"),

    /** Geschäftskonto (z. B. ING-Geschäftskonto). */
    BUSINESS("business", "Geschäftlich");

    private final String apiValue;
    private final String label;

    Psd2PsuType(String apiValue, String label) {
        this.apiValue = apiValue;
        this.label = label;
    }

    /** Wert für die API von Enable Banking. */
    public String apiValue() {
        return apiValue;
    }

    /** Anzeige im Dialog. */
    public String label() {
        return label;
    }

    /** Kontoart zum API-Wert; unbekannte Werte ergeben ein leeres {@code Optional}. */
    public static Optional<Psd2PsuType> fromApiValue(String value) {
        for (Psd2PsuType type : values()) {
            if (type.apiValue.equalsIgnoreCase(value)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return label;
    }
}
