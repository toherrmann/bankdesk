package de.bankdesk.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * Ein Bank-Zugang (FinTS oder PSD2). In der Datenbank stehen nur nicht geheime Daten. Die PIN liegt, wenn
 * überhaupt, im Schlüsselbund des Systems ({@code service.PinStore}); die TAN wird nie gespeichert. Bei PSD2
 * liegt der private Schlüssel im Schlüsselbund ({@code service.Psd2KeyStore}); die Session-ID ist ohne ihn nicht
 * nutzbar und erscheint trotzdem nie im Log ({@link ToString.Exclude}).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class BankAccess {

    @Id
    @GeneratedValue
    private Long id;

    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AccessType accessType = AccessType.FINTS;

    private String bankCode;
    private String userId;
    private String fintsUrl;

    /** Zuletzt verwendetes TAN-Verfahren (Code der Bank, z. B. "942"); wird ohne Rückfrage wieder genommen. */
    private String tanMethod;

    // ---- PSD2 (Enable Banking) ----

    /** Application-ID bei Enable Banking; zugleich Name des Schlüssels im Schlüsselbund. */
    private String psd2ApplicationId;
    /** Name der Bank (ASPSP) bei Enable Banking, z. B. "ING". */
    private String psd2AspspName;
    /** Land der Bank (ASPSP), z. B. "DE". */
    @Column(length = 2)
    private String psd2AspspCountry;
    /** Kontoart für die Freigabe ({@code psu_type}); bei PSD2-Zugängen vor V20 {@code BUSINESS}. */
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Psd2PsuType psd2PsuType;
    /** In der Application eingetragene Redirect-URL, an die die Bank nach der Freigabe zurückleitet. */
    @Column(length = 500)
    private String psd2RedirectUrl;
    /** Session der letzten Freigabe; {@code null} = noch keine oder verworfen. */
    @ToString.Exclude
    private String psd2SessionId;
    /** Ende der Gültigkeit der Freigabe. */
    private LocalDateTime psd2ValidUntil;

    public boolean isPsd2() {
        return accessType == AccessType.PSD2;
    }

    public boolean isAmazon() {
        return accessType == AccessType.AMAZON;
    }

    /** FinTS/HBCI: nur hier gibt es PIN, Passport, Überweisungen, Daueraufträge und Kontoauszüge. */
    public boolean isFints() {
        return accessType == null || accessType == AccessType.FINTS;
    }

    /** BLZ für die Anzeige, z. B. "100 000 00". */
    public String getFormattedBankCode() {
        return formatBankCode(bankCode);
    }

    /** BLZ in der üblichen Schreibweise "100 500 00"; anderer Text bleibt unverändert, {@code null} wird "". */
    public static String formatBankCode(String bankCode) {
        if (bankCode == null || bankCode.length() != 8) {
            return bankCode == null ? "" : bankCode;
        }
        return bankCode.substring(0, 3) + " " + bankCode.substring(3, 6) + " " + bankCode.substring(6);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof BankAccess other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return BankAccess.class.hashCode();
    }
}
