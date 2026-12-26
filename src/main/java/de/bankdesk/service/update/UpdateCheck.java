package de.bankdesk.service.update;

import java.util.Optional;

/**
 * Ergebnis einer Update-Prüfung.
 *
 * @param current installierte Version, leer bei Entwicklungsständen
 * @param asset   passendes Paket für dieses System, leer bei portablen Archiven, Entwicklung oder fehlendem Paket
 */
public record UpdateCheck(Optional<Version> current, ReleaseInfo release, InstallKind kind,
                          Optional<ReleaseInfo.Asset> asset) {

    /** Neuere Version als die installierte (nie bei Entwicklungsständen). */
    public boolean updateAvailable() {
        return current.isPresent() && release.version().isNewerThan(current.get());
    }

    /** Update lässt sich direkt installieren (sonst nur die Download-Seite). */
    public boolean installable() {
        return updateAvailable() && kind.installable() && asset.isPresent();
    }
}
