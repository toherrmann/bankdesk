package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.DepotData;
import de.bankdesk.bank.SyncResult.DepotTransactionData;
import de.bankdesk.bank.SyncResult.PositionData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.DepotPosition;
import de.bankdesk.domain.DepotTransaction;
import de.bankdesk.domain.QuantityUnit;
import de.bankdesk.repo.DepotPositionRepository;
import de.bankdesk.repo.DepotTransactionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Speichert die Depotdaten eines Abrufs (aufgerufen von {@link AccountSyncService}, in dessen Transaktion): Der Bestand
 * ersetzt den Stand seines Stichtags, frühere Stichtage bleiben als Historie. Wertpapierumsätze werden über
 * {@link DepotFingerprint} nur einmal gespeichert.
 */
@Slf4j
@Component
class DepotStore {

    private final DepotPositionRepository positions;
    private final DepotTransactionRepository transactions;

    DepotStore(DepotPositionRepository positions, DepotTransactionRepository transactions) {
        this.positions = positions;
        this.transactions = transactions;
    }

    /** Letzter bekannter Handelstag; Startdatum des nächsten Umsatzabrufs. */
    Optional<LocalDate> latestTradeDate(long accountId) {
        return transactions.findLatestTradeDate(accountId);
    }

    /**
     * @param today Stichtag, wenn die Bank keinen nennt
     * @return Anzahl neu gespeicherter Wertpapierumsätze; {@code null}, wenn keine abgerufen wurden
     */
    Integer store(Account account, DepotData depot, LocalDate today, List<String> warnings) {
        if (depot.positions() != null) {
            LocalDate date = depot.snapshotDate() != null ? depot.snapshotDate() : today;
            int removed = positions.deleteSnapshot(account.getId(), date);
            positions.saveAll(depot.positions().stream().map(p -> toPosition(account, date, p)).toList());
            log.info("Depot {}: {} Positionen zum {} gespeichert{}.", account.getId(), depot.positions().size(), date,
                    removed > 0 ? " (Stand des Tages ersetzt)" : "");
        }
        if (depot.transactions() == null) {
            return null;
        }
        List<DepotTransactionData> valid = new ArrayList<>();
        for (DepotTransactionData t : depot.transactions()) {
            if (t.tradeDate() == null) {
                warnings.add("Ein Wertpapierumsatz ohne Datum im Depot wurde übersprungen.");
            } else {
                valid.add(t);
            }
        }
        Set<String> known = new HashSet<>(transactions.findFingerprintsByAccountId(account.getId()));
        List<String> fingerprints = DepotFingerprint.compute(account.identifier(), valid);
        List<DepotTransaction> fresh = new ArrayList<>();
        for (int i = 0; i < valid.size(); i++) {
            if (known.add(fingerprints.get(i))) {
                fresh.add(toTransaction(account, valid.get(i), fingerprints.get(i)));
            }
        }
        transactions.saveAll(fresh);
        return fresh.size();
    }

    private static DepotPosition toPosition(Account account, LocalDate date, PositionData data) {
        DepotPosition p = new DepotPosition();
        p.setAccount(account);
        p.setSnapshotDate(date);
        p.setIsin(data.isin());
        p.setWkn(data.wkn());
        p.setName(truncate(data.name(), 255));
        p.setQuantity(data.quantity());
        p.setQuantityUnit(data.quantityNominal() ? QuantityUnit.NOMINAL : QuantityUnit.STUECK);
        p.setPrice(data.price());
        p.setPricePercent(data.pricePercent());
        p.setPriceCurrency(data.priceCurrency());
        p.setPriceTime(data.priceTime());
        p.setMarketValue(data.marketValue());
        p.setValueCurrency(data.valueCurrency());
        p.setCostPrice(data.costPrice());
        return p;
    }

    private static DepotTransaction toTransaction(Account account, DepotTransactionData data, String fingerprint) {
        DepotTransaction t = new DepotTransaction();
        t.setAccount(account);
        t.setTradeDate(data.tradeDate());
        t.setValueDate(data.valueDate());
        t.setIsin(data.isin());
        t.setWkn(data.wkn());
        t.setName(truncate(data.name(), 255));
        t.setQuantity(data.quantity());
        t.setAmount(data.amount());
        t.setCurrency(data.currency() != null ? data.currency() : account.getCurrency());
        t.setCounterparty(truncate(data.counterparty(), 255));
        t.setDetails(truncate(data.details(), 2000));
        t.setReference(truncate(data.reference(), 255));
        t.setCancelled(data.cancelled());
        t.setFingerprint(fingerprint);
        return t;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
