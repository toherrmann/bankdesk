package de.bankdesk.bank;

import java.util.List;

/**
 * Bestand an Daueraufträgen und Terminüberweisungen eines Kontos.
 *
 * @param standingOrders     {@code null}, wenn die Bank den Abruf nicht erlaubt (UPD) – dann bleibt der alte Stand
 * @param scheduledTransfers {@code null}, wenn die Bank den Abruf nicht erlaubt (UPD)
 * @param warnings           Hinweise der Bank
 * @param tanMethod          in der Sitzung verwendetes TAN-Verfahren, falls bekannt
 */
public record OrdersResult(List<StandingOrderData> standingOrders, List<ScheduledTransferData> scheduledTransfers,
                           List<String> warnings, String tanMethod) {
}
