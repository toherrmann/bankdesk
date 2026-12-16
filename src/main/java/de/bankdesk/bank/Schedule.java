package de.bankdesk.bank;

/**
 * Turnus eines Dauerauftrags (FinTS {@code DauerDetails}).
 *
 * @param unit          monatlich oder wöchentlich
 * @param interval      alle {@code interval} Monate bzw. Wochen
 * @param executionDay  monatlich Tag 1–30 oder {@link #LAST_DAY_OF_MONTH}, wöchentlich 1 (Montag) bis 7 (Sonntag)
 */
public record Schedule(Unit unit, int interval, int executionDay) {

    /** Ausführung am letzten Tag des Monats (FinTS „Ultimo“). */
    public static final int LAST_DAY_OF_MONTH = 99;

    public enum Unit {
        MONTHLY("M"), WEEKLY("W");

        private final String code;

        Unit(String code) {
            this.code = code;
        }

        /** Code in FinTS ({@code M} oder {@code W}). */
        public String code() {
            return code;
        }

        public static Unit ofCode(String code) {
            for (Unit unit : values()) {
                if (unit.code.equalsIgnoreCase(code == null ? "" : code.trim())) {
                    return unit;
                }
            }
            throw new IllegalArgumentException("Unbekannte Zeiteinheit eines Dauerauftrags: " + code);
        }
    }

    private static final String[] WEEKDAYS = {"Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag",
            "Sonntag"};

    /** Für die Anzeige, z. B. „monatlich am 1.“, „alle 3 Monate am Monatsletzten“, „wöchentlich am Freitag“. */
    public String describe() {
        if (unit == Unit.MONTHLY) {
            String every = switch (interval) {
                case 1 -> "monatlich";
                case 3 -> "vierteljährlich";
                case 6 -> "halbjährlich";
                case 12 -> "jährlich";
                default -> "alle " + interval + " Monate";
            };
            return every + " am " + (executionDay == LAST_DAY_OF_MONTH ? "Monatsletzten" : executionDay + ".");
        }
        String every = interval == 1 ? "wöchentlich" : "alle " + interval + " Wochen";
        String day = executionDay >= 1 && executionDay <= 7 ? WEEKDAYS[executionDay - 1] : "Tag " + executionDay;
        return every + " am " + day;
    }
}
