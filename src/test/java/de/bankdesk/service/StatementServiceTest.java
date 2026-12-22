package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.AccountStatements;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.StatementData;
import de.bankdesk.bank.StatementRequest;
import de.bankdesk.bank.StatementsResult;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.AccountStatement;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.AccountStatementRepository;
import de.bankdesk.repo.BankAccessRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Kontoauszüge: Archiv in einem temporären Ordner, Bank als Mockito-Mock. Testdaten sind keine echten Auszüge. */
@DataJpaTest
@Import({StatementService.class, PinService.class, FixedClockConfig.class, StatementServiceTest.ArchiveConfig.class})
class StatementServiceTest {

    @TestConfiguration
    static class ArchiveConfig {
        @Bean
        StatementArchive statementArchive() throws IOException {
            return new StatementArchive(Files.createTempDirectory("bankdesk-kontoauszuege").toString());
        }
    }

    @Autowired private StatementService service;
    @Autowired private StatementArchive archive;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @MockitoSpyBean private AccountStatementRepository statementRepository;
    @MockitoBean private BankConnector connector;
    @MockitoBean private PinStore pinStore;

    private Account giro;
    private Account savings;

    @BeforeEach
    void setUp() throws IOException {
        // Der Spring-Kontext (und damit der Archivordner) bleibt über die Tests erhalten, die Datenbank nicht.
        try (Stream<Path> files = Files.walk(archive.root())) {
            for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (!file.equals(archive.root())) {
                    Files.delete(file);
                }
            }
        }
        BankAccess access = accessRepository.save(TestData.access("Testbank"));
        giro = accountRepository.save(TestData.account(access, IBAN_GIRO, "Girokonto"));
        Account other = TestData.account(access, IBAN_TAGESGELD, "Tagesgeld");
        other.setAllowedJobs(String.join(",", BankJobs.BALANCE, BankJobs.BOOKINGS));
        savings = accountRepository.save(other);
    }

    private static PinEntry pin() {
        return new PinEntry("geheim".toCharArray(), false);
    }

    private static byte[] pdf(String text) {
        return ("%PDF-1.4\n" + text + "\n%%EOF\n").getBytes(StandardCharsets.ISO_8859_1);
    }

    private static StatementData statement(int number, String receipt) {
        LocalDate start = LocalDate.of(2026, number, 1);
        return new StatementData(2026, number, start, start.withDayOfMonth(start.lengthOfMonth()),
                start.plusMonths(1), "auszug.pdf", pdf("Auszug " + number),
                receipt == null ? null : receipt.getBytes(StandardCharsets.ISO_8859_1));
    }

    private void bankDelivers(List<StatementData> statements, List<byte[]> confirmed) {
        when(connector.fetchStatements(any(), any(), eq(IBAN_GIRO), anyList()))
                .thenReturn(new StatementsResult(statements, confirmed, List.of(), "921"));
    }

    private List<Path> archivedFiles() throws IOException {
        try (Stream<Path> files = Files.walk(archive.root())) {
            return files.filter(Files::isRegularFile).toList();
        }
    }

    private static final String IBAN_BUSINESS = "DE84123456780000654321";

    @Test
    void alleKontenDesZugangsInEinemAufruf() throws IOException {
        Account business = accountRepository.save(TestData.account(giro.getBankAccess(), IBAN_BUSINESS, "Geschäft"));
        when(connector.fetchStatements(any(), any(), anyList())).thenAnswer(call -> {
            List<StatementRequest> requests = call.getArgument(2);
            return requests.stream().map(request -> request.iban().equals(IBAN_GIRO)
                    ? AccountStatements.ok(IBAN_GIRO, new StatementsResult(List.of(statement(10, null)), List.of(),
                    List.of(), "921"))
                    : AccountStatements.failed(request.iban(), "Bank meldet 9010")).toList();
        });

        AccessFetchOutcome<StatementsFetchOutcome> outcome = service.fetchAll(giro.getBankAccess().getId(), pin());

        // Tagesgeld erlaubt keine Kontoauszüge und wird nicht angefragt; ein Aufruf für die beiden anderen
        ArgumentCaptor<List<StatementRequest>> sent = ArgumentCaptor.captor();
        verify(connector).fetchStatements(any(), any(), sent.capture());
        assertThat(sent.getValue()).extracting(StatementRequest::iban)
                .containsExactlyInAnyOrder(IBAN_GIRO, IBAN_BUSINESS);
        assertThat(outcome.accounts()).hasSize(2);
        assertThat(outcome.failures()).isEqualTo(1);
        AccessFetchOutcome.AccountResult<StatementsFetchOutcome> giroResult = outcome.accounts().stream()
                .filter(r -> r.account().id() == giro.getId()).findFirst().orElseThrow();
        assertThat(giroResult.outcome().added()).isEqualTo(1);
        AccessFetchOutcome.AccountResult<StatementsFetchOutcome> businessResult = outcome.accounts().stream()
                .filter(r -> r.account().id() == business.getId()).findFirst().orElseThrow();
        assertThat(businessResult.error()).isEqualTo("Bank meldet 9010");
        assertThat(service.statements(giro.getId()).orElseThrow().statements()).hasSize(1);
        assertThat(service.statements(business.getId()).orElseThrow().statements()).isEmpty();
        assertThat(archivedFiles()).hasSize(1);
    }

    @Test
    void alleAbrufenOhnePassendesKontoOhneBank() {
        accountRepository.delete(giro);

        AccessFetchOutcome<StatementsFetchOutcome> outcome = service.fetchAll(savings.getBankAccess().getId(), pin());

        assertThat(outcome.accounts()).isEmpty();
        verifyNoInteractions(connector);
    }

    @Test
    void abrufArchiviertPdfUndZeile() throws IOException {
        bankDelivers(List.of(statement(10, null), statement(11, null)), List.of());

        StatementsFetchOutcome outcome = service.fetch(giro.getId(), pin());

        assertThat(outcome.added()).isEqualTo(2);
        assertThat(outcome.duplicates()).isZero();
        StatementsView view = service.statements(giro.getId()).orElseThrow();
        assertThat(view.fetchedAt()).isNotNull();
        assertThat(view.statements()).extracting(StatementRow::label).containsExactly("11/2026", "10/2026");
        StatementRow newest = view.statements().getFirst();
        assertThat(newest.filePath()).isEqualTo(IBAN_GIRO + "/2026/Kontoauszug_" + IBAN_GIRO + "_2026-011.pdf");
        assertThat(Files.readAllBytes(service.file(newest.id()))).isEqualTo(pdf("Auszug 11"));
        assertThat(archivedFiles()).hasSize(2);
        assertThat(accessRepository.findById(giro.getBankAccess().getId()).orElseThrow().getTanMethod())
                .isEqualTo("921");
    }

    @Test
    void erneuterAbrufSpeichertKeineDuplikate() throws IOException {
        bankDelivers(List.of(statement(10, null)), List.of());
        service.fetch(giro.getId(), pin());

        bankDelivers(List.of(statement(10, null), statement(11, null), statement(11, null)), List.of());
        StatementsFetchOutcome outcome = service.fetch(giro.getId(), pin());

        assertThat(outcome.added()).isEqualTo(1);
        assertThat(outcome.duplicates()).isEqualTo(2);
        assertThat(service.statements(giro.getId()).orElseThrow().statements()).hasSize(2);
        assertThat(archivedFiles()).hasSize(2);
    }

    @Test
    void quittungWirdGemerktBeimNaechstenAbrufGesendetUndDannGeleert() {
        bankDelivers(List.of(statement(10, "Q10")), List.of());
        service.fetch(giro.getId(), pin());
        assertThat(service.statements(giro.getId()).orElseThrow().statements().getFirst().receiptPending()).isTrue();

        byte[] q10 = "Q10".getBytes(StandardCharsets.ISO_8859_1);
        bankDelivers(List.of(), List.of(q10));
        StatementsFetchOutcome outcome = service.fetch(giro.getId(), pin());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<byte[]>> sent = ArgumentCaptor.forClass(List.class);
        verify(connector, org.mockito.Mockito.times(2)).fetchStatements(any(), any(), eq(IBAN_GIRO), sent.capture());
        assertThat(sent.getAllValues().get(0)).isEmpty();
        assertThat(sent.getAllValues().get(1)).containsExactly(q10);
        assertThat(outcome.confirmedReceipts()).isEqualTo(1);
        assertThat(service.statements(giro.getId()).orElseThrow().statements().getFirst().receiptPending()).isFalse();
    }

    @Test
    void quittungenAusDemselbenAbrufSindErledigt() {
        // Wie die Commerzbank in mehreren Durchgängen einer Sitzung: Auszüge 10 und 11 geliefert und schon quittiert.
        byte[] q10 = "Q10".getBytes(StandardCharsets.ISO_8859_1);
        byte[] q11 = "Q11".getBytes(StandardCharsets.ISO_8859_1);
        bankDelivers(List.of(statement(10, "Q10"), statement(11, "Q11")), List.of(q10, q11));

        StatementsFetchOutcome outcome = service.fetch(giro.getId(), pin());

        assertThat(outcome.added()).isEqualTo(2);
        assertThat(service.statements(giro.getId()).orElseThrow().statements())
                .noneMatch(StatementRow::receiptPending);
    }

    @Test
    void abgelehnteQuittungBleibtOffen() {
        bankDelivers(List.of(statement(10, "Q10")), List.of());
        service.fetch(giro.getId(), pin());

        bankDelivers(List.of(statement(10, "Q10")), List.of());
        service.fetch(giro.getId(), pin());

        assertThat(service.statements(giro.getId()).orElseThrow().statements()).singleElement()
                .satisfies(row -> assertThat(row.receiptPending()).isTrue());
    }

    @Test
    void scheitertDasSpeichernBleibtKeineDateiZurueck() throws IOException {
        bankDelivers(List.of(statement(10, null), statement(11, null)), List.of());
        doThrow(new IllegalStateException("Datenbank voll")).when(statementRepository)
                .save(argThat((AccountStatement entity) -> entity.getStatementNumber() == 11));

        assertThatThrownBy(() -> service.fetch(giro.getId(), pin())).hasMessage("Datenbank voll");

        assertThat(archivedFiles()).isEmpty();
    }

    @Test
    void gleicherNameMitAnderemInhaltWirdNichtUeberschrieben() throws IOException {
        bankDelivers(List.of(statement(10, null)), List.of());
        service.fetch(giro.getId(), pin());
        StatementData corrected = new StatementData(2026, 10, null, null, null, null, pdf("Auszug 10 korrigiert"),
                null);
        bankDelivers(List.of(corrected), List.of());

        service.fetch(giro.getId(), pin());

        assertThat(archivedFiles()).hasSize(2);
        assertThat(service.statements(giro.getId()).orElseThrow().statements())
                .extracting(StatementRow::filePath).doesNotHaveDuplicates();
    }

    @Test
    void kontoOhneRechtOderPsd2WirdAbgelehnt() {
        assertThat(service.accounts()).extracting(AccountView::id).containsExactly(giro.getId());
        assertThatThrownBy(() -> service.fetch(savings.getId(), pin())).hasMessage(StatementService.NO_STATEMENTS);

        BankAccess psd2 = TestData.access("PSD2-Bank");
        psd2.setAccessType(AccessType.PSD2);
        psd2 = accessRepository.save(psd2);
        Account account = accountRepository.save(TestData.account(psd2, "DE02120300000000202051", "Giro"));
        assertThat(service.accounts()).extracting(AccountView::id).doesNotContain(account.getId());
        assertThatThrownBy(() -> service.fetch(account.getId(), pin())).hasMessage(StatementService.NO_STATEMENTS);
        verifyNoInteractions(connector);
    }

    @Test
    void fehlendeDateiWirdGemeldet() throws IOException {
        bankDelivers(List.of(statement(10, null)), List.of());
        service.fetch(giro.getId(), pin());
        long id = service.statements(giro.getId()).orElseThrow().statements().getFirst().id();
        Files.delete(service.file(id));

        assertThatThrownBy(() -> service.file(id)).hasMessageStartingWith("Die Datei des Kontoauszugs fehlt");
    }
}
