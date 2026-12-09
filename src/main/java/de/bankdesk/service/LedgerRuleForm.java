package de.bankdesk.service;

import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;

/** Eingaben für eine Sachkonten-Regel; {@code accountId == null} = für alle Konten. Geprüft in {@link LedgerRuleService}. */
public record LedgerRuleForm(String name, Long accountId, RuleField field, RuleOperator operator, String pattern,
                             RuleDirection direction, String ledgerAccountNumber, boolean enabled) {
}
