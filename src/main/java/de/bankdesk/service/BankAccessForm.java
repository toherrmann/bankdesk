package de.bankdesk.service;

/** Eingaben des Zugangs-Dialogs (unbereinigt). */
public record BankAccessForm(String name, String bankCode, String userId, String fintsUrl) {
}
