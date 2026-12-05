## Sicherheit

- PIN und TAN werden nie geloggt – auch nicht in Exceptions. Die TAN wird nie gespeichert. Testdaten stammen nie aus echten Konten.
- Die PIN wird nur im Schlüsselbund des Systems gespeichert (`service/KeyringPinStore`, java-keyring; Eintrag `BankDesk` / `<BLZ>/<Benutzerkennung>`), nie in der Datenbank oder in Dateien. Gespeichert wird erst, wenn die Bank sie angenommen hat, und nur mit Haken „PIN speichern“ (Vorgabe an). Ohne Schlüsselbund gibt es keine Speicherung. Schlüsselbund-Zugriffe laufen nie im FX-Thread (Entsperr-Dialog des Systems).
- Lehnt die Bank die PIN ab (`WrongPinException`: Callback `WRONG_PIN` oder unlesbare Passport-Datei), wird die gespeicherte PIN gelöscht. Eine abgelehnte PIN wird nie ein zweites Mal gesendet, auch nicht innerhalb der hbci4j-Sitzung (`BankDeskHbciCallback.pin()`); erst nach neuer Eingabe im PIN-Dialog gibt es einen neuen Versuch – jeder Fehlversuch zählt bei der Bank.
- Die PIN wird als `char[]` übergeben und nach Gebrauch mit `Arrays.fill` überschrieben (`PinService.wipe`). java-keyring nimmt und liefert sie als `String`; das lässt sich nicht überschreiben.
- Der `log`-Callback von hbci4j gibt nur Stufen ≤ 2 weiter, weil höhere Stufen Protokolldaten enthalten können – nicht erhöhen. Die Warnung „could not insert the following user-defined data into message“ wird zusätzlich unterdrückt (`BankDeskHbciCallback.shouldLog`), weil sie Produktregistrierung und Kundensystem-ID im Klartext enthält.
- `HAVE_VOP_RESULT` (Empfängerprüfung): Bei Abrufen immer `false`; bei Überweisungen entscheidet der Benutzer im Dialog (Vorgabe ist „Abbrechen“). Eine Namensabweichung nie automatisch bestätigen.
- Das Masterpasswort (H2-Passwort aus `BANKDESK_DB_PASSWORD` oder dem Startdialog) wird nie gespeichert oder geloggt. Aus dem Dialog kommt es als `char[]`, das nach der Übergabe überschrieben wird; als `String` bleibt es im Spring-Environment, weil Hikari es so braucht. Es gibt keine Vorgabe wie `change-me` mehr.
- Die H2-Datenbank ist (noch) nicht verschlüsselt (`CIPHER=AES`); das ist bewusst zurückgestellt.
- `data/`, `log/`, `*.passport`, `*.mv.db` und `application-local.properties` stehen in `.gitignore` und dürfen nicht committet werden.
- Tests sprechen nie den echten Schlüsselbund an (`bankdesk.pin-store.enabled: false` in der Test-`application.yaml`, `PinStore` als Mock).
- Logs: keine PIN, TAN oder Benutzerkennung (bei FinTS nur die BLZ), bei Überweisungen weder Empfänger noch Betrag (die stehen im Überweisungsprotokoll der Datenbank). Fehler mit Stacktrace sind erlaubt, weil Exceptions nie PIN/TAN enthalten.

