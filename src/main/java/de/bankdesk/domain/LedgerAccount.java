package de.bankdesk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/** Sachkonto eines Kontenplans, dem Umsätze zugeordnet werden. Die Nummer ist je Kontenplan eindeutig. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class LedgerAccount {

    @Id
    @GeneratedValue
    private Long id;

    /** Löschen des Kontenplans entfernt seine Sachkonten (ON DELETE CASCADE in der Datenbank). */
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private ChartOfAccounts chartOfAccounts;

    /** Kontonummer, nur Ziffern (meist vierstellig), eindeutig je Kontenplan. */
    @Column(nullable = false, length = 10)
    private String number;

    @Column(nullable = false)
    private String name;

    public LedgerAccount(ChartOfAccounts chartOfAccounts, String number, String name) {
        this.chartOfAccounts = chartOfAccounts;
        this.number = number;
        this.name = name;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof LedgerAccount other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return LedgerAccount.class.hashCode();
    }
}
