package de.bankdesk.service.datev;

import java.nio.file.Path;
import java.time.LocalDate;

/**
 * Vorbelegung des Export-Dialogs: zuletzt am Konto verwendete Werte, Zeitraum aus dem Umsatzfilter (sonst Vormonat),
 * Datei {@value DatevExportService#FILE_NAME} im zuletzt verwendeten Ordner (sonst im Benutzerverzeichnis).
 *
 * @param accountName       Konto für die Anzeige
 * @param chartId           Kontenplan des Kontos, {@code null} = keiner
 */
public record DatevExportDefaults(String accountName, Long chartId, String consultantNumber, String clientNumber,
                                  String bankLedgerAccount, LocalDate from, LocalDate to, Path file) {
}
