package de.bankdesk.service.datev;

import de.bankdesk.service.BookingFilter;

import java.nio.file.Path;
import java.time.LocalDate;

/**
 * Eingaben des DATEV-Exports.
 *
 * @param filter            Umsatzfilter des Bereichs „Umsätze“; {@link BookingFilter#NONE} = keiner. Er gilt
 *                          zusätzlich zum Zeitraum.
 * @param consultantNumber  Beraternummer
 * @param clientNumber      Mandantennummer
 * @param bankLedgerAccount Sachkonto des Bankkontos (Gegenkonto)
 * @param file              Exportdatei
 */
public record DatevExportForm(long accountId, LocalDate from, LocalDate to, BookingFilter filter,
                              String consultantNumber, String clientNumber, String bankLedgerAccount, Path file) {

    public DatevExportForm {
        filter = filter == null ? BookingFilter.NONE : filter;
        consultantNumber = strip(consultantNumber);
        clientNumber = strip(clientNumber);
        bankLedgerAccount = strip(bankLedgerAccount);
    }

    private static String strip(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
