package de.bankdesk.service;

/**
 * Eintrag der Bankliste (siehe {@link BankDirectory}). Unbekannte Angaben sind {@code null}.
 *
 * @param bankCode BLZ (8 Ziffern)
 * @param fintsUrl PIN/TAN-Adresse des FinTS-Servers, z. B. {@code https://fints.example.de/fints}
 */
public record BankDirectoryEntry(String bankCode, String name, String location, String bic, String fintsUrl) {
}
