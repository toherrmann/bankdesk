Testablauf, den ich empfehle

1. Zugang anlegen und abrufen. Konten und Salden mit deinem Online-Banking vergleichen. Warnungen wie „Umsätze … konnten nicht abgerufen werden“ deuten auf eine Bank hin, die nur CAMT unterstützt (KUmsAllCamt). Das ist noch nicht eingebaut.
2. Gleich danach noch einmal abrufen und prüfen, dass keine Duplikate entstehen. Das ist der wichtigste Test mit echten Daten. Der Fingerprint hängt am Verwendungszweck und an der Gegenpartei. Formatiert die Bank diese zwischen zwei Abrufen anders, entstehen Duplikate, und das zeigen die Mock-Tests nicht. Am besten auch am nächsten Tag noch einmal abrufen.
3. Die angebotenen TAN-Verfahren prüfen (pushTAN/App-Freigabe, photoTAN). Wird das Verfahren beim zweiten Abruf ohne Rückfrage genommen?
4. Erst danach eine Überweisung: 1 € auf ein eigenes Konto. Einmal in der Empfängerprüfung bewusst „Abbrechen“ wählen, einmal mit einem leicht falschen Namen prüfen, wie die Bank reagiert. Einen Terminauftrag erst zuletzt testen.
5. Die Log-Ausgabe (hbci4j-Warnungen der Stufen 1 und 2) mitschneiden.


Viel Erfolg beim Test! Damit ich danach gezielt nachbessern kann, notier dir bitte:

1. Log beim Start: Erscheint die hbci4j-Warnung zur Test-Registrierung trotzdem? Gibt es andere hbci4j:-Warnungen?
    keine Warnungen
2. Erster Abruf: Welche TAN-Verfahren bietet die Bank an, und welches hast du gewählt? Stimmen Konten, Kontoarten und Salden mit dem Online-Banking überein? Wurden Konten übersprungen oder Warnungen angezeigt?
    TAN-Verfahren: Best Sign, Best Sign Push
3. Umsätze: Wie weit reichen sie zurück, und wurde dafür eine TAN verlangt? Wie sehen Verwendungszweck und Gegenpartei aus (Zeilenumbrüche, abgeschnittene Texte)?
4. Zweiter Abruf direkt danach, am besten auch morgen noch einmal: Sind Duplikate entstanden? Wurde das TAN-Verfahren ohne Rückfrage übernommen?
5. Überweisung (1 € an dich selbst): Wie lief die Empfängerprüfung, und kam der Dialog überhaupt? Wie liefen TAN bzw. App-Freigabe, und welche Meldung gab die Bank zurück?

Bei Fehlern brauche ich die genaue Meldung aus dem Dialog und die Log-Zeilen dazu. PIN und TAN stehen nicht im Log. Prüf aber vor dem Einfügen kurz, dass keine IBANs oder Namen Dritter darin stehen, die du nicht teilen willst.

------------------

Für den Überweisungstest gegen eine echte Bank empfehle ich diese Reihenfolge. Dazu ein Hinweis vorab: Laut den hbci4j-Quellen erscheint der Dialog der Empfängerprüfung nur, wenn der Name nicht exakt passt. Bei einer Überweisung an dich selbst mit korrektem Namen kommt er also gar nicht.

1. Empfängerprüfung mit Abbruch: Überweise 1 € an ein eigenes Konto bei einer anderen Bank und schreib den Namen leicht falsch, z. B. mit einem Tippfehler im Nachnamen. Wählt man im Dialog „Abbrechen“, sollte die Überweisung als abgebrochen im Protokoll stehen, und es darf kein Geld fließen.
2. Normaler Durchlauf: Dieselbe Überweisung mit korrektem Namen. Erwartet ist kein Dialog der Empfängerprüfung, dann die TAN-Freigabe und die Meldung „Überweisung gesendet“.
3. Optional, Terminüberweisung: Mit Datum in der Zukunft prüfen wir auch TermUebSEPA.

Notier dir bitte jeweils:
- Kam der Dialog der Empfängerprüfung, und was stand darin (Status, vorgeschlagener Name)?
- Welche Meldung kam am Ende, und ist die Buchung im Online-Banking angekommen?
- Bei Fehlern die Zeilen aus log/bankdesk.log.

Wie sich hbci4j beim Abbruch in der Empfängerprüfung verhält (Abbruch oder Fehler), ist noch UNGEPRÜFT. Genau das zeigt Schritt 1.


