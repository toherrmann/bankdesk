package de.bankdesk.domain;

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
import java.time.LocalDateTime;

/**
 * Saldo-Historie: Kontostand eines Kontos an einem Tag, aus einem Saldoabruf oder als Tagesendstand aus den
 * gelieferten Umsätzen. Je Konto und Tag eine Zeile; ein späterer Saldoabruf am selben Tag ersetzt den Wert.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class AccountBalance {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    private LocalDate balanceDate;
    private BigDecimal amount;
    private String currency;
    private LocalDateTime fetchedAt;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof AccountBalance other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return AccountBalance.class.hashCode();
    }
}
