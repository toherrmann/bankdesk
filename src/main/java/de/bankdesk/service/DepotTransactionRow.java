package de.bankdesk.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Lesemodell eines Wertpapierumsatzes; Zugänge mit positiver, Abgänge mit negativer Stückzahl. */
public record DepotTransactionRow(long id, LocalDate tradeDate, LocalDate valueDate, String name, String isin,
                                  String wkn, BigDecimal quantity, BigDecimal amount, String currency,
                                  String details, boolean cancelled) {
}
