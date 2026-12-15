package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.DepotPosition;
import de.bankdesk.domain.DepotTransaction;
import de.bankdesk.domain.QuantityUnit;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.DepotPositionRepository;
import de.bankdesk.repo.DepotTransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(DepotService.class)
class DepotServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);

    @Autowired private DepotService service;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private DepotPositionRepository positionRepository;
    @Autowired private DepotTransactionRepository transactionRepository;

    private Account depot(BankAccess access) {
        Account depot = TestData.account(access, null, "Depot");
        depot.setAccountNumber("0123456789");
        depot.setAllowedJobs("HKWDU,HKWPD");
        return accountRepository.save(depot);
    }

    private DepotPosition position(Account account, LocalDate date, String name, String value, String currency) {
        DepotPosition p = new DepotPosition();
        p.setAccount(account);
        p.setSnapshotDate(date);
        p.setName(name);
        p.setIsin("XX0000000001");
        p.setQuantity(BigDecimal.ONE);
        p.setQuantityUnit(QuantityUnit.NOMINAL);
        p.setMarketValue(new BigDecimal(value));
        p.setValueCurrency(currency);
        return positionRepository.save(p);
    }

    @Test
    void nurDepotsStichtageNeuesteZuerstUndBestandJeTag() {
        BankAccess access = accessRepository.save(TestData.access("Testbank"));
        accountRepository.save(TestData.account(access, TestData.IBAN_GIRO, "Girokonto"));
        Account depot = depot(access);
        position(depot, DAY.minusDays(1), "Alt", "10.00", "EUR");
        position(depot, DAY, "B", "20.00", "EUR");
        position(depot, DAY, "A", "5.00", "USD");
        DepotTransaction t = new DepotTransaction();
        t.setAccount(depot);
        t.setTradeDate(DAY);
        t.setQuantity(new BigDecimal("-2"));
        t.setCancelled(true);
        t.setFingerprint("f1");
        transactionRepository.save(t);

        assertThat(service.depots()).extracting(AccountView::id).containsExactly(depot.getId());
        assertThat(service.snapshotDates(depot.getId())).containsExactly(DAY, DAY.minusDays(1));
        List<DepotPositionRow> rows = service.positions(depot.getId(), DAY);
        assertThat(rows).extracting(DepotPositionRow::name).containsExactly("A", "B");
        assertThat(rows.getFirst().nominal()).isTrue();
        assertThat(DepotService.totalsByCurrency(rows)).containsExactly(
                Map.entry("EUR", new BigDecimal("20.00")), Map.entry("USD", new BigDecimal("5.00")));
        assertThat(service.transactions(depot.getId())).singleElement()
                .satisfies(row -> assertThat(row.cancelled()).isTrue());
    }
}
