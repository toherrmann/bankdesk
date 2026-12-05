package de.bankdesk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Kontenplan (z. B. SKR03, SKR04 oder ein eigener Plan) mit seinen Sachkonten ({@link LedgerAccount}).
 * Ein Bankkonto kann einem Kontenplan zugeordnet werden ({@link Account#getChartOfAccounts()}).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class ChartOfAccounts {

    @Id
    @GeneratedValue
    private Long id;

    /** Name des Plans, eindeutig. */
    @Column(nullable = false, unique = true)
    private String name;

    public ChartOfAccounts(String name) {
        this.name = name;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ChartOfAccounts other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return ChartOfAccounts.class.hashCode();
    }
}
