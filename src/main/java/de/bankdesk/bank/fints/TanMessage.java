package de.bankdesk.bank.fints;

/**
 * Hinweistext einer TAN-Rückfrage von hbci4j, zerlegt. hbci4j setzt vor den Text der Bank den Namen des
 * TAN-Verfahrens und dessen Eingabehinweis aus den BPD: {@code name + "\n" + inputinfo + "\n\n" + challenge}
 * ({@code HBCIPassportPinTan}, 4.1.18). Bei der Deutschen Bank sind beide „BestSign-Push“, ungefiltert stand das
 * Verfahren deshalb zweimal untereinander im Dialog (Feature 39). Der Name gehört in die Bankzeile des Dialogs
 * ({@code TanContext.tanMethod}), angezeigt wird nur der Text der Bank.
 *
 * @param method Name des Verfahrens laut hbci4j oder {@code null}, wenn die Nachricht nicht so aufgebaut ist
 * @param text   Text der Bank; ohne ihn der Eingabehinweis, wenn er etwas anderes sagt als der Name; sonst leer
 */
record TanMessage(String method, String text) {

    static TanMessage parse(String message) {
        if (message == null || message.isBlank()) {
            return new TanMessage(null, "");
        }
        int split = message.indexOf("\n\n");
        if (split <= 0) {
            return new TanMessage(null, message.strip());
        }
        String[] head = message.substring(0, split).split("\n", -1);
        if (head.length > 2) {
            return new TanMessage(null, message.strip());
        }
        String method = head[0].strip();
        String info = head.length > 1 ? head[1].strip() : "";
        String challenge = message.substring(split + 2).strip();
        if (challenge.isEmpty() && !info.equalsIgnoreCase(method)) {
            challenge = info;
        }
        return new TanMessage(method.isEmpty() ? null : method, challenge);
    }

    /** Text der Bank bzw. Eingabehinweis, ohne beides {@code fallback}. */
    String textOr(String fallback) {
        return text.isBlank() ? fallback : text;
    }
}
