package de.bankdesk.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.util.ArrayList;
import java.util.List;

/**
 * Regel des Import-Filters: Passen alle {@link #conditions} und die {@link #direction} zu einem Umsatz, bekommt er
 * das Sachkonto {@link #ledgerAccountNumber} und/oder den Verwendungszweck {@link #purpose} (mindestens eins ist
 * gesetzt). Ohne {@link #account} gilt die Regel für alle Bankkonten.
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

    /** Bedingungen in ihrer Reihenfolge (mindestens eine); alle müssen passen. */
    @ElementCollection
    @CollectionTable(name = "ledger_rule_condition", joinColumns = @JoinColumn(name = "rule_id"))
    @OrderColumn(name = "position")
    private List<RuleCondition> conditions = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RuleDirection direction = RuleDirection.ANY;

    /** Sachkonto; {@code null} = Regel setzt nur den Verwendungszweck. */
    @Column(length = 10)
    private String ledgerAccountNumber;

    /**
     * Neuer Verwendungszweck (wie von Hand geändert); {@code null} = Zweck unverändert. Mit {@link #purposePattern}
     * die Ersetzung (darf leer sein).
     */
    @Column(length = 2000)
    private String purpose;

    /**
     * Suchmuster (regulärer Ausdruck) für Suchen und Ersetzen im Verwendungszweck, wie bei sed nur die Treffer;
     * {@code null} = {@link #purpose} ersetzt den ganzen Zweck.
     */
    @Column(length = 500)
    private String purposePattern;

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
