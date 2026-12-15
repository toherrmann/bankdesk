package de.bankdesk.service;

import de.bankdesk.domain.DepotPosition;
import de.bankdesk.domain.QuantityUnit;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.DepotPositionRepository;
import de.bankdesk.repo.DepotTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Lesender Zugriff auf Depots: Stichtage, Bestand und Wertpapierumsätze (Lesemodelle, keine Entitäten). */
@Service
@Transactional(readOnly = true)
public class DepotService {

    private final AccountRepository accounts;
    private final DepotPositionRepository positions;
    private final DepotTransactionRepository transactions;

    public DepotService(AccountRepository accounts, DepotPositionRepository positions,
                        DepotTransactionRepository transactions) {
        this.accounts = accounts;
        this.positions = positions;
        this.transactions = transactions;
    }

    /** Alle Depots aller Zugänge, sortiert nach Zugang und Bezeichnung. */
    public List<AccountView> depots() {
        return accounts.findAllByOrderByBankAccessNameAscNameAscIbanAsc().stream()
                .filter(de.bankdesk.domain.Account::isDepot).map(AccountView::of).toList();
    }

    /** Stichtage mit gespeichertem Bestand, neuester zuerst. */
    public List<LocalDate> snapshotDates(long accountId) {
        return positions.findSnapshotDates(accountId);
    }

    public List<DepotPositionRow> positions(long accountId, LocalDate snapshotDate) {
        return positions.findByAccountIdAndSnapshotDateOrderByNameAscIdAsc(accountId, snapshotDate).stream()
                .map(DepotService::row).toList();
    }

    public List<DepotTransactionRow> transactions(long accountId) {
        return transactions.findByAccountIdOrderByTradeDateDescIdDesc(accountId).stream()
                .map(t -> new DepotTransactionRow(t.getId(), t.getTradeDate(), t.getValueDate(), t.getName(),
                        t.getIsin(), t.getWkn(), t.getQuantity(), t.getAmount(), t.getCurrency(), t.getDetails(),
                        t.isCancelled()))
                .toList();
    }

    /** Summe der Kurswerte je Währung (sortiert); Positionen ohne Kurswert zählen nicht. */
    public static Map<String, BigDecimal> totalsByCurrency(List<DepotPositionRow> rows) {
        Map<String, BigDecimal> totals = new TreeMap<>();
        for (DepotPositionRow row : rows) {
            if (row.marketValue() != null) {
                totals.merge(row.valueCurrency() == null ? "" : row.valueCurrency(), row.marketValue(),
                        BigDecimal::add);
            }
        }
        return totals;
    }

    private static DepotPositionRow row(DepotPosition p) {
        return new DepotPositionRow(p.getId(), p.getName(), p.getIsin(), p.getWkn(), p.getQuantity(),
                p.getQuantityUnit() == QuantityUnit.NOMINAL, p.getPrice(), p.isPricePercent(), p.getPriceCurrency(),
                p.getPriceTime(), p.getMarketValue(), p.getValueCurrency(), p.getCostPrice());
    }
}
