package de.bankdesk.service;

import de.bankdesk.domain.AccountStatement;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Ein archivierter Kontoauszug für die Oberfläche.
 *
 * @param receiptPending Quittung noch nicht an die Bank gesendet
 */
public record StatementRow(long id, Integer year, Integer number, LocalDate startDate, LocalDate endDate,
                           LocalDate createdDate, LocalDateTime fetchedAt, long size, String filePath,
                           boolean receiptPending) {

    static StatementRow of(AccountStatement statement) {
        return new StatementRow(statement.getId(), statement.getStatementYear(), statement.getStatementNumber(),
                statement.getStartDate(), statement.getEndDate(), statement.getCreatedDate(),
                statement.getFetchedAt(), statement.getSize(), statement.getFilePath(),
                statement.getReceipt() != null);
    }

    /** „3/2026“, sonst leer. */
    public String label() {
        return year != null && number != null ? number + "/" + year : "";
    }
}
