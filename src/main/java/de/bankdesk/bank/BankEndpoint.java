package de.bankdesk.bank;

/** Adresse des FinTS-Servers der Bank (PIN/TAN), z. B. "https://fints.example.de/fints". */
public record BankEndpoint(String fintsUrl) {
}
