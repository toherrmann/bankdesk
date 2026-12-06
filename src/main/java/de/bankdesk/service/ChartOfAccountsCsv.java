package de.bankdesk.service;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Liest einen Kontenplan aus einer CSV-Datei (Apache Commons CSV): Kopfzeile mit den Spalten
 * „Kontonummer“ und „Kontobezeichnung“, Trennzeichen Semikolon, Texte in Anführungszeichen,
 * Kontonummer mit genau vier Ziffern. Kodierung UTF-8 (mit oder ohne BOM), sonst Windows-1252,
 * wie Excel deutsche CSV-Dateien oft speichert. Fehler werden mit Zeilennummer gesammelt.
 */
public final class ChartOfAccountsCsv {

    public static final String NUMBER_COLUMN = "Kontonummer";
    public static final String NAME_COLUMN = "Kontobezeichnung";

    private static final Pattern NUMBER = Pattern.compile("\\d{4}");
    private static final int MAX_NAME = 255;
    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';')
            .setQuote('"')
            .setHeader()
            .setSkipHeaderRecord(true)
            .setIgnoreHeaderCase(true)
            .setIgnoreEmptyLines(true)
            .setTrim(true)
            .get();

    /** Ein gelesenes Sachkonto. */
    public record Entry(String number, String name) {
    }

    /** Gelesene Sachkonten und Fehler; mit Fehlern wird nichts importiert. */
    public record ParseResult(List<Entry> entries, List<String> errors) {

        public ParseResult {
            entries = List.copyOf(entries);
            errors = List.copyOf(errors);
        }

        public boolean valid() {
            return errors.isEmpty();
        }
    }

    private ChartOfAccountsCsv() {
    }

    /** Liest die Datei; ist sie nicht lesbar, steht das als Fehler im Ergebnis. */
    public static ParseResult read(Path file) {
        try {
            return parse(Files.readAllBytes(file));
        } catch (IOException e) {
            return new ParseResult(List.of(), List.of("Die Datei konnte nicht gelesen werden: " + e.getMessage()));
        }
    }

    public static ParseResult parse(byte[] content) {
        String text = decode(content);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        if (text.isBlank()) {
            return new ParseResult(List.of(), List.of("Die Datei ist leer."));
        }
        List<Entry> entries = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        try (CSVParser parser = FORMAT.parse(new StringReader(text))) {
            Set<String> headers = new HashSet<>();
            parser.getHeaderNames().forEach(h -> headers.add(h.toLowerCase()));
            if (!headers.contains(NUMBER_COLUMN.toLowerCase()) || !headers.contains(NAME_COLUMN.toLowerCase())) {
                return new ParseResult(List.of(), List.of("Die Kopfzeile muss die Spalten „" + NUMBER_COLUMN
                        + "“ und „" + NAME_COLUMN + "“ enthalten (getrennt mit Semikolon)."));
            }
            Set<String> seen = new HashSet<>();
            for (CSVRecord record : parser) {
                // Zeile in der Datei: Kopfzeile ist Zeile 1 (bei Texten über mehrere Zeilen die letzte Zeile)
                String line = "Zeile " + parser.getCurrentLineNumber() + ": ";
                String number = record.isSet(NUMBER_COLUMN) ? record.get(NUMBER_COLUMN) : "";
                String name = record.isSet(NAME_COLUMN) ? record.get(NAME_COLUMN) : "";
                if (!NUMBER.matcher(number).matches()) {
                    errors.add(line + "Die Kontonummer „" + number + "“ muss aus genau 4 Ziffern bestehen.");
                } else if (!seen.add(number)) {
                    errors.add(line + "Die Kontonummer " + number + " kommt mehrfach vor.");
                }
                if (name.isEmpty()) {
                    errors.add(line + "Die Kontobezeichnung fehlt.");
                } else if (name.length() > MAX_NAME) {
                    errors.add(line + "Die Kontobezeichnung ist länger als " + MAX_NAME + " Zeichen.");
                }
                entries.add(new Entry(number, name));
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException | IllegalStateException e) {
            return new ParseResult(List.of(), List.of("Die Datei ist keine gültige CSV-Datei: " + e.getMessage()));
        }
        if (entries.isEmpty() && errors.isEmpty()) {
            errors.add("Die Datei enthält keine Sachkonten.");
        }
        return new ParseResult(errors.isEmpty() ? entries : List.of(), errors);
    }

    /** UTF-8, wenn die Bytes gültig sind, sonst Windows-1252. */
    static String decode(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(content, WINDOWS_1252);
        }
    }
}
