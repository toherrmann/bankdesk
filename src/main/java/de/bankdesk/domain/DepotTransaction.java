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

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Ein Wertpapierumsatz eines Depots (Kauf, Verkauf, Ein- oder Auslieferung). Zugänge haben eine positive, Abgänge
 * eine negative Stückzahl. Wird über {@link #fingerprint} nur einmal gespeichert.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class DepotTransaction {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    private LocalDate tradeDate;
    private LocalDate valueDate;
    private String isin;
    private String wkn;
    private String name;
    private BigDecimal quantity;
    /** Abrechnungsbetrag laut Bank, falls geliefert. */
    private BigDecimal amount;
    private String currency;
    private String counterparty;
    @Column(length = 2000)
    private String details;
    private String reference;
    private boolean cancelled;
    private String fingerprint;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof DepotTransaction other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return DepotTransaction.class.hashCode();
    }
}
