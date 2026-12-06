package de.bankdesk.service;

import de.bankdesk.service.ChartOfAccountsCsv.Entry;
import de.bankdesk.service.ChartOfAccountsCsv.ParseResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ChartOfAccountsCsvTest {

    private static ParseResult parse(String text) {
        return ChartOfAccountsCsv.parse(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void liestGueltigeDatei() {
        ParseResult result = parse("""
                Kontonummer;Kontobezeichnung
                1200;"Bank"
                4210;"Miete"
                4530;"Laufende Kfz-Betriebskosten"
                """);

        assertThat(result.errors()).isEmpty();
        assertThat(result.valid()).isTrue();
        assertThat(result.entries()).containsExactly(new Entry("1200", "Bank"), new Entry("4210", "Miete"),
                new Entry("4530", "Laufende Kfz-Betriebskosten"));
    }

    @Test
    void semikolonUndAnfuehrungszeichenImText() {
        ParseResult result = parse("Kontonummer;Kontobezeichnung\r\n"
                + "4900;\"Sonstige Aufwendungen; betrieblich\"\r\n"
                + "4980;\"Sonstiger Betriebsbedarf \"\"Büro\"\"\"\r\n");

        assertThat(result.entries()).containsExactly(new Entry("4900", "Sonstige Aufwendungen; betrieblich"),
                new Entry("4980", "Sonstiger Betriebsbedarf \"Büro\""));
    }

    @Test
    void bomUndKopfzeileOhneRuecksichtAufGrossKlein() {
        ParseResult result = parse("﻿KONTONUMMER;kontobezeichnung\n1200;\"Bank\"\n");

        assertThat(result.entries()).containsExactly(new Entry("1200", "Bank"));
    }

    @Test
    void windows1252MitUmlauten() {
        byte[] content = "Kontonummer;Kontobezeichnung\n4360;\"Versicherungen für Gebäude\"\n"
                .getBytes(Charset.forName("windows-1252"));

        assertThat(ChartOfAccountsCsv.parse(content).entries())
                .containsExactly(new Entry("4360", "Versicherungen für Gebäude"));
    }

    @Test
    void fehlendeSpalte() {
        ParseResult result = parse("Nummer;Kontobezeichnung\n1200;\"Bank\"\n");

        assertThat(result.valid()).isFalse();
        assertThat(result.entries()).isEmpty();
        assertThat(result.errors()).singleElement().asString().contains("Kontonummer", "Kontobezeichnung");
    }

    @Test
    void fehlerhafteZeilenMitZeilennummerUndNichtsWirdUebernommen() {
        ParseResult result = parse("""
                Kontonummer;Kontobezeichnung
                1200;"Bank"
                120;"Zu kurz"
                4210;""
                1200;"Doppelt"
                12a0;"Buchstabe"
                """);

        assertThat(result.valid()).isFalse();
        assertThat(result.entries()).isEmpty();
        assertThat(result.errors()).containsExactly(
                "Zeile 3: Die Kontonummer „120“ muss aus genau 4 Ziffern bestehen.",
                "Zeile 4: Die Kontobezeichnung fehlt.",
                "Zeile 5: Die Kontonummer 1200 kommt mehrfach vor.",
                "Zeile 6: Die Kontonummer „12a0“ muss aus genau 4 Ziffern bestehen.");
    }

    @Test
    void zeileOhneZweiteSpalte() {
        ParseResult result = parse("Kontonummer;Kontobezeichnung\n1200\n");

        assertThat(result.errors()).containsExactly("Zeile 2: Die Kontobezeichnung fehlt.");
    }

    @Test
    void leereDateiUndNurKopfzeile() {
        assertThat(parse("").errors()).containsExactly("Die Datei ist leer.");
        assertThat(parse("Kontonummer;Kontobezeichnung\n").errors())
                .containsExactly("Die Datei enthält keine Sachkonten.");
    }

    @Test
    void ungueltigesCsv() {
        ParseResult result = parse("Kontonummer;Kontobezeichnung\n1200;\"Bank\n");

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).singleElement().asString().startsWith("Die Datei ist keine gültige CSV-Datei");
    }

    @Test
    void liestDateiVonDerPlatte(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("skr03.csv");
        Files.writeString(file, "Kontonummer;Kontobezeichnung\n1200;\"Bank\"\n");

        assertThat(ChartOfAccountsCsv.read(file).entries()).containsExactly(new Entry("1200", "Bank"));
        assertThat(ChartOfAccountsCsv.read(dir.resolve("fehlt.csv")).errors()).singleElement().asString()
                .startsWith("Die Datei konnte nicht gelesen werden");
    }
}
