package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.DepotPositionRow;
import de.bankdesk.service.DepotService;
import de.bankdesk.service.DepotTransactionRow;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.stage.Window;
import javafx.util.StringConverter;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Controller für {@code fxml/depot.fxml} (Bereich "Depot"): Bestand eines Depots zu einem Stichtag mit Summe der
 * Kurswerte und die Wertpapierumsätze. „Depot abrufen“ ruft den Zugang des Depots ab (mit Umsätzen). Enthält keine
 * Fachlogik.
 */
@Component
public class DepotController {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final DepotService depotService;
    private final BankActions actions;

    private final ObservableList<AccountView> depots = FXCollections.observableArrayList();
    private final ObservableList<LocalDate> dates = FXCollections.observableArrayList();
    private final ObservableList<DepotPositionRow> positions = FXCollections.observableArrayList();
    private final ObservableList<DepotTransactionRow> transactions = FXCollections.observableArrayList();
    private Runnable onDataChanged = () -> { };
    /** Unterdrückt das Neuladen, während die Auswahllisten neu befüllt werden. */
    private boolean updating;

    @FXML private ComboBox<AccountView> depotBox;
    @FXML private ComboBox<LocalDate> dateBox;
    @FXML private Label title;
    @FXML private Label subtitle;
    @FXML private Label totalsLabel;
    @FXML private Label countLabel;
    @FXML private Button fetchButton;

    @FXML private TableView<DepotPositionRow> positionTable;
    @FXML private TableColumn<DepotPositionRow, String> nameColumn;
    @FXML private TableColumn<DepotPositionRow, String> isinColumn;
    @FXML private TableColumn<DepotPositionRow, String> wknColumn;
    @FXML private TableColumn<DepotPositionRow, String> quantityColumn;
    @FXML private TableColumn<DepotPositionRow, String> priceColumn;
    @FXML private TableColumn<DepotPositionRow, String> priceTimeColumn;
    @FXML private TableColumn<DepotPositionRow, BigDecimal> valueColumn;
    @FXML private TableColumn<DepotPositionRow, String> costColumn;

    @FXML private TableView<DepotTransactionRow> transactionTable;
    @FXML private TableColumn<DepotTransactionRow, String> tradeDateColumn;
    @FXML private TableColumn<DepotTransactionRow, String> txNameColumn;
    @FXML private TableColumn<DepotTransactionRow, String> txIsinColumn;
    @FXML private TableColumn<DepotTransactionRow, BigDecimal> txQuantityColumn;
    @FXML private TableColumn<DepotTransactionRow, BigDecimal> txAmountColumn;
    @FXML private TableColumn<DepotTransactionRow, String> txDetailsColumn;

    public DepotController(DepotService depotService, BankActions actions) {
        this.depotService = depotService;
        this.actions = actions;
    }

    /** Ein Abruf hat Daten geändert (andere Bereiche neu laden). */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    @FXML
    private void initialize() {
        depotBox.setItems(depots);
        depotBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(AccountView depot) {
                return depot == null ? "" : depot.accessName() + " – " + depot.displayName();
            }

            @Override
            public AccountView fromString(String text) {
                return null;
            }
        });
        dateBox.setItems(dates);
        dateBox.setCellFactory(l -> new DateCell());
        dateBox.setButtonCell(new DateCell());
        depotBox.valueProperty().addListener((o, old, depot) -> {
            if (!updating) {
                loadDepot(null);
            }
        });
        dateBox.valueProperty().addListener((o, old, date) -> {
            if (!updating) {
                loadPositions();
            }
        });

        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        isinColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().isin()));
        wknColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().wkn()));
        quantityColumn.setCellValueFactory(c -> new SimpleStringProperty(quantity(c.getValue())));
        quantityColumn.setCellFactory(c -> rightAligned());
        priceColumn.setCellValueFactory(c -> new SimpleStringProperty(price(c.getValue())));
        priceColumn.setCellFactory(c -> rightAligned());
        priceTimeColumn.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().priceTime() == null ? "" : DATE_TIME.format(c.getValue().priceTime())));
        valueColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().marketValue()));
        valueColumn.setCellFactory(c -> new AmountCell<>(DepotPositionRow::valueCurrency));
        costColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().costPrice() == null ? ""
                : Amounts.format(c.getValue().costPrice(), c.getValue().priceCurrency())));
        costColumn.setCellFactory(c -> rightAligned());
        positionTable.setItems(positions);

        tradeDateColumn.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().tradeDate() == null ? "" : DATE.format(c.getValue().tradeDate())));
        txNameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        txIsinColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().isin()));
        txQuantityColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().quantity()));
        txQuantityColumn.setCellFactory(c -> new QuantityCell());
        txAmountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().amount()));
        txAmountColumn.setCellFactory(c -> new AmountCell<>(DepotTransactionRow::currency));
        txDetailsColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().cancelled()
                ? joined("Storno", c.getValue().details()) : c.getValue().details()));
        transactionTable.setItems(transactions);
        transactionTable.setRowFactory(t -> new TableRow<>() {
            @Override
            protected void updateItem(DepotTransactionRow item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("depot-cancelled");
                if (!empty && item != null && item.cancelled()) {
                    getStyleClass().add("depot-cancelled");
                }
            }
        });

        fetchButton.disableProperty().bind(depotBox.valueProperty().isNull().or(actions.runningProperty()));
        showEmpty();
    }

    // ---- Öffentliche Steuerung (MainController) -------------------------------------------

    /** Lädt Depots, Stichtage und Daten neu; das gewählte Depot bleibt, solange es existiert. */
    void reload() {
        AccountView current = depotBox.getValue();
        selectDepot(current == null ? null : current.id());
    }

    /** Zeigt ein Depot (aus dem Bereich "Konten"), mit dem neuesten Stichtag. */
    void showDepot(long accountId) {
        selectDepot(accountId);
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onFetch() {
        AccountView depot = depotBox.getValue();
        if (depot != null) {
            actions.synchronize(window(), depot.accessId(), true, () -> {
                reload();
                onDataChanged.run();
            });
        }
    }

    // ---- Laden ----------------------------------------------------------------------------

    private void selectDepot(Long accountId) {
        LocalDate date = dateBox.getValue();
        updating = true;
        try {
            depots.setAll(depotService.depots());
            AccountView choice = depots.stream().filter(d -> Objects.equals(d.id(), accountId)).findFirst()
                    .orElse(depots.isEmpty() ? null : depots.getFirst());
            depotBox.setValue(choice);
        } finally {
            updating = false;
        }
        // Beim Neuladen desselben Depots bleibt der Stichtag, sonst der neueste.
        loadDepot(Objects.equals(accountId, idOf(depotBox.getValue())) ? date : null);
    }

    private void loadDepot(LocalDate preferredDate) {
        AccountView depot = depotBox.getValue();
        if (depot == null) {
            showEmpty();
            return;
        }
        title.setText(depot.displayName());
        subtitle.setText(depot.accessName() + " · " + depot.formattedIdentifier()
                + (depot.balance() == null ? "" : " · Depotwert " + Amounts.format(depot.balance(), depot.currency())
                + (depot.balanceTimestamp() == null ? "" : " (Stand " + DATE_TIME.format(depot.balanceTimestamp())
                + ")")));
        updating = true;
        try {
            dates.setAll(depotService.snapshotDates(depot.id()));
            dateBox.setValue(preferredDate != null && dates.contains(preferredDate) ? preferredDate
                    : dates.isEmpty() ? null : dates.getFirst());
        } finally {
            updating = false;
        }
        transactions.setAll(depotService.transactions(depot.id()));
        loadPositions();
    }

    private void loadPositions() {
        AccountView depot = depotBox.getValue();
        LocalDate date = dateBox.getValue();
        positions.setAll(depot == null || date == null ? List.of() : depotService.positions(depot.id(), date));
        // Nicht jede Bank liefert ein Kursdatum (flatex nicht); dann keine leere Spalte.
        priceTimeColumn.setVisible(positions.stream().anyMatch(p -> p.priceTime() != null));
        Map<String, BigDecimal> totals = DepotService.totalsByCurrency(positions);
        totalsLabel.setText(positions.isEmpty() ? "" : positions.size() + " Positionen · Kurswert "
                + totals.entrySet().stream().map(e -> Amounts.format(e.getValue(), e.getKey()))
                .collect(Collectors.joining(" + ")));
        countLabel.setText(transactions.size() + " Wertpapierumsätze");
    }

    private void showEmpty() {
        title.setText(depots.isEmpty() ? "Keine Depots" : "");
        subtitle.setText(depots.isEmpty()
                ? "Depots erscheinen hier, sobald ein Bank-Zugang mit Depot abgerufen wurde." : "");
        dates.clear();
        positions.clear();
        transactions.clear();
        totalsLabel.setText("");
        countLabel.setText("");
    }

    private Window window() {
        return positionTable.getScene() == null ? null : positionTable.getScene().getWindow();
    }

    // ---- Anzeige --------------------------------------------------------------------------

    private static Long idOf(AccountView view) {
        return view == null ? null : view.id();
    }

    /** Stückzahl bis sechs Nachkommastellen, Nominal mit Währung (z. B. „5.000,00 € nom.“). */
    static String quantity(DepotPositionRow row) {
        if (row.quantity() == null) {
            return "";
        }
        return row.nominal() ? Amounts.format(row.quantity(), row.valueCurrency()) + " nom."
                : formatQuantity(row.quantity());
    }

    static String price(DepotPositionRow row) {
        if (row.price() == null) {
            return "";
        }
        return row.pricePercent() ? new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY))
                .format(row.price()) + " %" : Amounts.format(row.price(), row.priceCurrency());
    }

    static String formatQuantity(BigDecimal value) {
        return new DecimalFormat("#,##0.######", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private static String joined(String first, String second) {
        return second == null || second.isBlank() ? first : first + " · " + second;
    }

    private static <S> TableCell<S, String> rightAligned() {
        TableCell<S, String> cell = new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
            }
        };
        cell.getStyleClass().add("amount");
        return cell;
    }

    /** Stückzahl mit Vorzeichen: Zugänge grün, Abgänge rot (wie Beträge). */
    private static final class QuantityCell extends TableCell<DepotTransactionRow, BigDecimal> {
        QuantityCell() {
            getStyleClass().add("amount");
        }

        @Override
        protected void updateItem(BigDecimal value, boolean empty) {
            super.updateItem(value, empty);
            getStyleClass().removeAll("amount-negative", "amount-positive");
            if (empty || value == null) {
                setText(null);
                return;
            }
            setText((value.signum() > 0 ? "+" : "") + formatQuantity(value));
            getStyleClass().add(value.signum() < 0 ? "amount-negative" : "amount-positive");
        }
    }

    private static final class DateCell extends ListCell<LocalDate> {
        @Override
        protected void updateItem(LocalDate date, boolean empty) {
            super.updateItem(date, empty);
            setText(empty || date == null ? null : DATE.format(date));
        }
    }
}
