package de.bankdesk.service;

import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleDirection;

import java.util.List;

/**
 * Lesemodell einer Sachkonten-Regel für die Oberfläche. Ohne Bankkonto ({@code accountId == null}) gilt sie für
 * alle Konten; {@code accountLabel} ist dann {@code null}. Mit {@code purposePattern} ist {@code purpose} die
 * Ersetzung für Suchen und Ersetzen im Verwendungszweck.
 */
public record LedgerRuleView(long id, int position, String name, Long accountId, String accountLabel,
                             List<RuleCondition> conditions, RuleDirection direction,
                             String ledgerAccountNumber, boolean enabled, String purpose,
                             String purposePattern) {

    /** Ohne Suchen und Ersetzen ({@code purpose} ersetzt den ganzen Zweck). */
    public LedgerRuleView(long id, int position, String name, Long accountId, String accountLabel,
                          List<RuleCondition> conditions, RuleDirection direction, String ledgerAccountNumber,
                          boolean enabled, String purpose) {
        this(id, position, name, accountId, accountLabel, conditions, direction, ledgerAccountNumber, enabled, purpose,
                null);
    }

    /** Formular-Daten dieser Regel (zum Bearbeiten). */
    public LedgerRuleForm toForm() {
        return new LedgerRuleForm(name, accountId, conditions, direction, ledgerAccountNumber, enabled, purpose,
                purposePattern);
    }
}
