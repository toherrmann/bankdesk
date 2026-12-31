package de.bankdesk.service.backup;

/** Sichern oder Zurückspielen nicht möglich; die Meldung ist für den Benutzer bestimmt und enthält nie Passwörter. */
public class BackupException extends RuntimeException {

    public BackupException(String message) {
        super(message);
    }

    public BackupException(String message, Throwable cause) {
        super(message, cause);
    }

    /** Passwort fehlt oder passt nicht; der Dialog fragt erneut. */
    public static class WrongPassword extends BackupException {

        public WrongPassword(String message) {
            super(message);
        }
    }
}
