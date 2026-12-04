## Sicherheit

- PIN und TAN werden nie gespeichert oder geloggt – auch nicht in Exceptions. Testdaten stammen nie aus echten Konten.
- Die PIN wird als `char[]` übergeben und nach Gebrauch mit `Arrays.fill` überschrieben.
- Der `log`-Callback von hbci4j gibt nur Stufen ≤ 2 weiter, weil höhere Stufen Protokolldaten enthalten können – nicht erhöhen. Die Warnung „could not insert the following user-defined data into message“ wird zusätzlich unterdrückt (`BankDeskHbciCallback.shouldLog`), weil sie Produktregistrierung und Kundensystem-ID im Klartext enthält.
- `HAVE_VOP_RESULT` (Empfängerprüfung): Bei Abrufen immer `false`; bei Überweisungen entscheidet der Benutzer im Dialog (Vorgabe ist „Abbrechen“). Eine Namensabweichung nie automatisch bestätigen.
- Das Masterpasswort (H2-Passwort aus `BANKDESK_DB_PASSWORD` oder dem Startdialog) wird nie gespeichert oder geloggt. Aus dem Dialog kommt es als `char[]`, das nach der Übergabe überschrieben wird; als `String` bleibt es im Spring-Environment, weil Hikari es so braucht. Es gibt keine Vorgabe wie `change-me` mehr.
- Die H2-Datenbank ist (noch) nicht verschlüsselt (`CIPHER=AES`); das ist bewusst zurückgestellt.
- `data/`, `log/`, `*.passport`, `*.mv.db` und `application-local.properties` stehen in `.gitignore` und dürfen nicht committet werden.
- Logs: keine PIN, TAN oder Benutzerkennung (bei FinTS nur die BLZ), bei Überweisungen weder Empfänger noch Betrag (die stehen im Überweisungsprotokoll der Datenbank). Fehler mit Stacktrace sind erlaubt, weil Exceptions nie PIN/TAN enthalten.

