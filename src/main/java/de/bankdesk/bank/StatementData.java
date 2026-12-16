package de.bankdesk.bank;

import java.time.LocalDate;

/**
 * Ein elektronischer Kontoauszug, wie die Bank ihn liefert. Alle Angaben außer {@code pdf} sind optional, weil die
 * Banken sie je Segmentversion unterschiedlich füllen.
 *
 * @param year        Jahr des Auszugs, {@code null} = unbekannt
 * @param number      Auszugsnummer im Jahr, {@code null} = unbekannt
 * @param startDate   erster Tag des Zeitraums
 * @param endDate     letzter Tag des Zeitraums
 * @param createdDate Erstellungsdatum laut Bank
 * @param fileName    Dateiname laut Bank (nur zur Information, BankDesk vergibt einen eigenen)
 * @param pdf         Inhalt der PDF-Datei
 * @param receipt     Empfangsquittung, die die Bank zurückhaben will, sonst {@code null}
 */
public record StatementData(Integer year, Integer number, LocalDate startDate, LocalDate endDate,
                            LocalDate createdDate, String fileName, byte[] pdf, byte[] receipt) {
}
