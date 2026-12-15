package de.bankdesk.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Lesemodell einer Wertpapierposition für die Oberfläche.
 *
 * @param nominal      Bestand ist ein Nominalbetrag (Anleihen), sonst Stück
 * @param pricePercent Kurs in Prozent vom Nominal
 */
public record DepotPositionRow(long id, String name, String isin, String wkn, BigDecimal quantity, boolean nominal,
                               BigDecimal price, boolean pricePercent, String priceCurrency, LocalDateTime priceTime,
                               BigDecimal marketValue, String valueCurrency, BigDecimal costPrice) {
}
