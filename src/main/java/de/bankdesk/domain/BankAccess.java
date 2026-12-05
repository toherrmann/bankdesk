package de.bankdesk.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Ein Bank-Zugang (FinTS). In der Datenbank stehen nur nicht geheime Daten. Die PIN liegt, wenn
 * überhaupt, im Schlüsselbund des Systems ({@code service.PinStore}); die TAN wird nie gespeichert.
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
    private String bankCode;
    private String userId;
    private String fintsUrl;

    /** Zuletzt verwendetes TAN-Verfahren (Code der Bank, z. B. "942"); wird ohne Rückfrage wieder genommen. */
    private String tanMethod;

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
