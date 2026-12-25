package de.bankdesk.service.filter;

import de.bankdesk.domain.Ibans;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;

import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Vorbereitete Bedingung einer Sachkonten-Regel. Vergleiche ignorieren Groß- und Kleinschreibung; Leerraum
 * (auch Zeilenumbrüche aus mehrzeiligen Verwendungszwecken) zählt als ein Leerzeichen. Bei der IBAN zählt
 * Leerraum gar nicht.
 */
public final class RuleMatcher {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final RuleField field;
    private final RuleOperator operator;
    private final RuleDirection direction;
    private final String text;
    private final Pattern regex;

    /** @throws PatternSyntaxException wenn {@code operator} {@link RuleOperator#REGEX} ist und das Muster ungültig */
    public RuleMatcher(RuleField field, RuleOperator operator, String pattern, RuleDirection direction) {
        this.field = field;
        this.operator = operator;
        this.direction = direction == null ? RuleDirection.ANY : direction;
        if (operator == RuleOperator.REGEX) {
            this.regex = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            this.text = null;
        } else {
            this.regex = null;
            this.text = normalize(pattern);
        }
    }

    /**
     * Passt der Umsatz zur Bedingung und zur Richtung? Beim Verwendungszweck zählt das Original oder der
     * aufbereitete Text (ohne SEPA-Kürzel, Wörter über Zeilengrenzen zusammengesetzt).
     */
    public boolean matches(FilterableBooking booking) {
        if (!direction.matches(booking.amount())) {
            return false;
        }
        return switch (field) {
            case COUNTERPARTY -> matches(booking.counterparty());
            case COUNTERPARTY_IBAN -> matches(booking.counterpartyIban());
            case COUNTERPARTY_EMAIL -> matches(booking.counterpartyEmail());
            case PURPOSE -> matches(booking.purpose()) || matches(booking.displayPurpose());
            case ANY_TEXT -> matches(join(booking.counterparty(), booking.purpose()))
                    || matches(join(booking.counterparty(), booking.displayPurpose()));
        };
    }

    private boolean matches(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        if (regex != null) {
            return regex.matcher(field == RuleField.COUNTERPARTY_IBAN ? Ibans.normalize(value) : value).find();
        }
        String normalized = normalize(value);
        return switch (operator) {
            case CONTAINS -> normalized.contains(text);
            case STARTS_WITH -> normalized.startsWith(text);
            case EQUALS -> normalized.equals(text);
            case REGEX -> throw new IllegalStateException("unreachable");
        };
    }

    private String normalize(String value) {
        if (field == RuleField.COUNTERPARTY_IBAN) {
            return Ibans.normalize(value);
        }
        return WHITESPACE.matcher(value.strip()).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    private static String join(String first, String second) {
        if (first == null || first.isBlank()) {
            return second;
        }
        return second == null || second.isBlank() ? first : first + "\n" + second;
    }
}
