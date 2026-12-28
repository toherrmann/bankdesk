# Hinweise zu Drittanbietern

BankDesk selbst steht unter der MIT-Lizenz (`LICENSE`). Ausgenommen sind die Erweiterungen von hbci4j (siehe unten),
die wie hbci4j unter der LGPL 2.1 oder später stehen. Die folgenden Bibliotheken werden mit BankDesk ausgeliefert
(Laufzeit-Abhängigkeiten, Stand hbci4j 4.1.18 / Spring Boot 4.2.1) und stehen unter ihren eigenen Lizenzen. Die
Lizenztexte liegen den jeweiligen Jar-Dateien bei (meist `META-INF/LICENSE`) oder sind unter dem angegebenen Link
abrufbar.

## hbci4j (LGPL 2.1 oder später)

[hbci4j](https://github.com/hbci4j/hbci4j) (`com.github.hbci4j:hbci4j-core`), Copyright Stefan Palme, Olaf Willuhn,
Franz Bettag und weitere. Lizenztext: `LICENSES/LGPL-2.1.txt`.

BankDesk nutzt hbci4j als eigenständige Bibliothek: Im ausführbaren Jar liegt sie unverändert als
`BOOT-INF/lib/hbci4j-core-<Version>.jar` und lässt sich durch eine andere, schnittstellengleiche Version ersetzen
(LGPL 2.1, Abschnitt 6). Den Quelltext von hbci4j gibt es auf GitHub und als `-sources.jar` auf Maven Central.

BankDesk erweitert hbci4j an drei Stellen. Diese Teile sind Änderungen der Bibliothek und stehen deshalb wie hbci4j
unter der **LGPL 2.1 oder später**; jede Datei trägt einen Änderungshinweis:

| Datei | Inhalt |
|---|---|
| `src/main/java/org/kapott/hbci/GV/GVKartenUmsatz.java` | Kreditkartenumsätze (HKKKU), nach `GVKreditkartenUmsatz` aus hbci4j |
| `src/main/java/org/kapott/hbci/GV/GVKontoauszugKette.java` | Kontoauszug (HKEKA) mit Folgeabruf im selben Dialog, abgeleitet von `GVKontoauszug` aus hbci4j |
| `src/main/java/org/kapott/hbci/GV/GVKontoauszugPdfKette.java` | Kontoauszug als PDF (HKEKP) mit Quittungen im selben Dialog, abgeleitet von `GVKontoauszugPdf` aus hbci4j |
| `src/main/java/org/kapott/hbci/GV/GVQuittungKette.java` | Empfangsquittung (HKQTG) mit Folgeabruf im selben Dialog, abgeleitet von `GVReceipt` aus hbci4j |
| `src/main/java/org/kapott/hbci/rewrite/RBankDeskSegmentProbe.java` | Diagnose-Rewriter, abgeleitet von `Rewrite` aus hbci4j |
| `src/main/hbci/kartenumsatz-g112.xml` | Syntax für HKKKU/HIKKU/HIKKUS |
| `bankdesk/hbci/hbci-300.xml` (beim Build erzeugt) | `hbci-300.xml` aus hbci4j mit eingefügter Syntax |

Wer BankDesk weitergibt, muss den Quelltext dieser Teile mitgeben oder zugänglich machen (LGPL 2.1, Abschnitt 4 bzw.
6); er ist Teil des Quelltexts von BankDesk.

## Weitere Bibliotheken

| Bibliothek | Lizenz |
|---|---|
| Spring Framework, Spring Boot, Spring Data | Apache 2.0 |
| Hibernate ORM, Hibernate Models, JBoss Logging, ClassMate, Byte Buddy | Apache 2.0 |
| Flyway, HikariCP, SnakeYAML, Micrometer, JSpecify | Apache 2.0 |
| Jackson | Apache 2.0 |
| Apache Commons CSV, Codec, IO, Logging; Log4j API (log4j-to-slf4j) | Apache 2.0 |
| Nimbus JOSE + JWT, HKDF (at.favre.lib) | Apache 2.0 |
| iban-commons (de.speedbanking) | Apache 2.0 |
| Ikonli | Apache 2.0 |
| Font Awesome Free 5.15.3 (im Ikonli-Paket) | Icons: [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), Schriften: [SIL OFL 1.1](https://openfontlicense.org), Code: MIT – Icons von [Font Awesome](https://fontawesome.com) |
| H2 Database | MPL 2.0 oder EPL 1.0 |
| Logback | EPL 2.0 oder LGPL 2.1 (verwendet unter EPL 2.0) |
| SLF4J, Lombok | MIT |
| java-keyring | BSD-3-Clause |
| jkeychain | BSD-2-Clause |
| secret-service, dbus-java | MIT |
| JNA | Apache 2.0 oder LGPL 2.1 (verwendet unter Apache 2.0) |
| ANTLR 4 Runtime | BSD-3-Clause |
| Bouncy Castle | [Bouncy Castle Licence](https://www.bouncycastle.org/licence.html) (MIT-artig) |
| AspectJ Weaver | EPL 2.0 |
| Jakarta Persistence, Annotation, Transaction API | EPL 2.0 oder GPL 2.0 mit Classpath Exception |
| Jakarta Inject API | Apache 2.0 |
| Jakarta XML Binding, Activation; JAXB Runtime, Angus Activation, istack | Eclipse Distribution License 1.0 (BSD-3-Clause) |
| OpenJFX (JavaFX) | GPL 2.0 mit Classpath Exception |
| OpenJDK-Laufzeit (nur in den Release-Paketen, von jpackage erzeugt) | GPL 2.0 mit Classpath Exception; Hinweise im Paket unter `runtime/legal` |

Das Programmsymbol (`src/packaging/icons`, `src/main/resources/icons`, `docs/assets`) ist das 3D-Logo von BankDesk
(`docs/assets/bank-logo-3d.*`) und steht wie BankDesk unter der MIT-Lizenz. Das Logo in der Kopfzeile der Anwendung ist
weiterhin das Icon „landmark“ aus Font Awesome Free (siehe oben).

Nur in Tests verwendet und nicht ausgeliefert: JUnit 5 (EPL 2.0), Mockito (MIT), AssertJ (Apache 2.0), TestFX
(EUPL 1.1), ZXing (Apache 2.0, erzeugt den PayPal-QR-Code `src/main/resources/images/paypal-qr.png` einmalig).
