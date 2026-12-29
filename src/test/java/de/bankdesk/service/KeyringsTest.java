package de.bankdesk.service;

import com.github.javakeyring.BackendNotSupportedException;
import com.github.javakeyring.Keyring;
import com.github.javakeyring.KeyringStorageType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KeyringsTest {

    /** Merkt sich die Aufrufe; ohne echten Schlüsselbund. */
    private static final class FakeFactory implements Keyrings.Factory {
        final List<String> calls = new ArrayList<>();
        boolean kwalletAvailable = true;
        KeyringStorageType defaultType = KeyringStorageType.GNOME_KEYRING;

        @Override
        public Keyring create(KeyringStorageType type) throws BackendNotSupportedException {
            calls.add(type.name());
            if (type == KeyringStorageType.KWALLET && !kwalletAvailable) {
                throw new BackendNotSupportedException("kein KWallet");
            }
            return keyring(type);
        }

        @Override
        public Keyring createDefault() {
            calls.add("default");
            return keyring(defaultType);
        }

        private static Keyring keyring(KeyringStorageType type) {
            Keyring keyring = mock(Keyring.class);
            when(keyring.getKeyringStorageType()).thenReturn(type);
            return keyring;
        }
    }

    @Test
    void kdeTriesKwalletFirstAndKeepsIt() throws Exception {
        FakeFactory factory = new FakeFactory();
        Keyrings keyrings = new Keyrings(factory, "KDE");

        assertThat(keyrings.openKeyring().getKeyringStorageType()).isEqualTo(KeyringStorageType.KWALLET);
        keyrings.openKeyring();

        assertThat(factory.calls).containsExactly("KWALLET", "KWALLET");
    }

    @Test
    void kdeWithoutKwalletFallsBackToDefaultOrder() throws Exception {
        FakeFactory factory = new FakeFactory();
        factory.kwalletAvailable = false;
        Keyrings keyrings = new Keyrings(factory, "KDE");

        assertThat(keyrings.openKeyring().getKeyringStorageType()).isEqualTo(KeyringStorageType.GNOME_KEYRING);
        keyrings.openKeyring();

        assertThat(factory.calls).containsExactly("KWALLET", "default", "GNOME_KEYRING");
    }

    @Test
    void otherDesktopsUseDefaultOrderOnceThenFoundType() throws Exception {
        FakeFactory factory = new FakeFactory();
        Keyrings keyrings = new Keyrings(factory, "ubuntu:GNOME");

        keyrings.openKeyring();
        keyrings.openKeyring();

        assertThat(factory.calls).containsExactly("default", "GNOME_KEYRING");
    }

    @Test
    void recognizesKdeInDesktopList() {
        assertThat(Keyrings.isKde("KDE")).isTrue();
        assertThat(Keyrings.isKde("kde")).isTrue();
        assertThat(Keyrings.isKde("X-Generic:KDE")).isTrue();
        assertThat(Keyrings.isKde("ubuntu:GNOME")).isFalse();
        assertThat(Keyrings.isKde("")).isFalse();
        assertThat(Keyrings.isKde(null)).isFalse();
    }
}
