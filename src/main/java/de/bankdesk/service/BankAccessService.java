package de.bankdesk.service;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.BankAccessRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Bank-Zugänge anlegen, ändern, löschen. */
@Slf4j
@Service
public class BankAccessService {

    private final BankAccessRepository repository;
    private final BankConnector connector;
    private final PinService pins;

    public BankAccessService(BankAccessRepository repository, BankConnector connector, PinService pins) {
        this.repository = repository;
        this.connector = connector;
        this.pins = pins;
    }

    @Transactional(readOnly = true)
    public List<BankAccess> findAll() {
        return repository.findAllByOrderByNameAscIdAsc();
    }

    @Transactional(readOnly = true)
    public Optional<BankAccess> find(long id) {
        return repository.findById(id);
    }

    /** Prüft die Eingaben. Leere Liste = alles in Ordnung. */
    public List<String> validate(BankAccessForm form) {
        List<String> errors = new ArrayList<>();
        if (trim(form.name()).isEmpty()) {
            errors.add("Bitte einen Namen eingeben.");
        }
        if (!bankCode(form).matches("\\d{8}")) {
            errors.add("Die BLZ muss aus genau 8 Ziffern bestehen.");
        }
        if (trim(form.userId()).isEmpty()) {
            errors.add("Bitte die Benutzerkennung eingeben.");
        }
        String url = trim(form.fintsUrl());
        if (!url.startsWith("https://")) {
            errors.add("Die FinTS-URL muss mit https:// beginnen.");
        } else if (!hasHost(url)) {
            errors.add("Die FinTS-URL ist ungültig.");
        }
        return errors;
    }

    /** Legt einen Zugang an ({@code id == null}) oder ändert ihn. */
    @Transactional
    public BankAccess save(Long id, BankAccessForm form) {
        List<String> errors = validate(form);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
        BankAccess access = id == null ? new BankAccess()
                : repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
        if (access.isPsd2()) {
            // Das Formular kennt nur FinTS-Felder; PSD2-Zugänge werden anders eingerichtet.
            throw new IllegalStateException("PSD2-Zugänge lassen sich hier nicht bearbeiten.");
        }
        if (id != null && (!bankCode(form).equals(access.getBankCode())
                || !trim(form.userId()).equals(access.getUserId()))) {
            // Die gespeicherte PIN gehört zu den alten Zugangsdaten.
            pins.forgetLater(access.getBankCode(), access.getUserId());
        }
        access.setName(trim(form.name()));
        access.setBankCode(bankCode(form));
        access.setUserId(trim(form.userId()));
        access.setFintsUrl(trim(form.fintsUrl()));
        BankAccess saved = repository.save(access);
        log.info("Bank-Zugang {} {} (BLZ {}).", saved.getId(), id == null ? "angelegt" : "geändert", saved.getBankCode());
        return saved;
    }

    /** Löscht den Zugang samt Konten, Umsätzen, Überweisungsprotokoll, lokalen Bankdaten und gespeicherter PIN. */
    @Transactional
    public void delete(long id) {
        repository.findById(id).ifPresent(access -> {
            String bankCode = access.getBankCode();
            String userId = access.getUserId();
            boolean psd2 = access.isPsd2();
            repository.deleteWithDependentsById(id);
            if (!psd2) {
                connector.deleteLocalData(bankCode, userId);
                pins.forgetLater(bankCode, userId);
            }
            log.info("Bank-Zugang {} gelöscht.", id);
        });
    }

    /**
     * Löscht die lokal gespeicherten Bankdaten eines Zugangs (hbci4j-Passport), z. B. wenn sie
     * sich nach einer PIN-Änderung nicht mehr öffnen lassen. Konten und Umsätze bleiben erhalten;
     * beim nächsten Abruf werden die Bankdaten neu angelegt. Bei PSD2 wird die Session verworfen; der nächste Abruf
     * verlangt eine neue Freigabe.
     */
    @Transactional
    public void resetLocalData(long id) {
        BankAccess access = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
        if (access.isPsd2()) {
            access.setPsd2SessionId(null);
            access.setPsd2ValidUntil(null);
        } else {
            connector.deleteLocalData(access.getBankCode(), access.getUserId());
        }
        log.info("Lokale Bankdaten von Zugang {} zurückgesetzt.", id);
    }

    /** Kann eine PIN gespeichert werden (Schlüsselbund vorhanden)? */
    public boolean canStorePin() {
        return pins.isAvailable();
    }

    /** Löscht die gespeicherte PIN eines Zugangs (im Hintergrund); beim nächsten Abruf wird sie abgefragt. */
    @Transactional(readOnly = true)
    public void forgetPin(long id) {
        BankAccess access = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Zugang nicht gefunden."));
        if (access.isPsd2()) {
            return; // PSD2 kennt keine PIN
        }
        pins.forgetLater(access.getBankCode(), access.getUserId());
        log.info("Gespeicherte PIN von Zugang {} wird gelöscht.", id);
    }

    private static String bankCode(BankAccessForm form) {
        return form.bankCode() == null ? "" : form.bankCode().replaceAll("\\s", "");
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasHost(String url) {
        try {
            return new URI(url).getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
