package de.bankdesk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Regel für die Sachkonten-Zuordnung: Passt das {@link #field} eines Umsatzes zum {@link #pattern}, bekommt er
 * das Sachkonto {@link #ledgerAccountNumber}. Ohne {@link #account} gilt die Regel für alle Bankkonten.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class LedgerRule {

    @Id
    @GeneratedValue
    private Long id;

    /** Reihenfolge; bei mehreren passenden Regeln gewinnt die erste (kontobezogene vor allgemeinen). */
    @Column(nullable = false)
    private int position;

    /** Optionale Bezeichnung für die Oberfläche. */
    private String name;

    /** Nur für dieses Bankkonto; {@code null} = alle Konten. Löschen des Kontos entfernt die Regel (ON DELETE CASCADE). */
    @ManyToOne(fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RuleField field;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RuleOperator operator;

    @Column(nullable = false, length = 500)
    private String pattern;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RuleDirection direction = RuleDirection.ANY;

    @Column(nullable = false, length = 10)
    private String ledgerAccountNumber;

    @Column(nullable = false)
    private boolean enabled = true;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof LedgerRule other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return LedgerRule.class.hashCode();
    }
}
