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
    /**
     * E-Mail-Adresse der Gegenpartei, falls die Bank sie liefert (PSD2, z. B. PayPal); {@code null} sonst. Nicht Teil
     * des Fingerprints, wird bei erneutem Abruf nachgetragen.
     */
    @Column(length = 320)
    private String counterpartyEmail;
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
    /** Kontostand nach dieser Buchung laut Bank; {@code null} = nicht geliefert. Nicht Teil des Fingerprints. */
    private BigDecimal balanceAfter;
    /**
     * Originalzeilen des Verwendungszwecks (MT940, mit Zeilenumbruch verbunden), sonst {@code null}. Der
     * Import-Filter setzt daraus den Text ohne zerrissene Wörter zusammen; nicht Teil des Fingerprints.
     */
    @Column(length = 2000)
    private String purposeLines;
    /**
     * Aufbereiteter Verwendungszweck ohne SEPA-Kürzel (Import-Filter „Verwendungszweck aufbereiten“); {@code null},
     * solange der Filter nicht gelaufen ist. Das Original {@link #purpose} bleibt für den Fingerprint unverändert.
     */
    @Column(length = 2000)
    private String displayPurpose;
    /**
     * {@link #displayPurpose} wurde von Hand bearbeitet (Detaildialog); der Import-Filter „Verwendungszweck
     * aufbereiten“ lässt ihn und die SEPA-Angaben dann unverändert.
     */
    @Column(nullable = false)
    private boolean purposeEdited;
    /** Ende-zu-Ende-Referenz ({@code EREF+}). */
    @Column(length = 140)
    private String endToEndRef;
    /** Kundenreferenz ({@code KREF+}). */
    @Column(length = 140)
    private String customerRef;
    /** Mandatsreferenz ({@code MREF+}). */
    @Column(length = 140)
    private String mandateRef;
    /** Gläubiger-ID ({@code CRED+}). */
    @Column(length = 140)
    private String creditorId;
    /** Abweichender Auftraggeber ({@code ABWA+}). */
    @Column(length = 140)
    private String ultimateDebtor;
    /** Abweichender Empfänger ({@code ABWE+}). */
    @Column(length = 140)
    private String ultimateCreditor;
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
