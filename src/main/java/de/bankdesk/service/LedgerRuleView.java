package de.bankdesk.service;

import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;

/**
 * Lesemodell einer Sachkonten-Regel für die Oberfläche. Ohne Bankkonto ({@code accountId == null}) gilt sie für
 * alle Konten; {@code accountLabel} ist dann {@code null}.
 */
public record LedgerRuleView(long id, int position, String name, Long accountId, String accountLabel,
                             RuleField field, RuleOperator operator, String pattern, RuleDirection direction,
                             String ledgerAccountNumber, boolean enabled) {

    /** Formular-Daten dieser Regel (zum Bearbeiten). */
    public LedgerRuleForm toForm() {
        return new LedgerRuleForm(name, accountId, field, operator, pattern, direction, ledgerAccountNumber, enabled);
    }
}
