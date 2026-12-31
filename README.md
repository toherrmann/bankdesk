<img src="docs/assets/bank-logo-3d.png" alt="BankDesk-Logo" width="160" align="right">

# BankDesk

**Online-Banking für den Desktop – alle Konten, Umsätze und Aufträge in einem Fenster, deine Daten auf deinem Rechner.**

**Projektseite:** [toherrmann.github.io/bankdesk](https://toherrmann.github.io/bankdesk/) · **Download:** [Releases](https://github.com/toherrmann/bankdesk/releases)

Wer unter Linux Online-Banking am Desktop machen will, findet kaum ein Programm, das es mit Windows-Klassikern wie
StarMoney aufnehmen kann: Meist bleibt nur der Browser – für jede Bank ein eigenes Portal, eigene Logins, eigene
Exporte. BankDesk will diese Lücke schließen: eine moderne, übersichtliche Anwendung, die alle Bankverbindungen
zusammenführt und direkt per FinTS mit der Bank spricht – ohne Cloud-Dienst dazwischen. BankDesk läuft unter Linux,
Windows und macOS und ist Open Source.

![Kontenrundruf](docs/demo/02-kontenrundruf.gif)

## Warum BankDesk?

- **Alle Banken auf einen Blick** – Girokonten, Kreditkarten und Depots verschiedener Banken in einer Anwendung.
- **Ein Klick für alles** – der Kontenrundruf holt Salden und Umsätze aller Zugänge und fasst das Ergebnis je Konto zusammen.
- **Deine Daten bleiben bei dir** – alles liegt in einer lokalen Datenbank auf deinem Rechner. Kein Konto bei einem Anbieter, kein Abo.
- **Mehr als Kontostand** – Überweisungen, Echtzeitüberweisungen, Daueraufträge, Kontoauszüge, Depot.
- **Buchhaltung inklusive** – Umsätze per Regel Sachkonten zuordnen und als DATEV-Buchungsstapel an den Steuerberater geben.
- **Mit echten Banken erprobt** – DKB, Deutsche Bank, Commerzbank und flatex, Freigabe per pushTAN, photoTAN und BestSign.

## Die Features im Überblick

### Bank-Zugang in einer Minute einrichten

BLZ eingeben – Bankname und FinTS-Adresse schlägt BankDesk selbst vor. Die PIN merkt sich auf Wunsch der
Schlüsselbund deines Systems, nicht BankDesk.

![Bank-Zugang anlegen](docs/demo/01-bank-zugang-anlegen.gif)

### Kontenrundruf: alle Konten auf einmal aktualisieren

Ein Klick ruft nacheinander alle Bank-Zugänge ab. Am Ende siehst du je Konto den neuen Saldo, die Zahl neuer Umsätze
und vorgemerkte Buchungen – und Hinweise der Banken auf einen Blick. Bereits bekannte Umsätze werden nie doppelt
gespeichert.

### Umsätze finden statt suchen

Suche nach Gegenpartei oder Verwendungszweck, Filter nach Zeitraum, Betrag und Richtung, Summenzeile für Eingänge und
Ausgänge. Der Verwendungszweck erscheint lesbar, ohne SEPA-Kürzel wie `SVWZ+` oder `EREF+`; alle Details stehen im
Doppelklick-Dialog. Vorgemerkte Umsätze des Tages werden gleich mit angezeigt. Ältere Umsätze, die die Bank nicht
mehr liefert, lassen sich aus dem CSV-Export des Online-Bankings nachholen.

![Umsätze durchsuchen und filtern](docs/demo/03-umsaetze.gif)

### Überweisen – auch in Echtzeit

Empfänger, IBAN, Betrag und Zweck eingeben; die IBAN wird schon beim Tippen geprüft. Vor dem Absenden zeigt eine
Bestätigungsansicht alle Daten, dann folgen Empfängerprüfung und TAN. Auf Wunsch als Echtzeitüberweisung, die in
Sekunden ankommt, oder als Terminüberweisung.

![Echtzeitüberweisung](docs/demo/04-echtzeitueberweisung.gif)

### Depot im Blick

Bestand mit Kurswerten und die Wertpapierumsätze, mit Historie je Stichtag.

![Depot](docs/demo/05-depot.gif)

### Daueraufträge verwalten

Bestehende Daueraufträge abrufen, neue anlegen, ändern oder löschen – mit Turnus wie „monatlich am 1.“ oder
„vierteljährlich am Monatsletzten“. Vorgemerkte Terminüberweisungen stehen gleich darunter.

![Daueraufträge](docs/demo/06-dauerauftraege.gif)

### Kontoauszüge automatisch archivieren

Elektronische Kontoauszüge als PDF abrufen und geordnet nach Konto und Jahr ablegen – nichts doppelt, nichts
überschrieben. Ein Doppelklick öffnet den Auszug.

![Kontoauszüge](docs/demo/07-kontoauszuege.gif)

### Buchhaltung: Kontenplan, Regeln, DATEV-Export

Für Selbstständige, Vereine und alle, die ihre Finanzen sauber verbuchen wollen:

1. **Kontenplan importieren** – z. B. SKR03 oder SKR04 als CSV-Datei, oder einen eigenen Plan anlegen.

   ![Kontenplan importieren](docs/demo/08-kontenplan-importieren.gif)

2. **Regeln anlegen** – „Gegenpartei enthält Café, Ausgang → 4650 Bewirtung“. Neue Umsätze bekommen ihr Sachkonto
   beim Abruf automatisch, vorhandene mit einem Klick auf „Regel anwenden“.

   ![Regeln](docs/demo/09-regeln.gif)

3. **DATEV-Export** – die verbuchten Umsätze eines Kontos als DATEV-Buchungsstapel für den Steuerberater.

   ![DATEV-Export](docs/demo/10-datev-export.gif)

## Sicherheit

- **Direkt zur Bank:** BankDesk spricht per FinTS direkt mit deiner Bank. Kein Server eines Dritten sieht deine Daten.
- **PIN im Schlüsselbund:** Gespeichert wird die PIN nur im Schlüsselbund des Systems (Linux Secret Service, macOS
  Keychain, Windows Credential Manager) – nie in der Datenbank. TANs werden nie gespeichert, PIN und TAN nie geloggt.
- **Verschlüsselte Datenbank:** Die lokale Datenbank ist mit AES verschlüsselt; der Schlüssel wird aus dem
  Masterpasswort abgeleitet, das du beim ersten Start festlegst, und nie gespeichert. Ohne das Masterpasswort sind
  die Daten nicht lesbar – auch nicht für dich, es lässt sich nicht wiederherstellen. Eine Datenbank aus einer älteren
  Version stellt BankDesk beim ersten Start einmalig um. Die archivierten Kontoauszüge (PDF) liegen weiterhin
  unverschlüsselt im Ordner `data/`; eine verschlüsselte Festplatte bleibt deshalb empfehlenswert.
- **Nichts geht ohne dich:** Jede Überweisung zeigt vorher alle Daten und braucht deine TAN; weicht der Empfängername
  ab, entscheidest du.

## Datensicherung

**Datensicherung …** unten rechts in der Statusleiste sichert alles in eine Datei: Zugänge, Konten, Umsätze, Regeln,
Kontenpläne, Aufträge, Depots und Kontoauszüge. Die Datei ist in der Vorgabe mit einem eigenen Passwort verschlüsselt;
BankDesk speichert es nicht, ohne Passwort ist die Sicherung verloren. Ist die letzte Sicherung älter als 30 Tage,
erinnert die Statusleiste daran.

**Wiederherstellen** ersetzt alle Daten durch die Sicherung, auch wenn sie aus einer älteren Version von BankDesk stammt.
So geht auch der **Umzug auf einen neuen Rechner**: BankDesk installieren, Masterpasswort festlegen (es darf ein anderes
sein), Sicherung wiederherstellen. PINs und PSD2-Schlüssel sind aus Sicherheitsgründen nicht enthalten: Die PINs fragt
BankDesk neu ab, für PSD2-Zugänge lädst du die `.pem`-Datei erneut; anfangs verlangen die Banken mehr TANs.

Die Sicherung ist ein ZIP mit JSON-Dateien und PDFs und lässt sich im Notfall auch ohne BankDesk öffnen, siehe
[Aufbau und Dateiformat](docs/datensicherung.md).

## Installation

Fertige Pakete für Windows, macOS und Linux stehen unter
[Releases](https://github.com/toherrmann/bankdesk/releases). Sie bringen ihre eigene Java-Laufzeit mit; eine
FinTS-Produktregistrierung ist enthalten.

| System | Datei | Hinweis |
|---|---|---|
| Windows (x64) | `BankDesk-…-windows-x64.msi` | Installiert ohne Administratorrechte für den angemeldeten Benutzer nach `%LOCALAPPDATA%\Programs\BankDesk` (ab 1.0.2). Die Pakete sind nicht signiert: Bei „Der Computer wurde durch Windows geschützt“ auf „Weitere Informationen“ → „Trotzdem ausführen“. |
| macOS (Apple Silicon) | `BankDesk-…-macos-arm64.dmg` | Nicht signiert: Nach dem Kopieren nach „Programme“ einmal per Rechtsklick → „Öffnen“ starten oder im Terminal `xattr -dr com.apple.quarantine /Applications/BankDesk.app`. |
| Linux (x64) | `BankDesk-…-linux-x64.deb` / `.rpm` | `sudo apt install ./BankDesk-…deb` bzw. `sudo dnf install ./BankDesk-…rpm`; Programm unter `/opt/bankdesk`. Zum Speichern der PIN braucht es einen Schlüsselbund (GNOME Keyring oder KWallet). |
| alle | `…-portable.zip` / `.tar.gz` | Zum Entpacken ohne Installation, Start über `bin/BankDesk` (macOS: `BankDesk.app`). |

Alle Pakete haben einen Herkunftsnachweis von GitHub: `gh attestation verify BankDesk-….msi --repo
toherrmann/bankdesk` bestätigt, dass die Datei unverändert aus diesem Repository und seinem Release-Workflow stammt.
Prüfsummen stehen in `SHA256SUMS.txt`.

**Code-Signatur (Windows):** Die Windows-Pakete werden über [SignPath](https://signpath.org) signiert, sobald die
Aufnahme in das Open-Source-Programm der SignPath Foundation bestätigt ist; bis dahin sind sie unsigniert. Als
Herausgeber steht dann „SignPath Foundation“. Free code signing provided by [SignPath.io](https://about.signpath.io),
certificate by [SignPath Foundation](https://signpath.org). Ablauf, Rollen und Datenschutz:
[Code signing policy](https://toherrmann.github.io/bankdesk/code-signing.html). Das MSI startet beim Installieren
keine nicht signierte DLL mehr (ab 1.1.1), die Smart App Control unter Windows 11 sonst blockiert („A DLL required for
this install to complete could not be run“).

> **Update von 1.1.0 oder älter mit Smart App Control:** Das Update scheitert mit Fehler 1723 („A DLL required for this
> install to complete could not be run“), weil Windows dabei die alte Version mit deren Installer entfernt, und der
> startet noch die blockierte DLL. Abhilfe, einmalig: Smart App Control (Windows-Sicherheit → App- & Browsersteuerung)
> kurz ausschalten, das Update installieren, wieder einschalten. Ab 1.1.1 ist das nicht mehr nötig. Das Protokoll des
> letzten Updates liegt in `%LOCALAPPDATA%\BankDesk\updates\install.log`.

> **Wichtig für Windows-Installationen von 1.0.0 und 1.0.1:** Diese Versionen lagen im selben Ordner wie die Daten
> (`%LOCALAPPDATA%\BankDesk`), und das Deinstallieren bzw. ein Update auf 1.0.1 löscht diesen Ordner samt Datenbank.
> **Nicht deinstallieren**, sondern direkt das MSI ab 1.0.2 installieren – es entfernt die alte Version, ohne die Daten
> anzurühren. Wer sichergehen will, kopiert `%LOCALAPPDATA%\BankDesk` vorher an einen anderen Ort.

Es gibt zwei Starter: **BankDesk** für deine echten Konten und **BankDesk Testbank** mit der eingebauten Test-Bank und
erfundenen Daten (eigene Datenbank). Unter macOS startet die Test-Bank mit
`open -a BankDesk --args --spring.profiles.active=mock`.

Deine Daten (Datenbank, Kontoauszüge, Logs) liegen im Benutzerordner, nicht beim Programm:
Windows `%LOCALAPPDATA%\BankDesk`, macOS `~/Library/Application Support/BankDesk`, Linux `~/.local/share/bankdesk`.
Eine eigene FinTS-Registrierungsnummer kannst du dort in `application-local.properties` eintragen (siehe unten).
BankDesk merkt sich dort auch Fenstergröße, Spaltenbreiten und Trenner (`ui-state.properties`); Löschen der Datei
setzt die Ansicht zurück.

**Schnellerer Start:** Beim ersten Beenden legt Java ein Archiv der geladenen Klassen an (ca. 120 MB) und nutzt es bei
jedem weiteren Start; das Hauptfenster erscheint dann etwa doppelt so schnell. Es liegt unter Windows beim Programm,
unter macOS in `~/Library/Caches/BankDesk`, unter Linux in `~/.cache/bankdesk` und wird nach einem Update von selbst
erneuert. Löschen schadet nicht.

**Updates:** Beim Start fragt BankDesk bei GitHub nach dem neuesten Release (nur diese eine Anfrage an api.github.com,
ohne persönliche Angaben). Gibt es eine neuere Version, erscheint oben neben dem Logo „Update …“. Ein Klick zeigt die
Änderungen, „Update installieren“ lädt das passende Paket, prüft es gegen `SHA256SUMS.txt` und installiert es: unter
Windows startet der Installer, unter macOS öffnet sich das Disk-Image, unter Linux installiert BankDesk das Paket nach
Passwortabfrage und bietet einen Neustart an. Portable Archive öffnen stattdessen die Download-Seite. Die Prüfung beim
Start lässt sich im Info-Dialog (Klick auf das Logo) abschalten; dort gibt es auch „Nach Updates suchen“.

### Paketquelle einrichten (automatische Updates, Linux)

Ab Version 1.1.6 gibt es BankDesk unter Linux auch aus einer eigenen Paketquelle. Updates kommen dann mit den übrigen
Systemupdates (`apt upgrade`, `dnf upgrade` oder die Software-Verwaltung), und die Software-Verwaltung zeigt
Beschreibung und Lizenz an. Ein schon aus einer Datei installiertes BankDesk wird dabei einfach weitergeführt.

**Debian, Ubuntu, Linux Mint:**

```
sudo install -d -m 755 /etc/apt/keyrings
sudo curl -fsSL https://pub-df6cf19314d94903a4eb5cdc3a9b5c24.r2.dev/bankdesk.asc -o /etc/apt/keyrings/bankdesk.asc
sudo curl -fsSL https://pub-df6cf19314d94903a4eb5cdc3a9b5c24.r2.dev/apt/bankdesk.sources -o /etc/apt/sources.list.d/bankdesk.sources
sudo apt update && sudo apt install bankdesk
```

**Fedora, Rocky Linux, AlmaLinux, RHEL:**

```
sudo curl -fsSL https://pub-df6cf19314d94903a4eb5cdc3a9b5c24.r2.dev/rpm/bankdesk.repo -o /etc/yum.repos.d/bankdesk.repo
sudo dnf install bankdesk
```

**openSUSE Leap, Tumbleweed:**

```
sudo zypper addrepo --refresh https://pub-df6cf19314d94903a4eb5cdc3a9b5c24.r2.dev/rpm/bankdesk.repo
sudo zypper refresh
sudo zypper install bankdesk
```

`--refresh` lässt zypper und Discover die Quelle selbst aktualisieren; ohne melden sie neue Versionen nicht. Schon
eingerichtet ohne: `sudo zypper modifyrepo --refresh bankdesk`.

dnf bzw. zypper fragt beim ersten Mal, ob es dem Schlüssel vertrauen soll. Paketquelle und Pakete sind mit diesem Schlüssel
signiert; der Fingerabdruck muss übereinstimmen:

```
7C8B 0A1C 4CD3 6CCE ECA8  3B52 1650 1A2D 7D42 96E8
BankDesk Paketquelle <29305547+toherrmann@users.noreply.github.com>
```

Prüfen unter Debian/Ubuntu mit `gpg --show-keys /etc/apt/keyrings/bankdesk.asc`. Die Quelle enthält die letzten drei
Versionen. Entfernen: die Datei unter `/etc/apt/sources.list.d` bzw. `/etc/yum.repos.d` löschen, bei openSUSE `sudo zypper removerepo bankdesk`.

## Aus dem Quellcode starten

Ohne Bankverbindung, mit einer eingebauten Test-Bank und erfundenen Daten – genau wie in den Animationen oben:

```
./gradlew bootRun
```

Mit deinen echten Bankkonten (eigene Datenbank, getrennt von den Testdaten):

```
./gradlew bootRun --args='--spring.profiles.active=fints'
```

Voraussetzung ist ein installiertes JDK 27; alles Weitere holt Gradle beim ersten Start. `bootRun` startet aus dem
Jar und legt beim Beenden ein Klassenarchiv unter `build/cds` an, das die folgenden Starts beschleunigt (nach jedem
Build einmal neu). Ein Start direkt aus der IDE (Klassenordner statt Jar) bekommt es nicht.

**FinTS-Produktregistrierung:** Programme, die per FinTS mit Banken sprechen, brauchen eine Registrierungsnummer der
[Deutschen Kreditwirtschaft](https://www.hbci-zka.de/register/prod_register.htm). Sie ist an den Antragsteller
gebunden und deshalb nicht im Repository; die Release-Pakete enthalten die Nummer von BankDesk. Wer aus dem Quellcode
startet, beantragt eine eigene (kostenlos) und trägt sie in `application-local.properties` im Projektordner (bei
installierten Paketen im Datenordner) ein (`bankdesk.fints.product-id=…`) oder setzt die Umgebungsvariable
`BANKDESK_FINTS_PRODUCT_ID`; beides geht der Nummer im Paket vor. Ohne Nummer nutzt hbci4j eine Test-Registrierung,
die viele Banken ablehnen.

**Banken ohne FinTS (PSD2):** Konten, die nur über PSD2 erreichbar sind, ruft BankDesk über
[Enable Banking](https://enablebanking.com) ab (nur Salden und Umsätze). Dafür brauchst du dort eine eigene
Application; deren ID und den privaten Schlüssel (`.pem`) gibst du beim Anlegen des Zugangs ein, der Schlüssel landet
im Schlüsselbund des Systems. Land der Bank und Kontoart (privat oder geschäftlich) wählst du im Zugang. So lässt sich
auch ein **PayPal-Konto** abrufen (bei Enable Banking unter Deutschland, Kontoart „Privat“); es hat keine IBAN und
erscheint mit der Kennung, die PayPal liefert. Der PayPal-Abruf ist noch nicht mit einem echten Konto erprobt.

**Amazon-Bestellungen (experimentell):** Ein Zugang der Art „Amazon-Bestellungen“ liest beim Abruf die Seiten „Ihre
Zahlungen“ und „Meine Bestellungen“ auf amazon.de in einem eingebetteten Browserfenster. Anmelden musst du dich dort
selbst; BankDesk speichert kein Passwort und keine Cookies. Jede Zahlung wird ein Umsatz des Kontos „Amazon“, die
bestellten Artikel stehen im Verwendungszweck – so greifen Suche und Regeln. Amazon bietet dafür keine Schnittstelle
an: Das Auslesen der Seiten widerspricht den Nutzungsbedingungen von Amazon, und es bricht, sobald Amazon die Seiten
umbaut. Nutzung auf eigenes Risiko.

## Stand

BankDesk ist jung und wird aktiv entwickelt. Konten, Salden, Umsätze, Überweisungen, Daueraufträge, Depot,
Kreditkarten und die TAN-Freigabe sind mit echten Banken geprüft (DKB, Deutsche Bank, Commerzbank, flatex), ebenso der
Abruf elektronischer Kontoauszüge (Commerzbank, DKB). Der DATEV-Export ist umgesetzt, der Import beim Steuerberater
aber noch nicht erprobt.

Als Nächstes geplant: Auswertungen und Diagramme je Sachkonto und Monat.

## Für Entwickler

Java 27, JavaFX 27, Spring Boot 4, H2 und [hbci4j](https://github.com/hbci4j/hbci4j) für FinTS/HBCI – herzlichen Dank
an Olaf Willuhn und die hbci4j-Community. Entwickelt mit Unterstützung von Claude.

```
./gradlew build       # kompilieren und testen (UI-Tests laufen headless)
./gradlew demoGifs    # die Demo-GIFs neu aufnehmen (build/demo)
./gradlew packageRelease -PreleaseVersion=1.0.0   # Pakete des laufenden Systems bauen (build/release)
./gradlew -q --console=plain dbAccess --args=test # URL und Passwort der verschlüsselten Datenbank für externe Werkzeuge
```

Ein Release entsteht, wenn ein Tag `vX.Y.Z` gepusht wird: GitHub Actions baut die Pakete auf Linux, Windows und macOS
(`.github/workflows/release.yml`) und legt das Release mit Prüfsummen an.

Sicherheitslücken bitte nicht als öffentliches Issue melden, sondern wie in [SECURITY.md](SECURITY.md) beschrieben.

## Unterstützen

BankDesk ist kostenlos. Wenn es dir Arbeit abnimmt oder Freude macht, freue ich mich über eine Spende per
[PayPal](https://www.paypal.me/TorstenBankDesk). Im Programm führt ein Klick auf das BankDesk-Logo oben rechts zu
„Über BankDesk“ mit Version, Systemangaben und einem QR-Code für PayPal.

## Lizenz

BankDesk steht unter der [MIT-Lizenz](LICENSE): Nutzen, ändern und weitergeben, auch kommerziell, solange der
Lizenzhinweis erhalten bleibt.

Ausnahme sind die Erweiterungen von [hbci4j](https://github.com/hbci4j/hbci4j) (`src/main/java/org/kapott/`,
`src/main/hbci/` und die daraus erzeugte `hbci-300.xml`): Sie ändern hbci4j und stehen deshalb wie hbci4j unter der
[LGPL 2.1 oder später](LICENSES/LGPL-2.1.txt). hbci4j selbst wird unverändert als eigene Bibliothek mitgeliefert und
lässt sich austauschen. Die Lizenzen aller weiteren Bibliotheken stehen in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## Haftungsausschluss

BankDesk ist ein privates Open-Source-Projekt ohne Gewähr (siehe [Lizenz](LICENSE)). Prüfe Aufträge vor der Freigabe
mit der TAN selbst; für Schäden durch Fehler der Software wird nicht gehaftet. BankDesk steht in keiner Verbindung zu
den genannten Banken, zu StarMoney, DATEV, Enable Banking oder Amazon; genannte Namen sind Marken ihrer Inhaber.
