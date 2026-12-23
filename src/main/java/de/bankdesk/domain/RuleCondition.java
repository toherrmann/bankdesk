package de.bankdesk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/**
 * Eine Bedingung einer Sachkonten-Regel: Passt das {@link #field} eines Umsatzes laut {@link #operator} zum
 * {@link #pattern}? Eine Regel passt, wenn alle ihre Bedingungen passen.
 */
@Embeddable
public record RuleCondition(
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) RuleField field,
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) RuleOperator operator,
        @Column(nullable = false, length = 500) String pattern) {
}
