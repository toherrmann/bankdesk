package de.bankdesk.service.update;

/** Wie BankDesk installiert ist; bestimmt, welches Paket ein Update lädt und wie es installiert wird. */
public enum InstallKind {
    /** Windows-Installer (pro Benutzer). */
    MSI(".msi"),
    /** macOS-Disk-Image: öffnen, App in „Programme“ ziehen. */
    DMG(".dmg"),
    /** Debian/Ubuntu-Paket. */
    DEB(".deb"),
    /** Fedora/openSUSE-Paket. */
    RPM(".rpm"),
    /** Portables Archiv: kein automatisches Update, Download-Seite öffnen. */
    PORTABLE(null),
    /** Aus dem Quellcode gestartet (Entwicklung): Update über git. */
    NONE(null);

    private final String suffix;

    InstallKind(String suffix) {
        this.suffix = suffix;
    }

    /** Endung des Pakets im Release, {@code null} = kein automatisches Update. */
    public String suffix() {
        return suffix;
    }

    public boolean installable() {
        return suffix != null;
    }
}
