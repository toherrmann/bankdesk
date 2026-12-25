package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Psd2PsuType;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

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
    @MockitoBean private de.bankdesk.bank.psd2.Psd2Connector psd2;
    @MockitoBean private Psd2KeyStore keys;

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

    private static char[] pem() {
        return "-----BEGIN PRIVATE KEY-----\nabc\n-----END PRIVATE KEY-----\n".toCharArray();
    }

    @Test
    void psd2ZugangAnlegenSpeichertSchluesselImSchluesselbund() {
        org.mockito.Mockito.when(keys.isAvailable()).thenReturn(true);
        char[] key = pem();

        BankAccess saved = service.savePsd2(null, BankAccessForm.psd2(" ING Geschäft ", "app-9",
                BankAccessForm.DEFAULT_REDIRECT_URL, "ING", key));

        verify(keys).save(org.mockito.ArgumentMatchers.eq("app-9"), any());
        assertThat(key).containsOnly('\0');
        BankAccess reloaded = accessRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getAccessType()).isEqualTo(AccessType.PSD2);
        assertThat(reloaded.getName()).isEqualTo("ING Geschäft");
        assertThat(reloaded.getPsd2AspspName()).isEqualTo("ING");
        assertThat(reloaded.getPsd2AspspCountry()).isEqualTo("DE");
        assertThat(reloaded.getBankCode()).isNull();
    }

    @Test
    void psd2ZugangSpeichertLandUndKontoart() {
        org.mockito.Mockito.when(keys.isAvailable()).thenReturn(true);

        BankAccess saved = service.savePsd2(null, BankAccessForm.psd2("PayPal", "app-9",
                BankAccessForm.DEFAULT_REDIRECT_URL, " de ", "PayPal", Psd2PsuType.PERSONAL, pem()));

        BankAccess reloaded = accessRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getPsd2AspspCountry()).isEqualTo("DE");
        assertThat(reloaded.getPsd2PsuType()).isEqualTo(Psd2PsuType.PERSONAL);
    }

    @Test
    void psd2ZugangBrauchtLandUndKontoart() {
        assertThat(service.validate(BankAccessForm.psd2("PayPal", "app-9", BankAccessForm.DEFAULT_REDIRECT_URL,
                "Deutschland", "PayPal", null, pem()))).contains("Bitte das Land der Bank auswählen.",
                "Bitte die Kontoart (privat oder geschäftlich) auswählen.");
    }

    @Test
    void andereKontoartVerwirftDieFreigabe() {
        BankAccess access = psd2Access();
        access.setPsd2AspspName("PayPal");
        access.setPsd2PsuType(Psd2PsuType.BUSINESS);
        accessRepository.save(access);

        service.savePsd2(access.getId(), BankAccessForm.psd2("PayPal", "app-123",
                BankAccessForm.DEFAULT_REDIRECT_URL, "DE", "PayPal", Psd2PsuType.PERSONAL, null));

        BankAccess reloaded = accessRepository.findById(access.getId()).orElseThrow();
        assertThat(reloaded.getPsd2SessionId()).isNull();
        assertThat(reloaded.getPsd2PsuType()).isEqualTo(Psd2PsuType.PERSONAL);
    }

    @Test
    void bankenlisteJeLandMitKontoarten() {
        org.mockito.Mockito.when(psd2.aspsps(any(), org.mockito.ArgumentMatchers.eq("AT"))).thenReturn(List.of(
                new Psd2Connector.Aspsp("Erste Bank", "AT", null, java.util.Set.of("personal")),
                new Psd2Connector.Aspsp("Bank Austria", "AT", null, java.util.Set.of("personal", "business", "x")),
                new Psd2Connector.Aspsp("Erste Bank", "AT", null)));

        List<BankAccessService.Psd2Bank> banks = service.psd2Banks("app-9", pem(), "at");

        assertThat(banks).extracting(BankAccessService.Psd2Bank::name).containsExactly("Bank Austria", "Erste Bank");
        assertThat(banks.get(0).psuTypes()).containsExactlyInAnyOrder(Psd2PsuType.PERSONAL, Psd2PsuType.BUSINESS);
        assertThat(banks.get(1).psuTypes()).containsExactly(Psd2PsuType.PERSONAL);
    }

    @Test
    void neuerPsd2ZugangBrauchtSchluessel() {
        assertThat(service.validate(BankAccessForm.psd2("ING", "app-9", BankAccessForm.DEFAULT_REDIRECT_URL,
                "ING", null))).contains("Bitte den privaten Schlüssel (.pem) laden.");
        assertThat(service.validate(BankAccessForm.psd2("ING", "app-9", "http://localhost/cb", "",
                "kein pem".toCharArray()))).contains("Die Redirect-URL muss eine gültige https-Adresse sein.",
                "Bitte die Bank auswählen.", "Die Schlüsseldatei ist keine PEM-Datei.");
    }

    @Test
    void psd2ZugangUmbenennenOhneNeuenSchluesselBehaeltFreigabe() {
        BankAccess access = psd2Access();
        access.setPsd2AspspName("ING");
        accessRepository.save(access);

        service.savePsd2(access.getId(), BankAccessForm.psd2("ING neu", "app-123",
                BankAccessForm.DEFAULT_REDIRECT_URL, "ING", null));

        BankAccess reloaded = accessRepository.findById(access.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("ING neu");
        assertThat(reloaded.getPsd2SessionId()).isEqualTo("sess-1");
        verify(keys, never()).save(anyString(), any());
    }

    @Test
    void andereApplicationVerwirftDieFreigabe() {
        org.mockito.Mockito.when(keys.isAvailable()).thenReturn(true);
        BankAccess access = psd2Access();
        access.setPsd2AspspName("ING");
        accessRepository.save(access);

        service.savePsd2(access.getId(), BankAccessForm.psd2("ING", "app-neu",
                BankAccessForm.DEFAULT_REDIRECT_URL, "ING", pem()));

        BankAccess reloaded = accessRepository.findById(access.getId()).orElseThrow();
        assertThat(reloaded.getPsd2SessionId()).isNull();
        assertThat(reloaded.getPsd2ApplicationId()).isEqualTo("app-neu");
    }

    /** Ohne Test-Transaktion: das Aufräumen läuft erst nach dem Commit. */
    @Test
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void geloeschterPsd2ZugangBeendetSessionUndLoeschtSchluessel() {
        BankAccess access = psd2Access();
        org.mockito.Mockito.when(keys.load("app-123")).thenAnswer(i -> java.util.Optional.of(pem()));

        service.delete(access.getId());

        verify(psd2, org.mockito.Mockito.timeout(2000)).deleteSession(any(), org.mockito.ArgumentMatchers.eq("sess-1"));
        verify(keys, org.mockito.Mockito.timeout(2000)).delete("app-123");
    }

    @Test
    void redirectUrlAufLocalhostBrauchtPortAb1024() {
        assertThat(service.validate(BankAccessForm.psd2("ING", "app-9", "https://localhost/cb", "ING", pem())))
                .anyMatch(e -> e.contains("Port von 1024"));
        assertThat(service.validate(BankAccessForm.psd2("ING", "app-9", "https://localhost:80/cb", "ING", pem())))
                .anyMatch(e -> e.contains("Port von 1024"));
        assertThat(service.validate(BankAccessForm.psd2("ING", "app-9", "https://localhost:99999/cb", "ING", pem())))
                .anyMatch(e -> e.contains("Port von 1024 bis 65535"));
        assertThat(service.validate(BankAccessForm.psd2("ING", "app-9", "https://localhost:8765/cb", "ING", pem())))
                .noneMatch(e -> e.contains("Port"));
    }

    @Test
    void amazonZugangNurMitNamenOhneLokaleDaten() {
        assertThat(service.validate(null, BankAccessForm.amazon(" "))).containsExactly("Bitte einen Namen eingeben.");

        BankAccess saved = service.save(null, BankAccessForm.amazon(" Amazon "));
        service.save(saved.getId(), BankAccessForm.amazon("Amazon privat"));
        service.resetLocalData(saved.getId());
        service.forgetPin(saved.getId());
        service.delete(saved.getId());

        assertThat(saved.getAccessType()).isEqualTo(de.bankdesk.domain.AccessType.AMAZON);
        assertThat(saved.getBankCode()).isNull();
        assertThat(accessRepository.findById(saved.getId())).isEmpty();
        verify(connector, never()).deleteLocalData(any(), any());
    }

    @Test
    void zugangsartLaesstSichNichtAendern() {
        BankAccess fints = service.save(null, validForm());

        assertThatThrownBy(() -> service.save(fints.getId(), BankAccessForm.amazon("Amazon")))
                .isInstanceOf(IllegalStateException.class);
    }
}
