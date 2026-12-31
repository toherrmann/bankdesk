package de.bankdesk.service.backup;

import lombok.experimental.UtilityClass;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tabellen der Datenbank, gelesen aus {@code INFORMATION_SCHEMA}: Neue Tabellen und Spalten sind damit ohne Codeänderung
 * in jeder Sicherung. Ein neuer SQL-Typ braucht einen Eintrag in {@link #toJson} und {@link #fromJson} (der
 * Rundlauf-Test schlägt sonst fehl). Beträge stehen als Text in JSON, nie als Gleitkommazahl.
 */
@UtilityClass
class BackupTables {

    private static final String FLYWAY_TABLE = "flyway_schema_history";
    private static final int BATCH = 500;
    private static final JsonMapper JSON = BackupManifest.JSON;

    record Column(String name, String type) {
    }

    /** @param name Name wie in der Datenbank */
    record Table(String name, List<Column> columns) {

        String key() {
            return name.toLowerCase(Locale.ROOT);
        }

        private String columnList() {
            return columns.stream().map(c -> quote(c.name())).collect(Collectors.joining(", "));
        }

        private String insert() {
            return "INSERT INTO " + quote(name) + " (" + columnList() + ") VALUES ("
                    + columns.stream().map(c -> "?").collect(Collectors.joining(", ")) + ")";
        }

        private String select() {
            return "SELECT " + columnList() + " FROM " + quote(name) + " ORDER BY 1" + (columns.size() > 1 ? ", 2" : "");
        }
    }

    /** JSON einer Tabelle und ihre Zeilenzahl. */
    record Exported(byte[] json, int rows) {
    }

    /** Alle Tabellen, verwiesene zuerst (Reihenfolge zum Einfügen; zum Leeren umgekehrt). */
    static List<Table> tables(Connection connection) throws SQLException {
        Map<String, List<Column>> columns = new LinkedHashMap<>();
        query(connection, """
                SELECT c.TABLE_NAME, c.COLUMN_NAME, c.DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS c
                JOIN INFORMATION_SCHEMA.TABLES t ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME
                WHERE t.TABLE_SCHEMA = 'PUBLIC' AND t.TABLE_TYPE = 'BASE TABLE' AND c.IS_GENERATED = 'NEVER'
                ORDER BY c.TABLE_NAME, c.ORDINAL_POSITION""", row -> {
            if (!FLYWAY_TABLE.equalsIgnoreCase(row.getString(1))) {
                columns.computeIfAbsent(row.getString(1), name -> new ArrayList<>())
                        .add(new Column(row.getString(2), row.getString(3)));
            }
        });
        Map<String, Set<String>> parents = new HashMap<>();
        query(connection, """
                SELECT child.TABLE_NAME, parent.TABLE_NAME FROM INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS r
                JOIN INFORMATION_SCHEMA.TABLE_CONSTRAINTS child
                  ON child.CONSTRAINT_SCHEMA = r.CONSTRAINT_SCHEMA AND child.CONSTRAINT_NAME = r.CONSTRAINT_NAME
                JOIN INFORMATION_SCHEMA.TABLE_CONSTRAINTS parent
                  ON parent.CONSTRAINT_SCHEMA = r.UNIQUE_CONSTRAINT_SCHEMA
                 AND parent.CONSTRAINT_NAME = r.UNIQUE_CONSTRAINT_NAME
                WHERE r.CONSTRAINT_SCHEMA = 'PUBLIC'""", row -> {
            if (!row.getString(1).equals(row.getString(2))) {
                parents.computeIfAbsent(row.getString(1), name -> new HashSet<>()).add(row.getString(2));
            }
        });
        List<Table> ordered = new ArrayList<>();
        Set<String> done = new HashSet<>();
        while (ordered.size() < columns.size()) {
            int before = ordered.size();
            columns.forEach((name, cols) -> {
                if (!done.contains(name) && done.containsAll(parents.getOrDefault(name, Set.of()))) {
                    done.add(name);
                    ordered.add(new Table(name, List.copyOf(cols)));
                }
            });
            if (ordered.size() == before) {
                throw new IllegalStateException("Tabellen verweisen im Kreis aufeinander.");
            }
        }
        return ordered;
    }

    /** Tabelle als JSON: Spalten mit SQL-Typ, dann je Datensatz eine Zeile. */
    static Exported export(Connection connection, Table table) throws SQLException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Map<String, String>> columns = table.columns().stream().map(c -> {
            Map<String, String> column = new LinkedHashMap<>();
            column.put("name", c.name().toLowerCase(Locale.ROOT));
            column.put("type", c.type());
            return column;
        }).toList();
        out.writeBytes(("{\n\"table\": " + JSON.writeValueAsString(table.key()) + ",\n\"columns\": "
                + JSON.writeValueAsString(columns) + ",\n\"rows\": [").getBytes(StandardCharsets.UTF_8));
        int[] rows = {0};
        query(connection, table.select(), row -> {
            Map<String, Object> values = new LinkedHashMap<>();
            for (int i = 0; i < table.columns().size(); i++) {
                Column column = table.columns().get(i);
                values.put(column.name().toLowerCase(Locale.ROOT), toJson(column, row, i + 1));
            }
            out.writeBytes((rows[0]++ == 0 ? "\n" : ",\n").getBytes(StandardCharsets.UTF_8));
            out.writeBytes(JSON.writeValueAsBytes(values));
        });
        out.writeBytes("\n]\n}\n".getBytes(StandardCharsets.UTF_8));
        return new Exported(out.toByteArray(), rows[0]);
    }

    /**
     * Fügt die Zeilen aus JSON ein. Spalten, die das Schema nicht kennt, sind nur leer erlaubt (Reste aus der Zeit vor
     * Flyway); mit Werten bricht es ab, statt Daten stillschweigend zu verlieren.
     */
    static void load(Connection connection, Table table, JsonNode json) throws SQLException {
        Set<String> known = table.columns().stream().map(c -> c.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        try (PreparedStatement insert = connection.prepareStatement(table.insert())) {
            int pending = 0;
            for (JsonNode row : json.path("rows")) {
                for (Map.Entry<String, JsonNode> field : row.properties()) {
                    if (!known.contains(field.getKey()) && !field.getValue().isNull()) {
                        throw new BackupException("Unbekannte Spalte „" + field.getKey() + "“ in Tabelle „"
                                + table.key() + "“.");
                    }
                }
                for (int i = 0; i < table.columns().size(); i++) {
                    Column column = table.columns().get(i);
                    JsonNode value = row.get(column.name().toLowerCase(Locale.ROOT));
                    if (value == null) {
                        throw new BackupException("Spalte „" + column.name().toLowerCase(Locale.ROOT)
                                + "“ fehlt in Tabelle „" + table.key() + "“.");
                    }
                    insert.setObject(i + 1, fromJson(column, value));
                }
                insert.addBatch();
                if (++pending % BATCH == 0) {
                    insert.executeBatch();
                }
            }
            insert.executeBatch();
        }
    }

    /** Kopiert alle Zeilen einer Tabelle in die gleichnamige der anderen Datenbank und vergleicht die Anzahl. */
    static void copy(Connection from, Table table, Connection to) throws SQLException {
        try (PreparedStatement insert = to.prepareStatement(table.insert())) {
            int[] pending = {0};
            query(from, table.select(), row -> {
                for (int i = 0; i < table.columns().size(); i++) {
                    insert.setObject(i + 1, value(table.columns().get(i), row, i + 1));
                }
                insert.addBatch();
                if (++pending[0] % BATCH == 0) {
                    insert.executeBatch();
                }
            });
            insert.executeBatch();
        }
        if (count(from, table) != count(to, table)) {
            throw new BackupException("Tabelle „" + table.key() + "“ wurde nicht vollständig übernommen.");
        }
    }

    static void clear(Connection connection, Table table) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM " + quote(table.name()));
        }
    }

    static long count(Connection connection, Table table) throws SQLException {
        return number(connection, "SELECT COUNT(*) FROM " + quote(table.name()));
    }

    /**
     * Setzt die Sequenzen in {@code target} über die höchste ID in {@code data}, nie zurück. Hibernate vergibt zu einem
     * Sequenzwert auch die IDs bis eine Schrittweite darunter, deshalb zwei Schritte Abstand. Schreibt in H2 sofort
     * fest (DDL), darf also nicht in einer Transaktion mit Daten laufen.
     */
    static void raiseSequences(Connection data, List<Table> tables, Connection target) throws SQLException {
        Map<String, long[]> sequences = new HashMap<>();
        query(target, "SELECT SEQUENCE_NAME, BASE_VALUE, INCREMENT FROM INFORMATION_SCHEMA.SEQUENCES "
                + "WHERE SEQUENCE_SCHEMA = 'PUBLIC'", row ->
                sequences.put(row.getString(1).toLowerCase(Locale.ROOT), new long[]{row.getLong(2), row.getLong(3)}));
        for (Table table : tables) {
            long[] sequence = sequences.get(table.key() + "_seq");
            Column id = table.columns().stream().filter(c -> c.name().equalsIgnoreCase("id")).findFirst().orElse(null);
            if (sequence == null || id == null) {
                continue;
            }
            long highest = number(data, "SELECT COALESCE(MAX(" + quote(id.name()) + "), 0) FROM " + quote(table.name()));
            long next = highest + 2 * sequence[1];
            if (next > sequence[0]) {
                try (Statement statement = target.createStatement()) {
                    statement.execute("ALTER SEQUENCE " + table.key() + "_seq RESTART WITH " + next);
                }
            }
        }
    }

    private static Object toJson(Column column, ResultSet row, int index) throws SQLException {
        Object value = value(column, row, index);
        return switch (value) {
            case null -> null;
            case BigDecimal decimal -> decimal.toPlainString();
            case LocalDate date -> date.toString();
            case LocalDateTime time -> time.toString();
            case byte[] bytes -> Base64.getEncoder().encodeToString(bytes);
            default -> value; // Zahl, Wahrheitswert, Text
        };
    }

    private static Object value(Column column, ResultSet row, int index) throws SQLException {
        return switch (column.type()) {
            case "BIGINT" -> row.getObject(index, Long.class);
            case "INTEGER" -> row.getObject(index, Integer.class);
            case "BOOLEAN" -> row.getObject(index, Boolean.class);
            case "NUMERIC", "DECIMAL" -> row.getBigDecimal(index);
            case "CHARACTER VARYING" -> row.getString(index);
            case "DATE" -> row.getObject(index, LocalDate.class);
            case "TIMESTAMP" -> row.getObject(index, LocalDateTime.class);
            case "BINARY VARYING" -> row.getBytes(index);
            default -> throw unsupported(column);
        };
    }

    private static Object fromJson(Column column, JsonNode value) {
        if (value.isNull()) {
            return null;
        }
        return switch (column.type()) {
            case "BIGINT" -> value.asLong();
            case "INTEGER" -> value.asInt();
            case "BOOLEAN" -> value.asBoolean();
            case "NUMERIC", "DECIMAL" -> new BigDecimal(value.asString());
            case "CHARACTER VARYING" -> value.asString();
            case "DATE" -> LocalDate.parse(value.asString());
            case "TIMESTAMP" -> LocalDateTime.parse(value.asString());
            case "BINARY VARYING" -> Base64.getDecoder().decode(value.asString());
            default -> throw unsupported(column);
        };
    }

    private static IllegalStateException unsupported(Column column) {
        return new IllegalStateException("Spaltentyp " + column.type() + " (" + column.name()
                + ") wird von der Datensicherung noch nicht unterstützt.");
    }

    private static String quote(String name) {
        return '"' + name.replace("\"", "\"\"") + '"';
    }

    private static long number(Connection connection, String sql) throws SQLException {
        long[] result = {0};
        query(connection, sql, row -> result[0] = row.getLong(1));
        return result[0];
    }

    private interface RowHandler {
        void handle(ResultSet row) throws SQLException;
    }

    private static void query(Connection connection, String sql, RowHandler handler) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                handler.handle(rows);
            }
        }
    }
}
