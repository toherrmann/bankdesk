package de.bankdesk.service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Daueraufträge und Terminüberweisungen eines Kontos, wie zuletzt abgerufen.
 *
 * @param fetchedAt Zeitpunkt des letzten Abrufs, {@code null} = nie abgerufen
 */
public record OrdersView(AccountView account, LocalDateTime fetchedAt, List<StandingOrderRow> standingOrders,
                         List<ScheduledTransferRow> scheduledTransfers) {
}
