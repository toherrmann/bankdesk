## Tests

- Unit-Tests für Services und Repositories zuerst schreiben, dann implementieren.
- UI-Tests mit TestFX: FXML mit einem von Hand gebauten Controller laden (`ui/FxTestSupport`), Services als Mockito-Mocks.
- Alle Tests laufen gegen `MockBankConnector` oder einen Mockito-Mock von `BankConnector`, nie gegen eine echte Bank.

