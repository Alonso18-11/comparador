package com.comparador;

/** The comparison cannot run. The message is shown to the user, so it is written in Spanish. */
public class ComparatorException extends RuntimeException {

    public ComparatorException(String message) {
        super(message);
    }

    public ComparatorException(String message, Throwable cause) {
        super(message, cause);
    }
}
