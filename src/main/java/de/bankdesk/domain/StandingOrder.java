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

/**
 * Ein Dauerauftrag eines Kontos, wie zuletzt von der Bank abgerufen ({@code Account.ordersFetchedAt}). Jeder Abruf
 * ersetzt den Bestand; Anlegen, Ändern und Löschen in BankDesk passen ihn bis zum nächsten Abruf an. Ändern und
 * Löschen schicken alle Felder an die Bank, deshalb werden sie vollständig gespeichert.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class StandingOrder {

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
    private LocalDate firstDate;
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private de.bankdesk.bank.Schedule.Unit timeUnit;
    /** Alle {@code turnus} Monate bzw. Wochen. */
    private int turnus;
    /** Monatlich Tag 1–30 oder 99 (Monatsletzter), wöchentlich 1 (Montag) bis 7. */
    private int executionDay;
    private LocalDate lastDate;
    private LocalDate nextDate;
    private boolean canChange;
    private boolean canDelete;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof StandingOrder other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return StandingOrder.class.hashCode();
    }
}
