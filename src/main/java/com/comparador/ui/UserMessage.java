package com.comparador.ui;

import com.comparador.ComparatorException;

/** What the user reads when something fails. Never a stack trace. */
final class UserMessage {

    private UserMessage() {
    }

    static String of(Throwable error) {
        if (error instanceof ComparatorException) {
            return error.getMessage();
        }
        if (error instanceof OutOfMemoryError) {
            return "No alcanza la memoria para un archivo tan grande. Cierra otros programas y vuelve a intentarlo.";
        }
        return "Ocurrió un error inesperado y no se pudo terminar.";
    }
}
