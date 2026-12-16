package de.bankdesk.service;

import java.time.LocalDate;
import java.util.Optional;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.TestData;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.TransferOrder;
import de.bankdesk.bank.TransferResult;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Transfer;
import de.bankdesk.domain.TransferStatus;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.TransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.service.FixedClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DataJpaTest
@Import({TransferService.class, PinService.class, FixedClockConfig.class})
class TransferServiceTest {

    private static final String RECIPIENT_IBAN = "DE89 3704 0044 0532 0130 00";

    @Autowired private TransferService service;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private TransferRepository transferRepository;
    @MockitoBean private BankConnector connector;
    @MockitoBean private PinStore pinStore;

    private Account account;

    @BeforeEach
    void setUp() {
        BankAccess access = accessRepository.save(TestData.access("Testbank"));
        Account giro = TestData.account(access, IBAN_GIRO, "Girokonto");
        giro.setOwnerName("Erika Mustermann");
        account = accountRepository.save(giro);
    }

    private TransferForm form(String name, String iban, String bic, String amount, String purpose) {
        return new TransferForm(account.getId(), name, iban, bic, amount, purpose, null);
    }

    private TransferForm validForm() {
        return form("Max Mustermann", RECIPIENT_IBAN, "", "1.234,50", "Rechnung 4711");
    }

    @Test
    void bereitetGueltigeUeberweisungVor() {
        TransferPreview preview = service.prepare(validForm());

        assertThat(preview.accountId()).isEqualTo(account.getId());
        assertThat(preview.accountName()).isEqualTo("Girokonto");
        assertThat(preview.sourceIban()).isEqualTo(IBAN_GIRO);
        assertThat(preview.ownerName()).isEqualTo("Erika Mustermann");
        assertThat(preview.recipientName()).isEqualTo("Max Mustermann");
        assertThat(preview.recipientIban()).isEqualTo("DE89370400440532013000");
        assertThat(preview.recipientBic()).isNull();
        assertThat(preview.amount()).isEqualByComparingTo("1234.50");
        assertThat(preview.currency()).isEqualTo("EUR");
        assertThat(preview.purpose()).isEqualTo("Rechnung 4711");
        assertThat(preview.executionDate()).isNull();
    }

    @Test
    void meldetAlleFehlerGemeinsam() {
        assertThatThrownBy(() -> service.prepare(form(" ", "DE00 1234", "XYZ", "0", "")))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors()).containsExactly(
                        "Bitte den Namen des Empfängers eingeben.",
                        "Die IBAN ist ungültig (Länge oder Prüfziffer stimmt nicht).",
                        "Die BIC ist ungültig (8 oder 11 Zeichen).",
                        "Der Betrag muss größer als 0 sein."));
    }

    @Test
    void pruefIbanPruefsumme() {
        assertThatThrownBy(() -> service.prepare(form("Max", "DE88 3704 0044 0532 0130 00", "", "1", "")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("IBAN ist ungültig");
    }

    @Test
    void pruefBetrag() {
        assertThatThrownBy(() -> service.prepare(form("Max", RECIPIENT_IBAN, "", "1,234", "")))
                .hasMessageContaining("Der Betrag ist ungültig");
        assertThatThrownBy(() -> service.prepare(form("Max", RECIPIENT_IBAN, "", "-5", "")))
                .hasMessageContaining("größer als 0");
        assertThatThrownBy(() -> service.prepare(form("Max", RECIPIENT_IBAN, "", "1000000000", "")))
                .hasMessageContaining("zu hoch");
    }

    @Test
    void pruefLaengenUndZeichensatz() {
        assertThatThrownBy(() -> service.prepare(form("M".repeat(71), RECIPIENT_IBAN, "", "1", "")))
                .hasMessageContaining("höchstens 70 Zeichen");
        assertThatThrownBy(() -> service.prepare(form("Max", RECIPIENT_IBAN, "", "1", "x".repeat(141))))
                .hasMessageContaining("höchstens 140 Zeichen");
        assertThatThrownBy(() -> service.prepare(form("Max", RECIPIENT_IBAN, "", "1", "Danke 😀")))
                .hasMessageContaining("nicht erlaubte Zeichen");
        assertThat(service.prepare(form("Jürgen Groß & Söhne", RECIPIENT_IBAN, "cobadeffxxx", "1", "Rg. 12/3 (Nov.)"))
                .recipientBic()).isEqualTo("COBADEFFXXX");
    }

    @Test
    void terminMussInDerZukunftLiegen() {
        TransferForm today = new TransferForm(account.getId(), "Max", RECIPIENT_IBAN, "", "1", "", TODAY);
        TransferForm tomorrow = new TransferForm(account.getId(), "Max", RECIPIENT_IBAN, "", "1", "", TODAY.plusDays(1));

        assertThatThrownBy(() -> service.prepare(today)).hasMessageContaining("Termin");
        assertThat(service.prepare(tomorrow).executionDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void unbekanntesKontoWirdAbgelehnt() {
        TransferForm form = new TransferForm(-1L, "Max", RECIPIENT_IBAN, "", "1", "", null);
        assertThatThrownBy(() -> service.prepare(form)).hasMessageContaining("Auftraggeberkonto");
        TransferForm none = new TransferForm(null, "Max", RECIPIENT_IBAN, "", "1", "", null);
        assertThatThrownBy(() -> service.prepare(none)).hasMessageContaining("Auftraggeberkonto");
    }

    @Test
    void fuehrtUeberweisungAusUndProtokolliert() {
        AtomicReference<TransferOrder> order = new AtomicReference<>();
        when(connector.transfer(any(), any(), any())).thenAnswer(inv -> {
            order.set(inv.getArgument(2));
            return new TransferResult("Auftrag ausgeführt.", null);
        });
        char[] pin = "geheim".toCharArray();

        TransferOutcome outcome = service.execute(service.prepare(validForm()), new PinEntry(pin, false));

        assertThat(outcome.status()).isEqualTo(TransferStatus.GESENDET);
        assertThat(outcome.message()).isEqualTo("Auftrag ausgeführt.");
        assertThat(pin).containsOnly('\0');
        assertThat(order.get().sourceIban()).isEqualTo(IBAN_GIRO);
        assertThat(order.get().sourceOwnerName()).isEqualTo("Erika Mustermann");
        assertThat(order.get().recipientIban()).isEqualTo("DE89370400440532013000");
        assertThat(order.get().amount()).isEqualByComparingTo("1234.50");
        Transfer stored = transferRepository.findById(outcome.transferId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(TransferStatus.GESENDET);
        assertThat(stored.getExecutedAt()).isNotNull();
        assertThat(stored.getBankMessage()).isEqualTo("Auftrag ausgeführt.");
    }

    private TransferForm instantForm(LocalDate date) {
        return new TransferForm(account.getId(), "Max Mustermann", RECIPIENT_IBAN, "", "10,00", "Test", date, true);
    }

    private void allowJobs(String jobs) {
        account.setAllowedJobs(jobs);
        account = accountRepository.save(account);
    }

    @Test
    void echtzeitueberweisungLandetImAuftragUndProtokoll() {
        allowJobs("HKCCS,HKIPZ,HKSAL");
        AtomicReference<TransferOrder> order = new AtomicReference<>();
        when(connector.transfer(any(), any(), any())).thenAnswer(inv -> {
            order.set(inv.getArgument(2));
            return new TransferResult("Ausgeführt.", null);
        });

        TransferPreview preview = service.prepare(instantForm(null));
        TransferOutcome outcome = service.execute(preview, new PinEntry("geheim".toCharArray(), false));

        assertThat(preview.instant()).isTrue();
        assertThat(order.get().instant()).isTrue();
        assertThat(transferRepository.findById(outcome.transferId()).orElseThrow().isInstant()).isTrue();
    }

    @Test
    void echtzeitNurOhneTermin() {
        assertThatThrownBy(() -> service.prepare(instantForm(TODAY.plusDays(3))))
                .hasMessageContaining("Echtzeitüberweisungen sind nur ohne Termin möglich.");
    }

    @Test
    void echtzeitNurWennFreigeschaltetUnbekanntIstErlaubt() {
        assertThat(service.prepare(instantForm(null)).instant()).as("Freigaben unbekannt").isTrue();

        allowJobs("HKCCS,HKSAL");
        assertThatThrownBy(() -> service.prepare(instantForm(null)))
                .hasMessageContaining("keine Echtzeitüberweisung");
        assertThat(service.prepare(validForm()).instant()).isFalse();
    }

    @Test
    void kontoOhneUeberweisungsrechtWirdAbgelehnt() {
        allowJobs("HKKAZ,HKSAL");

        assertThatThrownBy(() -> service.prepare(validForm()))
                .isInstanceOfSatisfying(ValidationException.class,
                        e -> assertThat(e.errors()).contains(TransferService.NO_TRANSFER));
    }

    @Test
    void abbruchDurchBenutzerWirdProtokolliert() {
        when(connector.transfer(any(), any(), any())).thenThrow(new UserCancelledException());
        char[] pin = "geheim".toCharArray();
        TransferPreview preview = service.prepare(validForm());

        assertThatThrownBy(() -> service.execute(preview, new PinEntry(pin, false))).isInstanceOf(UserCancelledException.class);

        assertThat(pin).containsOnly('\0');
        assertThat(transferRepository.findAll()).singleElement()
                .extracting(Transfer::getStatus).isEqualTo(TransferStatus.ABGEBROCHEN);
    }

    @Test
    void fehlerDerBankWirdProtokolliert() {
        when(connector.transfer(any(), any(), any())).thenThrow(new IllegalStateException("Deckung fehlt"));
        TransferPreview preview = service.prepare(validForm());

        assertThatThrownBy(() -> service.execute(preview, new PinEntry("1".toCharArray(), false)))
                .hasMessageContaining("Deckung fehlt");

        Transfer stored = transferRepository.findAll().getFirst();
        assertThat(stored.getStatus()).isEqualTo(TransferStatus.FEHLGESCHLAGEN);
        assertThat(stored.getBankMessage()).contains("Deckung fehlt");
    }

    @Test
    void vorbereitenSpeichertNochNichts() {
        service.prepare(validForm());

        assertThat(transferRepository.count()).isZero();
        verifyNoInteractions(connector);
    }

    // ---- gespeicherte PIN ----------------------------------------------------------------

    @Test
    void ohneGespeichertePinWirdNichtsProtokolliert() {
        when(pinStore.load(anyString(), anyString())).thenReturn(Optional.empty());
        TransferPreview preview = service.prepare(validForm());

        assertThatThrownBy(() -> service.execute(preview, PinEntry.stored()))
                .isInstanceOf(PinRequiredException.class);

        verifyNoInteractions(connector);
        assertThat(transferRepository.count()).isZero();
    }

    @Test
    void abgelehntePinWirdProtokolliertUndGeloescht() {
        when(pinStore.load(anyString(), anyString())).thenReturn(Optional.of("alt".toCharArray()));
        when(connector.transfer(any(), any(), any())).thenThrow(new WrongPinException("Bank: PIN falsch."));
        TransferPreview preview = service.prepare(validForm());

        assertThatThrownBy(() -> service.execute(preview, PinEntry.stored()))
                .isInstanceOf(WrongPinException.class)
                .hasMessageContaining("gespeicherte PIN wurde abgelehnt");

        verify(pinStore).delete(TestData.BLZ, "testuser");
        Transfer stored = transferRepository.findAll().getFirst();
        assertThat(stored.getStatus()).isEqualTo(TransferStatus.FEHLGESCHLAGEN);
        assertThat(stored.getBankMessage()).isEqualTo("PIN abgelehnt.");
    }

    @Test
    void speichertDiePinNachGesendeterUeberweisung() {
        when(connector.transfer(any(), any(), any())).thenReturn(new TransferResult("Auftrag ausgeführt.", null));

        TransferOutcome outcome = service.execute(service.prepare(validForm()),
                new PinEntry("neu".toCharArray(), true));

        verify(pinStore).save(eq(TestData.BLZ), eq("testuser"), any());
        assertThat(outcome.pinWarning()).isNull();
    }

    @Test
    void terminNurWennDieBankTerminueberweisungenErlaubt() {
        account.setAllowedJobs(String.join(",", de.bankdesk.bank.BankJobs.TRANSFER));
        accountRepository.save(account);
        TransferForm withDate = new TransferForm(account.getId(), "Max Mustermann", RECIPIENT_IBAN, "", "10,00", "",
                TODAY.plusDays(3));

        assertThatThrownBy(() -> service.prepare(withDate))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors())
                        .containsExactly("Für dieses Konto erlaubt die Bank keine Terminüberweisung."));

        account.setAllowedJobs(String.join(",", de.bankdesk.bank.BankJobs.TRANSFER,
                de.bankdesk.bank.BankJobs.SCHEDULED_TRANSFER));
        accountRepository.save(account);
        assertThat(service.prepare(withDate).executionDate()).isEqualTo(TODAY.plusDays(3));
    }
}
