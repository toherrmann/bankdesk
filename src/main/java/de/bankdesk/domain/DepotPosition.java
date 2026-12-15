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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Eine Wertpapierposition eines Depots zu einem Stichtag (Tag des Abrufs). Je Konto und Stichtag gibt es einen
 * vollständigen Bestand; ein erneuter Abruf am selben Tag ersetzt ihn.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class DepotPosition {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    private LocalDate snapshotDate;
    private String isin;
    private String wkn;
    private String name;
    /** Bestand: Stückzahl oder Nominalbetrag, siehe {@link #quantityUnit}. */
    private BigDecimal quantity;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private QuantityUnit quantityUnit;
    /** Kurs: Betrag je Stück, bei {@link #pricePercent} Prozent vom Nominal. */
    private BigDecimal price;
    private boolean pricePercent;
    private String priceCurrency;
    private LocalDateTime priceTime;
    /** Kurswert der Position laut Bank. */
    private BigDecimal marketValue;
    private String valueCurrency;
    /** Einstandspreis je Stück, falls die Bank ihn liefert. */
    private BigDecimal costPrice;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof DepotPosition other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return DepotPosition.class.hashCode();
    }
}
