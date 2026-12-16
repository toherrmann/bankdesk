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

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Ein archivierter elektronischer Kontoauszug. Die PDF-Datei liegt im Archivordner ({@code filePath} relativ dazu),
 * die Prüfsumme verhindert Duplikate je Konto. {@code receipt} ist die Empfangsquittung, die beim nächsten Abruf an
 * die Bank geht ({@code null} = keine nötig oder schon gesendet).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@ToString
public class AccountStatement {

    @Id
    @GeneratedValue
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @ToString.Exclude
    private Account account;

    private Integer statementYear;
    private Integer statementNumber;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDate createdDate;
    /** Dateiname laut Bank, nur zur Information. */
    private String bankFileName;
    /** Pfad relativ zum Archivordner, mit {@code /} getrennt. */
    private String filePath;
    private String sha256;
    private long size;
    private LocalDateTime fetchedAt;
    @ToString.Exclude
    private byte[] receipt;

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof AccountStatement other && id != null && id.equals(other.getId()));
    }

    @Override
    public int hashCode() {
        return AccountStatement.class.hashCode();
    }
}
