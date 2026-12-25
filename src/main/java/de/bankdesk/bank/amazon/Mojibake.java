package de.bankdesk.bank.amazon;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Repariert doppelt kodierten Text: UTF-8-Bytes, die als Latin-1/Windows-1252 gelesen wurden („groÃ\u009Fem“ statt
 * „großem“, „Â²“ statt „²“). GEPRÜFT (amazon.de, 25.12.2026, Strukturprobe): So liefert Amazon die Artikeltitel
 * älterer Bestellungen (2006–2014), die übrige Seite ist richtig kodiert.
 *
 * <p>Repariert wird jede Folge einzeln, die als UTF-8-Zeichen lesbar ist (Startbyte Â–ô, danach 1–3 Folgebytes);
 * richtig kodierte Umlaute daneben bleiben unverändert.
 */
public final class Mojibake {

    private static final Charset CP1252 = Charset.forName("windows-1252");

    private Mojibake() {
    }

    public static String repair(String text) {
        if (text == null || text.chars().noneMatch(c -> c >= 0xC2 && c <= 0xF4)) {
            return text;
        }
        StringBuilder result = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            int length = c >= 0xC2 && c <= 0xDF ? 2 : c >= 0xE0 && c <= 0xEF ? 3 : c >= 0xF0 && c <= 0xF4 ? 4 : 0;
            String decoded = length > 0 && i + length <= text.length() ? decode(text, i, length) : null;
            if (decoded == null) {
                result.append(c);
                i++;
            } else {
                result.append(decoded);
                i += length;
            }
        }
        return result.toString();
    }

    /** Die Zeichen ab {@code start} als ein UTF-8-Zeichen; {@code null}, wenn das nicht geht. */
    private static String decode(String text, int start, int length) {
        byte[] bytes = new byte[length];
        for (int k = 0; k < length; k++) {
            int b = toByte(text.charAt(start + k));
            if (b < 0 || (k > 0 && (b & 0xC0) != 0x80)) {
                return null;
            }
            bytes[k] = (byte) b;
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /** Byte, als das ein Zeichen gelesen wurde (Latin-1, sonst Windows-1252 wie „€“ für 0x80); sonst -1. */
    private static int toByte(char c) {
        if (c <= 0xFF) {
            return c;
        }
        try {
            ByteBuffer encoded = CP1252.newEncoder().onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(String.valueOf(c)));
            return encoded.remaining() == 1 ? encoded.get() & 0xFF : -1;
        } catch (CharacterCodingException e) {
            return -1;
        }
    }
}
