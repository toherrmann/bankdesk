package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.ChartOfAccountsRepository;
import de.bankdesk.repo.LedgerAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

/** Kontenpläne und ihre Sachkonten pflegen und Bankkonten einen Kontenplan zuordnen. */
@Slf4j
@Service
@Transactional
public class ChartOfAccountsService {

    private final ChartOfAccountsRepository charts;
    private final LedgerAccountRepository ledgerAccounts;
    private final AccountRepository accounts;

    public ChartOfAccountsService(ChartOfAccountsRepository charts, LedgerAccountRepository ledgerAccounts,
                                  AccountRepository accounts) {
        this.charts = charts;
        this.ledgerAccounts = ledgerAccounts;
        this.accounts = accounts;
    }

    /** Alle Kontenpläne nach Name. */
    @Transactional(readOnly = true)
    public List<ChartOfAccountsView> charts() {
        return charts.findAllByOrderByNameAsc().stream()
                .map(c -> new ChartOfAccountsView(c.getId(), c.getName(), ledgerAccounts.countByChartOfAccountsId(c.getId())))
                .toList();
    }

    /** Sachkonten eines Plans nach Nummer. */
    @Transactional(readOnly = true)
    public List<LedgerAccountView> ledgerAccounts(long chartId) {
        return ledgerAccounts.findByChartOfAccountsIdOrderByNumberAsc(chartId).stream()
                .map(l -> new LedgerAccountView(l.getId(), l.getNumber(), l.getName()))
                .toList();
    }

    /**
     * Legt einen Kontenplan an ({@code id == null}) oder benennt ihn um.
     *
     * @return die ID des Plans
     * @throws ValidationException wenn der Name fehlt oder schon vergeben ist
     */
    public long saveChart(Long id, String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw new ValidationException(List.of("Bitte einen Namen für den Kontenplan eingeben."));
        }
        charts.findByNameIgnoreCase(trimmed)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new ValidationException(List.of("Es gibt schon einen Kontenplan „" + other.getName() + "“."));
                });
        ChartOfAccounts chart = id == null ? new ChartOfAccounts() : chart(id);
        chart.setName(trimmed);
        return charts.save(chart).getId();
    }

    /** Löscht den Plan mit seinen Sachkonten; Bankkonten verlieren die Zuordnung, Umsätze behalten ihre Nummern. */
    public void deleteChart(long id) {
        charts.deleteWithDependentsById(id);
        log.info("Kontenplan {} gelöscht.", id);
    }

    /**
     * Legt ein Sachkonto an ({@code id == null}) oder ändert es.
     *
     * @return die ID des Sachkontos
     * @throws ValidationException bei ungültiger oder im Plan schon vergebener Nummer oder fehlender Bezeichnung
     */
    public long saveLedgerAccount(long chartId, Long id, String number, String name) {
        List<String> errors = new ArrayList<>();
        String normalized = null;
        try {
            normalized = LedgerAccountService.normalizeNumber(number);
            if (normalized == null) {
                errors.add("Bitte eine Kontonummer eingeben.");
            }
        } catch (ValidationException e) {
            errors.addAll(e.errors());
        }
        String trimmedName = name == null ? "" : name.strip();
        if (trimmedName.isEmpty()) {
            errors.add("Bitte eine Bezeichnung eingeben.");
        }
        if (normalized != null) {
            ledgerAccounts.findByChartOfAccountsIdAndNumber(chartId, normalized)
                    .filter(other -> !other.getId().equals(id))
                    .ifPresent(other -> errors.add("Das Sachkonto " + other.getNumber() + " gibt es in diesem "
                            + "Kontenplan schon („" + other.getName() + "“)."));
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        LedgerAccount ledgerAccount = id == null ? new LedgerAccount() : ledgerAccounts.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Sachkonto nicht gefunden: " + id));
        if (id == null) {
            ledgerAccount.setChartOfAccounts(chart(chartId));
        }
        ledgerAccount.setNumber(normalized);
        ledgerAccount.setName(trimmedName);
        return ledgerAccounts.save(ledgerAccount).getId();
    }

    /** Liest eine CSV-Datei mit Sachkonten (siehe {@link ChartOfAccountsCsv}); speichert nichts. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ChartOfAccountsCsv.ParseResult readCsv(Path file) {
        return ChartOfAccountsCsv.read(file);
    }

    /**
     * Importiert Sachkonten in einer Transaktion: in einen neuen Plan ({@code chartId == null}, Name wie bei
     * {@link #saveChart} geprüft) oder in einen vorhandenen. Vorhandene Nummern bekommen die Bezeichnung aus
     * der Datei, neue werden angelegt, andere Sachkonten des Plans bleiben unverändert.
     *
     * @throws ValidationException wenn der Name des neuen Plans fehlt oder vergeben ist
     */
    public ChartImportResult importLedgerAccounts(Long chartId, String newChartName,
                                                  List<ChartOfAccountsCsv.Entry> entries) {
        long id = chartId != null ? chartId : saveChart(null, newChartName);
        ChartOfAccounts chart = chart(id);
        int created = 0;
        int updated = 0;
        for (ChartOfAccountsCsv.Entry entry : entries) {
            LedgerAccount ledgerAccount = ledgerAccounts.findByChartOfAccountsIdAndNumber(id, entry.number())
                    .orElse(null);
            if (ledgerAccount == null) {
                ledgerAccounts.save(new LedgerAccount(chart, entry.number(), entry.name()));
                created++;
            } else if (!ledgerAccount.getName().equals(entry.name())) {
                ledgerAccount.setName(entry.name());
                updated++;
            }
        }
        log.info("Kontenplan {} importiert: {} neu, {} aktualisiert.", id, created, updated);
        return new ChartImportResult(id, chart.getName(), created, updated);
    }

    public void deleteLedgerAccount(long id) {
        ledgerAccounts.deleteById(id);
    }

    /** Ordnet dem Bankkonto einen Kontenplan zu; {@code null} entfernt die Zuordnung. */
    public void assignChart(long accountId, Long chartId) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new NoSuchElementException("Konto nicht gefunden: " + accountId));
        account.setChartOfAccounts(chartId == null ? null : chart(chartId));
    }

    /**
     * Setzt das Sachkonto des Bankkontos (Gegenkonto im DATEV-Export); leere Eingabe entfernt es. Fehlt die Nummer im
     * Kontenplan des Kontos, wird sie trotzdem gespeichert, wie bei den Umsätzen.
     *
     * @return die gespeicherte Nummer, {@code null} = keine
     * @throws ValidationException wenn die Eingabe keine Kontonummer ist
     */
    public String assignLedgerAccount(long accountId, String input) {
        String number = LedgerAccountService.normalizeNumber(input);
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new NoSuchElementException("Konto nicht gefunden: " + accountId));
        account.setLedgerAccountNumber(number);
        return number;
    }

    private ChartOfAccounts chart(long id) {
        return charts.findById(id).orElseThrow(() -> new NoSuchElementException("Kontenplan nicht gefunden: " + id));
    }
}
