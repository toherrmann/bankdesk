package de.bankdesk.service;

import com.github.javakeyring.BackendNotSupportedException;
import com.github.javakeyring.Keyring;
import com.github.javakeyring.KeyringStorageType;

import java.util.Locale;

/**
 * Öffnet den Schlüsselbund für {@link KeyringPinStore} und {@link KeyringPsd2KeyStore}.
 *
 * <p>{@link Keyring#create()} probiert die Speicher der Reihe nach, unter Linux zuerst den Secret Service (freedesktop),
 * dann KWallet. Unter KDE bietet KWallet den Secret Service oft nur teilweise an: Der erste Versuch scheiterte bei
 * jedem Zugriff mit D-Bus-Fehlern im Log (UnknownObject, InvalidArgs), und java-keyring schließt die dabei geöffnete
 * D-Bus-Verbindung nicht; ihre Threads hielten den Prozess nach dem Beenden am Leben (Bug 16, openSUSE/KDE,
 * 29.12.2026). Deshalb unter KDE zuerst KWallet, und nach dem ersten Erfolg immer direkt der gefundene Speicher.
 */
final class Keyrings {

    /** Erzeugt einen Schlüsselbund; in Tests ersetzbar, damit kein echter angesprochen wird. */
    interface Factory {
        Keyring create(KeyringStorageType type) throws BackendNotSupportedException;

        Keyring createDefault() throws BackendNotSupportedException;
    }

    private static final Factory SYSTEM = new Factory() {
        @Override
        public Keyring create(KeyringStorageType type) throws BackendNotSupportedException {
            return Keyring.create(type);
        }

        @Override
        public Keyring createDefault() throws BackendNotSupportedException {
            return Keyring.create();
        }
    };

    private static final Keyrings INSTANCE = new Keyrings(SYSTEM, System.getenv("XDG_CURRENT_DESKTOP"));

    private final Factory factory;
    private final boolean kde;
    private volatile KeyringStorageType found;

    Keyrings(Factory factory, String currentDesktop) {
        this.factory = factory;
        this.kde = isKde(currentDesktop);
    }

    static Keyring open() throws BackendNotSupportedException {
        return INSTANCE.openKeyring();
    }

    Keyring openKeyring() throws BackendNotSupportedException {
        KeyringStorageType type = found;
        if (type != null) {
            return factory.create(type);
        }
        Keyring keyring = null;
        if (kde) {
            try {
                keyring = factory.create(KeyringStorageType.KWALLET);
            } catch (BackendNotSupportedException e) {
                // kein KWallet erreichbar: wie überall die Reihenfolge von java-keyring
            }
        }
        if (keyring == null) {
            keyring = factory.createDefault();
        }
        found = keyring.getKeyringStorageType();
        return keyring;
    }

    /** {@code XDG_CURRENT_DESKTOP} ist eine Liste mit Doppelpunkt, z. B. {@code KDE} oder {@code ubuntu:GNOME}. */
    static boolean isKde(String currentDesktop) {
        if (currentDesktop == null) {
            return false;
        }
        for (String desktop : currentDesktop.split(":")) {
            if (desktop.trim().toUpperCase(Locale.ROOT).equals("KDE")) {
                return true;
            }
        }
        return false;
    }
}
