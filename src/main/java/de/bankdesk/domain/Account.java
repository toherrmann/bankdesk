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

/**
 * Ein Konto eines Bank-Zugangs. Wird beim Abruf über die IBAN wiedererkannt, Konten ohne IBAN (Kreditkarten) über
 * die Kontonummer der Bank ({@link #identifier()}).
 */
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

    /** {@code null} bei Konten ohne IBAN (Kreditkarten). */
    private String iban;
    /**
     * Kontonummer laut Bank, nur bei Konten ohne IBAN; bei Kreditkarten die volle Kartennummer, bei PSD2-Konten ohne
     * IBAN (PayPal) die Kennung der Bank (unverschlüsselt in der Datenbank, in Logs nur gekürzt, deshalb nicht in
     * {@code toString}).
     */
    @ToString.Exclude
    @Column(length = 200)
    private String accountNumber;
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
    /** Zeitpunkt des letzten Abrufs von Daueraufträgen und Terminüberweisungen; {@code null} = nie abgerufen. */
    private LocalDateTime ordersFetchedAt;
    /** Zeitpunkt des letzten Abrufs elektronischer Kontoauszüge; {@code null} = nie abgerufen. */
    private LocalDateTime statementsFetchedAt;
    /** Sachkonto des Bankkontos im Kontenplan (z. B. 1800), Gegenkonto im DATEV-Export; {@code null} = keins. */
    private String ledgerAccountNumber;
    /** Zuletzt im DATEV-Export verwendete Beraternummer, Mandantennummer und Exportordner. */
    private String datevConsultantNumber;
    private String datevClientNumber;
    private String datevExportDir;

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

    /** Kennung des Kontos bei der Bank: IBAN, sonst Kontonummer; nie {@code null}. */
    public String identifier() {
        return identifier(iban, accountNumber);
    }

    /** IBAN, wenn vorhanden, sonst Kontonummer; nie {@code null}. */
    public static String identifier(String iban, String accountNumber) {
        if (iban != null && !iban.isBlank()) {
            return iban;
        }
        return accountNumber == null ? "" : accountNumber.strip();
    }

    /** Depot laut UPD (Bestandsabruf erlaubt, Umsatzabruf nicht, siehe {@link de.bankdesk.bank.BankJobs#isDepot}). */
    public boolean isDepot() {
        return allowedJobs != null && de.bankdesk.bank.BankJobs.isDepot(java.util.Arrays.asList(allowedJobs.split(",")));
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Account other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return Account.class.hashCode();
    }
}
