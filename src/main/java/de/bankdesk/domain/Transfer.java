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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Protokoll eines Überweisungsauftrags. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class Transfer {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    private String recipientName;
    private String recipientIban;
    private String recipientBic;
    private BigDecimal amount;
    private String currency;
    private String purpose;
    /** Ausführungstermin bei Terminüberweisungen, sonst {@code null}. */
    private LocalDate executionDate;
    /** Echtzeitüberweisung (SEPA Instant, sofort und nicht rückholbar). */
    private boolean instant;

    /** Art des Auftrags: Überweisung oder Dauerauftrag/Terminüberweisung anlegen, ändern, löschen. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private TransferKind kind = TransferKind.UEBERWEISUNG;
    /** Turnus eines Dauerauftrags als Text, z. B. „monatlich am 1.“; sonst {@code null}. */
    private String schedule;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private TransferStatus status;

    private LocalDateTime createdAt;
    private LocalDateTime executedAt;
    @Column(length = 2000)
    private String bankMessage;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Transfer other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return Transfer.class.hashCode();
    }
}
