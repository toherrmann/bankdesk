package de.bankdesk.service;

import de.bankdesk.service.BookingCsvFormat.DateStyle;
import de.bankdesk.service.BookingCsvReader.CsvTable;
import de.bankdesk.service.BookingCsvReader.ParseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Testdaten sind erfunden; die Exporte sind nur dem Aufbau der Banken nachempfunden. */
class BookingCsvReaderTest {

    private static final String STANDARD = """
            Buchungstag;Valuta;Betrag;Währung;Empfänger/Auftraggeber;IBAN;Verwendungszweck;Kategorie;Sachkonto
            03.12.2026;04.12.2026;-950,00;EUR;"Hausverwaltung Schmidt";DE89370400440532013000;"Miete 12/2026";Wohnen;4210
            01.12.2026;01.12.2026;3.200,00;;"Arbeitgeber GmbH";;"Gehalt; Dezember";;
            """;

    private static CsvTable table(String text) {
        return BookingCsvReader.table("umsaetze.csv", text.getBytes(StandardCharsets.UTF_8));
    }

    private static ParseResult read(String text) {
        CsvTable table = table(text);
        return BookingCsvReader.parse(table, BookingCsvReader.detect(table), IBAN_GIRO, "EUR");
    }

    @Test
    void standardformatOhneZuordnung() {
        CsvTable table = table(STANDARD);
        BookingCsvFormat format = BookingCsvReader.detect(table);

        assertThat(format.delimiter()).isEqualTo(';');
        assertThat(format.headerLine()).isEqualTo(1);
        assertThat(format.dateStyle()).isEqualTo(DateStyle.DAY_MONTH_YEAR);
        assertThat(format.decimalSeparator()).isEqualTo(',');
        assertThat(format.columns()).hasSize(9);

        ParseResult result = BookingCsvReader.parse(table, format, IBAN_GIRO, "EUR");
        assertThat(result.errors()).isEmpty();
        assertThat(result.bookings()).containsExactly(
                new ImportedBooking(2, LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 4), new BigDecimal("-950.00"),
                        "EUR", "Hausverwaltung Schmidt", "DE89370400440532013000", "Miete 12/2026", "Wohnen", "4210"),
                new ImportedBooking(3, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1), new BigDecimal("3200.00"),
                        "EUR", "Arbeitgeber GmbH", null, "Gehalt; Dezember", null, null));
    }

    @Test
    void saldoSpalteWirdGelesen() {
        ParseResult result = read("""
                Buchungstag;Valuta;Empfänger/Auftraggeber;Verwendungszweck;Saldo;Betrag
                03.12.2026;03.12.2026;Supermarkt;Einkauf;1.234,56;-12,34
                02.12.2026;02.12.2026;Bäckerei;Brötchen;;-2,00
                """);

        assertThat(result.errors()).isEmpty();
        assertThat(result.bookings()).extracting(ImportedBooking::balanceAfter)
                .containsExactly(new BigDecimal("1234.56"), null);
    }

    @Test
    void ungueltigerSaldoIstEinFehler() {
        ParseResult result = read("""
                Buchungstag;Betrag;Saldo
                03.12.2026;-12,34;viel
                """);

        assertThat(result.errors()).containsExactly("Zeile 2: Der Saldo „viel“ ist ungültig.");
    }

    @Test
    void exportImStilDerCommerzbank() {
        ParseResult result = read("""
                Buchungstag;Wertstellung;Umsatzart;Buchungstext;Betrag;Währung;IBAN Kontoinhaber;Kategorie
                15.08.2026;15.08.2026;Lastschrift;Stadtwerke Musterstadt Abschlag August;-84,00;EUR;DE40123456780000123456;Wohnen
                01.08.2026;01.08.2026;Gutschrift;Arbeitgeber GmbH Gehalt;3200,5;EUR;DE40123456780000123456;Einkommen
                """);

        assertThat(result.errors()).isEmpty();
        assertThat(result.bookings()).extracting(ImportedBooking::purpose, ImportedBooking::amount, ImportedBooking::category)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Stadtwerke Musterstadt Abschlag August",
                                new BigDecimal("-84.00"), "Wohnen"),
                        org.assertj.core.groups.Tuple.tuple("Arbeitgeber GmbH Gehalt", new BigDecimal("3200.50"),
                                "Einkommen"));
    }

    @Test
    void exportImStilDerDeutschenBankMitVorspannSollHabenUndFusszeile() {
        CsvTable table = table("""
                Umsätze Girokonto;;;;;;;
                Zeitraum: 01.06.2026 - 31.08.2026;;;;;;;
                Kontostand vom 31.08.2026:;;;;;;;
                Buchungstag;Wert;Umsatzart;Begünstigter / Auftraggeber;Verwendungszweck;IBAN;Soll;Haben;Währung
                31.08.26;31.08.26;SEPA-Überweisung;Max Mustermann;Rückzahlung;DE02120300000000202051;;50,00;EUR
                30.08.26;30.08.26;Kartenzahlung;Supermarkt;Einkauf;;-1.234,56;;EUR
                Kontostand;31.08.26;;;;;;1.000,00;EUR
                """);
        BookingCsvFormat format = BookingCsvReader.detect(table);

        assertThat(format.headerLine()).isEqualTo(4);
        assertThat(format.dateStyle()).isEqualTo(DateStyle.DAY_MONTH_SHORT_YEAR);
        assertThat(format.columns()).containsEntry(BookingCsvField.DEBIT, 6).containsEntry(BookingCsvField.CREDIT, 7)
                .containsEntry(BookingCsvField.COUNTERPARTY, 3).containsEntry(BookingCsvField.VALUE_DATE, 1)
                .doesNotContainKey(BookingCsvField.AMOUNT);

        ParseResult result = BookingCsvReader.parse(table, format, IBAN_GIRO, "EUR");
        assertThat(result.errors()).isEmpty();
        assertThat(result.bookings()).extracting(ImportedBooking::bookingDate, ImportedBooking::amount,
                        ImportedBooking::counterpartyIban)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 8, 31), new BigDecimal("50.00"),
                                "DE02120300000000202051"),
                        org.assertj.core.groups.Tuple.tuple(LocalDate.of(2026, 8, 30), new BigDecimal("-1234.56"), null));
    }

    @Test
    void kommaAlsTrennzeichenPunktAlsDezimalzeichenUndIsoDatum() {
        CsvTable table = table("""
                "Buchungsdatum","Betrag","Verwendungszweck"
                2026-08-03,"-1,234.50","Miete, August"
                2026-08-04,+12.5,Zinsen
                """);
        BookingCsvFormat format = BookingCsvReader.detect(table);

        assertThat(format.delimiter()).isEqualTo(',');
        assertThat(format.dateStyle()).isEqualTo(DateStyle.ISO);
        assertThat(format.decimalSeparator()).isEqualTo('.');
        assertThat(BookingCsvReader.parse(table, format, IBAN_GIRO, "EUR").bookings())
                .extracting(ImportedBooking::amount)
                .containsExactly(new BigDecimal("-1234.50"), new BigDecimal("12.50"));
    }

    @Test
    void tabulatorAlsTrennzeichen() {
        CsvTable table = table("Buchungstag\tBetrag\n01.07.2026\t-5,00 €\n");

        BookingCsvFormat format = BookingCsvReader.detect(table);

        assertThat(format.delimiter()).isEqualTo('\t');
        assertThat(BookingCsvReader.parse(table, format, IBAN_GIRO, "USD").bookings())
                .singleElement().satisfies(b -> {
                    assertThat(b.amount()).isEqualByComparingTo("-5.00");
                    assertThat(b.currency()).isEqualTo("USD");
                });
    }

    @Test
    void windows1252MitUmlauten() {
        byte[] content = "Buchungstag;Betrag;Empfänger/Auftraggeber\n01.07.2026;-5,00;Bäckerei Müller\n"
                .getBytes(Charset.forName("windows-1252"));
        CsvTable table = BookingCsvReader.table("export.csv", content);

        assertThat(BookingCsvReader.parse(table, BookingCsvReader.detect(table), IBAN_GIRO, "EUR").bookings())
                .extracting(ImportedBooking::counterparty).containsExactly("Bäckerei Müller");
    }

    @Test
    void fehlerMitZeilennummerUndNichtsWirdUebernommen() {
        ParseResult result = read("""
                Buchungstag;Valuta;Betrag;Währung;IBAN;Sachkonto
                01.07.2026;;-5,00;EUR;;4210
                32.07.2026;;-5,00;EUR;;
                02.07.2026;03.13.2026;1,2,3;EURO;DE00123456780000123456;12a

                ;;;;;
                03.07.2026;;;EUR;;
                """);

        assertThat(result.valid()).isFalse();
        assertThat(result.bookings()).isEmpty();
        assertThat(result.errors()).containsExactly(
                "Zeile 3: Der Buchungstag „32.07.2026“ ist kein Datum (TT.MM.JJJJ).",
                "Zeile 4: Die Valuta „03.13.2026“ ist kein Datum (TT.MM.JJJJ).",
                "Zeile 4: Der Betrag „1,2,3“ ist ungültig.",
                "Zeile 4: Die Währung „EURO“ ist ungültig.",
                "Zeile 4: Die IBAN „DE00123456780000123456“ ist ungültig.",
                "Zeile 4: Das Sachkonto „12a“ darf nur aus Ziffern bestehen (höchstens 10).",
                "Zeile 7: Der Betrag fehlt.");
    }

    @Test
    void zuLangeTexte() {
        ParseResult result = read("Buchungstag;Betrag;Empfänger/Auftraggeber;Kategorie\n01.07.2026;-5,00;"
                + "x".repeat(256) + ";Wohnen\n");

        assertThat(result.errors()).containsExactly("Zeile 2: „Empfänger/Auftraggeber“ ist länger als 255 Zeichen.");
    }

    @Test
    void dateiEinesAnderenKontos() {
        ParseResult result = read("""
                Buchungstag;Betrag;IBAN Kontoinhaber
                01.07.2026;-5,00;DE89370400440532013000
                02.07.2026;-6,00;DE89370400440532013000
                """);

        assertThat(result.errors()).containsExactly(
                "Zeile 2: Die Datei gehört zum Konto DE89 3704 0044 0532 0130 00, nicht zu DE40 1234 5678 0000 1234 56.");
    }

    @Test
    void ohneErkennbareKopfzeileMussZugeordnetWerden() {
        CsvTable table = table("Datum der Buchung;Wert in Euro\n01.07.2026;-5,00\n");
        BookingCsvFormat format = BookingCsvReader.detect(table);

        assertThat(format.columns()).isEmpty();
        assertThat(BookingCsvReader.parse(table, format, IBAN_GIRO, "EUR").errors()).containsExactly(
                "Bitte eine Spalte für „Buchungstag“ zuordnen.",
                "Bitte eine Spalte für „Betrag“ (oder „Soll“ und „Haben“) zuordnen.");

        BookingCsvFormat assigned = format.withColumn(BookingCsvField.BOOKING_DATE, 0)
                .withColumn(BookingCsvField.AMOUNT, 1);
        assertThat(BookingCsvReader.headers(table, assigned)).containsExactly("Datum der Buchung", "Wert in Euro");
        assertThat(BookingCsvReader.parse(table, assigned, IBAN_GIRO, "EUR").bookings()).hasSize(1);
    }

    @Test
    void zuordnungNachGeaenderterKopfzeileNeuBelegen() {
        CsvTable table = table("Export vom 01.09.2026;\nDatum;Betrag;Buchungstext\n01.08.2026;-5,00;Kauf\n");
        BookingCsvFormat format = BookingCsvReader.detect(table).withHeaderLine(1);

        BookingCsvFormat redetected = BookingCsvReader.withDetectedColumns(table, format.withHeaderLine(2));

        assertThat(redetected.headerLine()).isEqualTo(2);
        assertThat(redetected.columns()).containsEntry(BookingCsvField.BOOKING_DATE, 0)
                .containsEntry(BookingCsvField.AMOUNT, 1).containsEntry(BookingCsvField.PURPOSE, 2);
    }

    @Test
    void leereUndUngueltigeDateien() {
        assertThat(read("").errors()).containsExactly("Die Datei enthält keine Umsätze.");
        assertThat(read("Buchungstag;Betrag\n").errors()).containsExactly("Die Datei enthält keine Umsätze.");
        assertThat(read("Buchungstag;Betrag\n01.07.2026;\"-5,00\n").errors()).singleElement().asString()
                .startsWith("Die Datei ist keine gültige CSV-Datei");
    }

    @Test
    void betraege() {
        assertThat(BookingCsvReader.parseAmount("-1.234,56 €", ',')).isEqualByComparingTo("-1234.56");
        assertThat(BookingCsvReader.parseAmount("+12,5", ',')).isEqualByComparingTo("12.50");
        assertThat(BookingCsvReader.parseAmount("1,234.56 EUR", '.')).isEqualByComparingTo("1234.56");
        assertThat(BookingCsvReader.parseAmount("7", ',')).isEqualTo(new BigDecimal("7.00"));
        assertThatThrownBy(() -> BookingCsvReader.parseAmount("1,234", ',')).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BookingCsvReader.parseAmount("abc", ',')).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void liestDateiVonDerPlatte(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("export.csv");
        Files.writeString(file, STANDARD);

        CsvTable table = BookingCsvReader.read(file);

        assertThat(table.fileName()).isEqualTo("export.csv");
        assertThat(BookingCsvReader.parse(table, BookingCsvReader.detect(table), IBAN_GIRO, "EUR").bookings()).hasSize(2);
    }
}
