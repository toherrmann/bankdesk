package de.bankdesk.service;

import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;

import java.util.List;

/**
 * Eingaben für eine Regel; {@code accountId == null} = für alle Konten. Alle Bedingungen müssen passen. Die Regel
 * setzt das Sachkonto und/oder den Verwendungszweck ({@code purpose}, leer = unverändert). Mit {@code purposePattern}
 * (regulärer Ausdruck) ist {@code purpose} die Ersetzung für Suchen und Ersetzen. Geprüft in
 * {@link LedgerRuleService}.
 */
public record LedgerRuleForm(String name, Long accountId, List<RuleCondition> conditions, RuleDirection direction,
                             String ledgerAccountNumber, boolean enabled, String purpose, String purposePattern) {

    public LedgerRuleForm {
        conditions = conditions == null ? List.of() : List.copyOf(conditions);
    }

    /** Ohne Suchen und Ersetzen ({@code purpose} ersetzt den ganzen Zweck). */
    public LedgerRuleForm(String name, Long accountId, List<RuleCondition> conditions, RuleDirection direction,
                          String ledgerAccountNumber, boolean enabled, String purpose) {
        this(name, accountId, conditions, direction, ledgerAccountNumber, enabled, purpose, null);
    }

    /** Ohne Verwendungszweck (Regel setzt nur das Sachkonto). */
    public LedgerRuleForm(String name, Long accountId, List<RuleCondition> conditions, RuleDirection direction,
                          String ledgerAccountNumber, boolean enabled) {
        this(name, accountId, conditions, direction, ledgerAccountNumber, enabled, null);
    }

    /** Mit genau einer Bedingung. */
    public LedgerRuleForm(String name, Long accountId, RuleField field, RuleOperator operator, String pattern,
                          RuleDirection direction, String ledgerAccountNumber, boolean enabled) {
        this(name, accountId, List.of(new RuleCondition(field, operator, pattern)), direction, ledgerAccountNumber,
                enabled);
    }

    /**
     * Vorschlag für eine neue Regel aus einem Umsatz („Regel aus Umsatz erstellen“): gilt für das Bankkonto des Umsatzes,
     * Vergleich „enthält“ auf die E-Mail-Adresse der Gegenpartei, wenn die Bank eine liefert (PayPal: eindeutiger als der
     * Name, der auch in fremder Schrift kommen kann), sonst auf die Gegenpartei; ohne Gegenpartei auf den (aufbereiteten)
     * Verwendungszweck, ohne beides auf die IBAN der Gegenpartei. Ein schon zugeordnetes Sachkonto wird übernommen. Der Benutzer passt den Vorschlag
     * im Dialog an, bevor gespeichert wird.
     */
    public static LedgerRuleForm fromBooking(BookingRow booking, long accountId) {
        RuleField field = RuleField.COUNTERPARTY;
        String pattern = text(booking.counterparty());
        if (!text(booking.counterpartyEmail()).isEmpty()) {
            field = RuleField.COUNTERPARTY_EMAIL;
            pattern = text(booking.counterpartyEmail());
        } else if (pattern.isEmpty() && !text(booking.displayPurpose()).isEmpty()) {
            field = RuleField.PURPOSE;
            pattern = text(booking.displayPurpose());
        } else if (pattern.isEmpty() && !text(booking.counterpartyIban()).isEmpty()) {
            field = RuleField.COUNTERPARTY_IBAN;
            pattern = text(booking.counterpartyIban());
        }
        return new LedgerRuleForm(null, accountId, field, RuleOperator.CONTAINS, pattern, RuleDirection.ANY,
                booking.ledgerAccountNumber(), true);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }
}
