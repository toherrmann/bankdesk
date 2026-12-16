package de.bankdesk.bank.fints;

import de.bankdesk.bank.Schedule;
import de.bankdesk.bank.ScheduledTransferData;
import de.bankdesk.bank.StandingOrderData;
import org.kapott.hbci.GV_Result.GVRDauerList;
import org.kapott.hbci.GV_Result.GVRTermUebList;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Value;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Objects;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Bildet Daueraufträge ({@code DauerSEPAList}, HKCDB) und Terminüberweisungen ({@code TermUebSEPAList}, HKCSB) von
 * hbci4j auf die Records der Bankschicht ab und prüft einen Turnus gegen die Vorgaben der Bank (BPD).
 *
 * <p>UNGEPRÜFT (gegen echte Bank): Feldnamen in den Quellen von hbci4j 4.1.18 nachgelesen ({@code GVDauerSEPAList},
 * {@code GVTermUebSEPAList}); ob die Banken {@code nextdate}, {@code canchange} und {@code candel} liefern, ist offen.
 */
final class StandingOrderMapper {

    private StandingOrderMapper() {
    }

    static StandingOrderData standingOrder(GVRDauerList.Dauer entry) {
        Konto other = entry.other == null ? new Konto() : entry.other;
        return new StandingOrderData(text(entry.orderid), text(other.name), iban(other.iban), text(other.bic),
                amount(entry.value), currency(entry.value), usage(entry.usage), toLocalDate(entry.firstdate),
                new Schedule(Schedule.Unit.ofCode(entry.timeunit), entry.turnus, entry.execday),
                toLocalDate(entry.lastdate), toLocalDate(entry.nextdate), entry.can_change, entry.can_delete);
    }

    static ScheduledTransferData scheduledTransfer(GVRTermUebList.Entry entry) {
        Konto other = entry.other == null ? new Konto() : entry.other;
        return new ScheduledTransferData(text(entry.orderid), text(other.name), iban(other.iban), text(other.bic),
                amount(entry.value), currency(entry.value), usage(entry.usage), toLocalDate(entry.date),
                entry.can_delete);
    }

    /**
     * Prüft den Turnus gegen die Parameter des Geschäftsvorfalls in den BPD ({@code turnusmonths}, {@code turnusweeks}:
     * zweistellige Werte hintereinander, {@code dayspermonth}: zweistellig, {@code daysperweek}: einstellig; „00“ bzw.
     * „0“ heißt: alle erlaubt). hbci4j prüft dasselbe beim Setzen der Parameter, meldet es aber englisch und ohne die
     * erlaubten Werte.
     *
     * @return deutsche Fehlermeldung oder {@code null}, wenn die Bank den Turnus erlaubt (oder nichts vorgibt)
     */
    static String restrictionError(Properties restrictions, Schedule schedule) {
        if (restrictions == null) {
            return null;
        }
        if (schedule.unit() == Schedule.Unit.MONTHLY) {
            String turnus = restrictions.getProperty("turnusmonths");
            if (!allowedTwoDigits(turnus, schedule.interval())) {
                return "Die Bank erlaubt diesen Turnus nicht. Erlaubt: alle " + twoDigitList(turnus) + " Monate.";
            }
            String days = restrictions.getProperty("dayspermonth");
            if (!allowedTwoDigits(days, schedule.executionDay())) {
                return "Die Bank erlaubt diesen Ausführungstag nicht. Erlaubt: " + twoDigitList(days)
                        + " (99 = Monatsletzter).";
            }
        } else {
            String turnus = restrictions.getProperty("turnusweeks");
            if (!allowedTwoDigits(turnus, schedule.interval())) {
                return "Die Bank erlaubt diesen Turnus nicht. Erlaubt: alle " + twoDigitList(turnus) + " Wochen.";
            }
            String days = restrictions.getProperty("daysperweek");
            if (days != null && !days.isBlank() && !"0".equals(days.trim())
                    && days.indexOf(Character.forDigit(schedule.executionDay(), 10)) < 0) {
                return "Die Bank erlaubt diesen Wochentag nicht. Erlaubt: " + days.trim() + " (1 = Montag).";
            }
        }
        return null;
    }

    private static boolean allowedTwoDigits(String list, int value) {
        if (list == null || list.isBlank() || "00".equals(list.trim())) {
            return true;
        }
        String wanted = String.format("%02d", value);
        String trimmed = list.trim();
        for (int i = 0; i + 2 <= trimmed.length(); i += 2) {
            if (trimmed.substring(i, i + 2).equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String twoDigitList(String list) {
        String trimmed = list.trim();
        StringBuilder result = new StringBuilder();
        for (int i = 0; i + 2 <= trimmed.length(); i += 2) {
            if (!result.isEmpty()) {
                result.append(", ");
            }
            result.append(Integer.parseInt(trimmed.substring(i, i + 2)));
        }
        return result.toString();
    }

    private static String usage(String[] lines) {
        if (lines == null) {
            return "";
        }
        return Arrays.stream(lines).filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.joining(" "));
    }

    private static BigDecimal amount(Value value) {
        return value == null ? null : value.getBigDecimalValue();
    }

    private static String currency(Value value) {
        String curr = value == null ? null : text(value.getCurr());
        return curr == null ? "EUR" : curr;
    }

    private static String iban(String iban) {
        String text = text(iban);
        return text == null ? null : text.replace(" ", "").toUpperCase(java.util.Locale.ROOT);
    }

    private static String text(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static LocalDate toLocalDate(java.util.Date date) {
        // über getTime: java.sql.Date kennt toInstant nicht
        return date == null ? null
                : java.time.Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
    }
}
