package de.bankdesk.service.datev;

import de.bankdesk.service.datev.DatevBookingBatchWriter.Header;
import de.bankdesk.service.datev.DatevBookingBatchWriter.Line;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** DATEV-Buchungsstapel Feld für Feld; erfundene Umsätze. */
class DatevBookingBatchWriterTest {

    private static final Header HEADER = new Header("1234567", "42", 4, LocalDate.of(2025, 11, 1),
            LocalDate.of(2025, 11, 30), "BankDesk Girokonto Erika Mustermann", "EUR", "04");
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 16, 14, 5, 9, 123_000_000);

    private static List<String> fields(String line) {
        return List.of(line.split(";", -1));
    }

    private static Line line(String amount, String text) {
        return new Line(LocalDate.of(2025, 11, 3), new BigDecimal(amount), "4930", "1800", text);
    }

    @Test
    void kopfzeileFeldFuerFeld() {
        List<String> header = fields(DatevBookingBatchWriter.headerLine(HEADER, CREATED));

        assertThat(header).hasSize(31);
        assertThat(header.subList(0, 6)).containsExactly("\"EXTF\"", "700", "21", "\"Buchungsstapel\"", "13",
                "20261216140509123");
        assertThat(header.get(7)).isEqualTo("\"RE\"");
        assertThat(header.get(10)).isEqualTo("1234567");
        assertThat(header.get(11)).isEqualTo("42");
        assertThat(header.get(12)).as("WJ-Beginn im Jahr des Zeitraums, nicht im laufenden").isEqualTo("20250101");
        assertThat(header.get(13)).isEqualTo("4");
        assertThat(header.get(14)).isEqualTo("20251101");
        assertThat(header.get(15)).isEqualTo("20251130");
        assertThat(header.get(16)).as("höchstens 30 Zeichen").isEqualTo("\"BankDesk Girokonto Erika Muste\"");
        assertThat(header.subList(18, 22)).containsExactly("1", "0", "0", "\"EUR\"");
        assertThat(header.get(26)).isEqualTo("04");
    }

    @Test
    void spaltenzeileUndBuchungenHaben125Felder() {
        String content = DatevBookingBatchWriter.write(HEADER, List.of(line("-12.5", "Test")), CREATED);
        String[] lines = content.split("\r\n");

        assertThat(lines).hasSize(3);
        assertThat(fields(lines[1])).hasSize(125).startsWith("Umsatz (ohne Soll/Haben-Kz)")
                .endsWith("Abw. Skontokonto").contains("Buchungstyp");
        assertThat(fields(lines[2])).hasSize(125);
        assertThat(content).endsWith("\r\n");
    }

    @Test
    void ausgangIstSollEingangHabenBetragOhneTausenderpunkt() {
        List<String> out = fields(DatevBookingBatchWriter.bookingLine(line("-1234567.5", "Miete")));
        List<String> in = fields(DatevBookingBatchWriter.bookingLine(line("2000", "Gehalt")));

        assertThat(out.subList(0, 2)).containsExactly("1234567,50", "\"S\"");
        assertThat(in.subList(0, 2)).containsExactly("2000,00", "\"H\"");
        assertThat(out.get(6)).isEqualTo("4930");
        assertThat(out.get(7)).isEqualTo("1800");
        assertThat(out.get(9)).isEqualTo("0311");
        assertThat(out.get(13)).isEqualTo("\"Miete\"");
        assertThat(out.get(3)).as("Kurs leer").isEmpty();
        assertThat(out.get(2)).as("WKZ als leerer Text").isEqualTo("\"\"");
        assertThat(out.get(96)).isEqualTo("0");
        assertThat(out.get(124)).as("Abw. Skontokonto leer").isEmpty();
    }

    @Test
    void buchungstextGekuerztAnfuehrungszeichenVerdoppeltZeilenumbruchEntfernt() {
        String text = "Firma \"Beispiel\" GmbH\nRechnung 4711 vom 01.11.2025 für Wartung und Pflege der Anlage";

        String field = fields(DatevBookingBatchWriter.bookingLine(line("-1", text))).get(13);

        assertThat(field).isEqualTo("\"Firma \"\"Beispiel\"\" GmbH Rechnung 4711 vom 01.11.2025 für Wartu\"");
        assertThat(field.replace("\"\"", "\"")).hasSize(62); // 60 Zeichen + Anführungszeichen
    }

    @Test
    void umsaetzeMitBetragNullEntfallen() {
        String content = DatevBookingBatchWriter.write(HEADER, List.of(line("0.00", "Null"), line("-1", "Eins")),
                CREATED);

        assertThat(content.split("\r\n")).hasSize(3);
    }

    @Test
    void windows1252MitErsatzzeichen() {
        byte[] bytes = DatevBookingBatchWriter.encode("Müller – Straße ﬁ 😀 €");

        assertThat(new String(bytes, DatevBookingBatchWriter.CHARSET)).isEqualTo("Müller - Straße fi ? €");
    }

    @Test
    void sachkontenrahmenAusDemNamenDesKontenplans() {
        assertThat(DatevBookingBatchWriter.chartCode("SKR 03 Standard")).isEqualTo("03");
        assertThat(DatevBookingBatchWriter.chartCode("skr04")).isEqualTo("04");
        assertThat(DatevBookingBatchWriter.chartCode("Eigener Plan")).isNull();
        assertThat(DatevBookingBatchWriter.chartCode(null)).isNull();
    }
}
