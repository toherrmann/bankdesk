package de.bankdesk;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Zugangsdaten für externe Werkzeuge (DBeaver, H2-Console) auf die verschlüsselte Datenbank, z. B. bei
 * laufender App im Profil {@code dev} ({@code AUTO_SERVER=TRUE}). Aufruf: {@code ./gradlew -q --console=plain
 * dbAccess --args=test} bzw. {@code --args=prod}. Fragt das Masterpasswort auf der Konsole ab und gibt URL,
 * Benutzer und das zusammengesetzte Passwort ({@link DatabaseKey#jdbcPassword}) aus. Nichts wird gespeichert
 * oder geloggt; die Ausgabe ist so geheim wie das Masterpasswort.
 */
public final class DatabaseAccessTool {

    private DatabaseAccessTool() {
    }

    public static void main(String[] args) throws IOException {
        PrintStream out = System.out;
        DatabaseMode mode = args.length > 0 && args[0].equalsIgnoreCase("prod") ? DatabaseMode.PRODUCTION
                : DatabaseMode.TEST;
        char[] master = readPassword(out, "Masterpasswort der Datenbank " + mode.databaseName() + ": ");
        if (master == null || master.length == 0) {
            out.println("Kein Passwort eingegeben.");
            return;
        }
        char[] jdbc = DatabaseKey.jdbcPassword(master, mode);
        try {
            out.println();
            out.println("URL:      jdbc:h2:file:" + AppHome.dataDir().resolve(mode.databaseName()).toAbsolutePath()
                    + ";AUTO_SERVER=TRUE;CIPHER=AES");
            out.println("Benutzer: " + DatabaseEncryption.USER);
            out.print("Passwort: ");
            out.println(jdbc);
            out.println();
            out.println("Hinweis: Mit laufender App nur im Profil dev (AUTO_SERVER=TRUE).");
        } finally {
            Arrays.fill(master, '\0');
            Arrays.fill(jdbc, '\0');
        }
    }

    /** Verdeckt über die Konsole; unter Gradle gibt es keine, dann sichtbar über die Standardeingabe. */
    private static char[] readPassword(PrintStream out, String prompt) throws IOException {
        Console console = System.console();
        if (console != null) {
            return console.readPassword(prompt);
        }
        out.print(prompt);
        out.flush();
        String line = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        return line == null ? null : line.toCharArray();
    }
}
