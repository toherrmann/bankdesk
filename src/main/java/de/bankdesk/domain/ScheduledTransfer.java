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

/**
 * Eine bei der Bank vorgemerkte Terminüberweisung, wie zuletzt abgerufen ({@code Account.ordersFetchedAt}). Jeder
 * Abruf ersetzt den Bestand; Löschen in BankDesk entfernt sie bis zum nächsten Abruf.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class ScheduledTransfer {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    /** Auftragsnummer der Bank. */
    private String orderId;
    private String recipientName;
    private String recipientIban;
    private String recipientBic;
    private BigDecimal amount;
    private String currency;
    private String purpose;
    private LocalDate executionDate;
    private boolean canDelete;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ScheduledTransfer other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return ScheduledTransfer.class.hashCode();
    }
}
