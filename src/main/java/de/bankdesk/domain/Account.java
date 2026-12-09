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
import java.time.LocalDateTime;

/** Ein Konto eines Bank-Zugangs. Wird beim Abruf über die IBAN wiedererkannt. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class Account {

    @Id
    @GeneratedValue
    private Long id;

    /** Löschen des Zugangs entfernt die Konten (ON DELETE CASCADE in der Datenbank). */
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private BankAccess bankAccess;

    private String iban;
    private String bic;
    /** Bezeichnung des Kontos laut Bank (z. B. "Girokonto"). */
    private String name;
    /** Kontoart bzw. Produktbezeichnung laut Bank. */
    private String accountType;
    private String currency;
    /** Name des Kontoinhabers laut Bank (Auftraggeber bei Überweisungen). */
    private String ownerName;

    private BigDecimal balance;
    /** Zeitpunkt, zu dem die Bank den Saldo gemeldet hat. */
    private LocalDateTime balanceTimestamp;
    /** Zeitpunkt des letzten erfolgreichen Umsatzabrufs. */
    private LocalDateTime bookingsFetchedAt;
    /**
     * Die Umsätze wurden einmal so weit zurück abgerufen, wie die Bank sie liefert. Danach reicht
     * jeder Abruf nur noch bis zum letzten bekannten Buchungstag zurück.
     */
    private boolean bookingHistoryComplete;

    /**
     * Für das Konto freigeschaltete Geschäftsvorfälle laut Bank (Segmentcodes aus den UPD, kommagetrennt, z. B.
     * {@code HKCCS,HKIPZ,HKKAZ,HKSAL}); bei jedem Abruf aktualisiert. {@code null} = unbekannt (Bank liefert keine
     * Liste oder noch kein Abruf seit dem Update).
     */
    @Column(length = 1000)
    private String allowedJobs;

    /**
     * Kontenplan, aus dem die Bezeichnungen der Sachkonten an den Umsätzen kommen; optional.
     * Löschen des Plans setzt den Bezug zurück (ON DELETE SET NULL in der Datenbank).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @ToString.Exclude
    private ChartOfAccounts chartOfAccounts;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Account other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return Account.class.hashCode();
    }
}
