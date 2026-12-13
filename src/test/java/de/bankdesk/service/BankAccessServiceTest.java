package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@DataJpaTest
@Import(BankAccessService.class)
class BankAccessServiceTest {

    @Autowired private BankAccessService service;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @MockitoBean private BankConnector connector;
    @MockitoBean private PinService pins;

    private static BankAccessForm validForm() {
        return new BankAccessForm(" Testbank ", "123 456 78", " kunde1 ", " https://fints.example.invalid/fints ");
    }

    @Test
    void validiertPflichtfelder() {
        assertThat(service.validate(new BankAccessForm("", "", "", "")))
                .containsExactly(
                        "Bitte einen Namen eingeben.",
                        "Die BLZ muss aus genau 8 Ziffern bestehen.",
                        "Bitte die Benutzerkennung eingeben.",
                        "Die FinTS-URL muss mit https:// beginnen.");
        assertThat(service.validate(new BankAccessForm("A", "1234567", "u", "http://x"))).hasSize(2);
        assertThat(service.validate(new BankAccessForm("A", "12345678", "u", "https://"))).containsExactly(
                "Die FinTS-URL ist ungültig.");
        assertThat(service.validate(validForm())).isEmpty();
    }

    @Test
    void speichertNeuenZugangNormalisiert() {
        BankAccess saved = service.save(null, validForm());

        BankAccess loaded = accessRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getName()).isEqualTo("Testbank");
        assertThat(loaded.getBankCode()).isEqualTo("12345678");
        assertThat(loaded.getUserId()).isEqualTo("kunde1");
        assertThat(loaded.getFintsUrl()).isEqualTo("https://fints.example.invalid/fints");
    }

    @Test
    void ungueltigeEingabenWerdenNichtGespeichert() {
        assertThatThrownBy(() -> service.save(null, new BankAccessForm("", "1", "", "")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Bitte einen Namen eingeben.");
        assertThat(accessRepository.count()).isZero();
    }

    @Test
    void aendertBestehendenZugang() {
        BankAccess saved = service.save(null, validForm());

        service.save(saved.getId(), new BankAccessForm("Neu", "87654321", "kunde2", "https://neu.example.invalid"));

        BankAccess loaded = accessRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getName()).isEqualTo("Neu");
        assertThat(loaded.getBankCode()).isEqualTo("87654321");
        assertThat(accessRepository.count()).isEqualTo(1);
        // Die gespeicherte PIN gehörte zu den alten Zugangsdaten.
        verify(pins).forgetLater("12345678", "kunde1");
    }

    @Test
    void behaeltDieGespeichertePinWennNurDerNameSichAendert() {
        BankAccess saved = service.save(null, validForm());

        service.save(saved.getId(), new BankAccessForm("Neu", "12345678", "kunde1", "https://neu.example.invalid"));

        verify(pins, never()).forgetLater(anyString(), anyString());
    }

    @Test
    void loeschtDieGespeichertePinAufWunsch() {
        BankAccess saved = service.save(null, validForm());

        service.forgetPin(saved.getId());

        verify(pins).forgetLater("12345678", "kunde1");
        assertThat(accessRepository.count()).isEqualTo(1);
    }

    @Test
    void loeschtZugangMitKontenUndLokalenBankdaten() {
        BankAccess saved = service.save(null, validForm());
        accountRepository.saveAndFlush(TestData.account(saved, TestData.IBAN_GIRO, "Giro"));

        service.delete(saved.getId());
        accessRepository.flush();

        assertThat(accessRepository.count()).isZero();
        assertThat(accountRepository.count()).isZero();
        verify(connector).deleteLocalData("12345678", "kunde1");
        verify(pins).forgetLater("12345678", "kunde1");
    }

    @Test
    void setztLokaleBankdatenZurueckOhneKontenZuLoeschen() {
        BankAccess saved = service.save(null, validForm());
        accountRepository.saveAndFlush(TestData.account(saved, TestData.IBAN_GIRO, "Giro"));

        service.resetLocalData(saved.getId());

        verify(connector).deleteLocalData("12345678", "kunde1");
        assertThat(accessRepository.count()).isEqualTo(1);
        assertThat(accountRepository.count()).isEqualTo(1);
    }

    @Test
    void listetZugaengeSortiert() {
        service.save(null, new BankAccessForm("B", "12345678", "u", "https://b.example.invalid"));
        service.save(null, new BankAccessForm("A", "12345678", "u", "https://a.example.invalid"));

        assertThat(service.findAll()).extracting(BankAccess::getName).containsExactly("A", "B");
    }

    private BankAccess psd2Access() {
        BankAccess access = new BankAccess();
        access.setName("ING Geschäft");
        access.setAccessType(AccessType.PSD2);
        access.setPsd2ApplicationId("app-123");
        access.setPsd2SessionId("sess-1");
        access.setPsd2ValidUntil(java.time.LocalDateTime.of(2027, 3, 1, 0, 0));
        return accessRepository.save(access);
    }

    @Test
    void psd2ZugangLoeschenOhnePassportUndPin() {
        BankAccess access = psd2Access();

        service.delete(access.getId());

        assertThat(accessRepository.findById(access.getId())).isEmpty();
        verifyNoInteractions(connector, pins);
    }

    @Test
    void psd2ZuruecksetzenVerwirftDieSession() {
        BankAccess access = psd2Access();

        service.resetLocalData(access.getId());

        BankAccess reloaded = accessRepository.findById(access.getId()).orElseThrow();
        assertThat(reloaded.getPsd2SessionId()).isNull();
        assertThat(reloaded.getPsd2ValidUntil()).isNull();
        verify(connector, never()).deleteLocalData(any(), any());
    }
}
