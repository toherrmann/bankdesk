package de.bankdesk.service;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Gemeinsame Helfer zum Einlesen von CSV-Dateien (Kontenpläne, Umsätze). */
final class CsvText {

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private CsvText() {
    }

    /**
     * Text der Datei: UTF-8, wenn die Bytes gültig sind, sonst Windows-1252 (so speichern Excel und viele
     * Banken deutsche CSV-Dateien). Ein Byte-Order-Mark am Anfang wird entfernt.
     */
    static String decode(byte[] content) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException e) {
            text = new String(content, WINDOWS_1252);
        }
        return text.startsWith("﻿") ? text.substring(1) : text;
    }

    /**
     * Wahrscheinliches Trennzeichen: das häufigste von Semikolon, Komma und Tabulator in den ersten Zeilen
     * (außerhalb von Anführungszeichen); bei Gleichstand das Semikolon.
     */
    static char detectDelimiter(String text) {
        char[] candidates = {';', '\t', ','};
        int[] counts = new int[candidates.length];
        boolean quoted = false;
        int lines = 0;
        for (int i = 0; i < text.length() && lines < 20; i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == '\n' && !quoted) {
                lines++;
            } else if (!quoted) {
                for (int k = 0; k < candidates.length; k++) {
                    if (c == candidates[k]) {
                        counts[k]++;
                    }
                }
            }
        }
        int best = 0;
        for (int k = 1; k < candidates.length; k++) {
            if (counts[k] > counts[best]) {
                best = k;
            }
        }
        return candidates[best];
    }
}
