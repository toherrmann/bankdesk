package de.bankdesk.service;

import java.io.Serial;
import java.util.List;

/** Eingaben sind ungültig. {@link #errors()} enthält die einzelnen Meldungen für die Oberfläche. */
public class ValidationException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final List<String> errors;

    public ValidationException(List<String> errors) {
        super(String.join("\n", errors));
        this.errors = List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
