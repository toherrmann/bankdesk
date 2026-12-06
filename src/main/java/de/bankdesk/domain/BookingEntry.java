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

/** Ein gebuchter Umsatz. Negative Beträge sind Ausgänge. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class BookingEntry {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    private LocalDate bookingDate;
    private LocalDate valueDate;
    private BigDecimal amount;
    private String currency;
    private String counterparty;
    private String counterpartyIban;
    @Column(length = 2000)
    private String purpose;
    private String category;
    /** Buchungsreferenz der Bank, falls geliefert (nur informativ, nicht zur Duplikaterkennung). */
    private String bankReference;
    /** Merkmal zur Duplikaterkennung, eindeutig je Konto (siehe {@code BookingFingerprint}). */
    private String fingerprint;
    /** Zugeordnetes Sachkonto (Nummer aus dem Kontenplan, ohne Fremdschlüssel); nicht Teil des Fingerprints. */
    @Column(length = 10)
    private String ledgerAccountNumber;
    /** Herkunft: Bankabruf oder CSV-Import. */
    @Enumerated(EnumType.STRING)
    @Column(length = 10, nullable = false)
    private BookingSource source = BookingSource.BANK;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof BookingEntry other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return BookingEntry.class.hashCode();
    }
}
