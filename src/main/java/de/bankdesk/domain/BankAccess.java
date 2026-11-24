package de.bankdesk.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Ein Bank-Zugang (FinTS). Gespeichert werden nur nicht geheime Daten.
 * PIN und TAN werden bewusst nie persistiert.
 */
@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BankAccess {

    @Id
    @GeneratedValue
    private Long id;

    private String name;
    private String bankCode;
    private String userId;
    private String pin;
    private String fintsUrl;
    private String hbciVersion;
    private String tanMethod;

    /** BLZ für die Anzeige, z. B. "100 000 00". */
    public String getFormattedBankCode() {
        if (bankCode == null || bankCode.length() != 8) {
            return bankCode == null ? "" : bankCode;
        }
        return bankCode.substring(0, 3) + " " + bankCode.substring(3, 6) + " " + bankCode.substring(6);
    }
}
