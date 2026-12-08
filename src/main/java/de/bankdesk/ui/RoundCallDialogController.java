package de.bankdesk.ui;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** Controller für {@code fxml/roundcall-dialog.fxml}: Zusammenfassung eines Kontenrundrufs (nur Anzeige). */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class RoundCallDialogController {

    @FXML private Label headlineLabel;
    @FXML private TableView<RoundCallReport.Row> resultTable;
    @FXML private TableColumn<RoundCallReport.Row, String> accessColumn;
    @FXML private TableColumn<RoundCallReport.Row, String> accountColumn;
    @FXML private TableColumn<RoundCallReport.Row, String> ibanColumn;
    @FXML private TableColumn<RoundCallReport.Row, BigDecimal> balanceColumn;
    @FXML private TableColumn<RoundCallReport.Row, String> newBookingsColumn;
    @FXML private TableColumn<RoundCallReport.Row, String> resultColumn;
    @FXML private VBox messageBox;
    @FXML private ListView<String> messageList;

    @FXML
    private void initialize() {
        accessColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().access()));
        accountColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().account()));
        ibanColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().iban()));
        balanceColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().balance()));
        balanceColumn.setCellFactory(c -> new AmountCell<>(RoundCallReport.Row::currency));
        newBookingsColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().newBookings()));
        resultColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().result()));
        resultTable.setRowFactory(table -> new TableRow<>() {
            @Override
            protected void updateItem(RoundCallReport.Row row, boolean empty) {
                super.updateItem(row, empty);
                getStyleClass().remove("roundcall-problem");
                if (!empty && row != null && row.problem()) {
                    getStyleClass().add("roundcall-problem");
                }
            }
        });
        // Lange Meldungen der Bank umbrechen statt abschneiden
        messageList.setCellFactory(list -> new ListCell<>() {
            {
                setWrapText(true);
                prefWidthProperty().bind(list.widthProperty().subtract(20));
            }

            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(empty ? null : text);
            }
        });
    }

    void init(RoundCallReport report) {
        headlineLabel.setText(report.headline());
        resultTable.setItems(FXCollections.observableArrayList(report.rows()));
        List<String> messages = report.messages();
        messageList.setItems(FXCollections.observableArrayList(messages));
        messageBox.setVisible(!messages.isEmpty());
        messageBox.setManaged(!messages.isEmpty());
    }

    @FXML
    private void onClose() {
        ((Stage) headlineLabel.getScene().getWindow()).close();
    }
}
