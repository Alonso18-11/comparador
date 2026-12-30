package com.comparador.ui;

import java.util.List;

/**
 * Something for the user to review in the proposal. It never prevents comparing.
 *
 * @param id identifies the notice while it is on screen
 * @param text the question or, once answered, what was decided
 * @param answers buttons to show
 * @param answered false while it is waiting for the user
 * @param canChange true if the answer can be taken back
 */
record Notice(String id, String text, List<Answer> answers, boolean answered, boolean canChange) {

    enum Answer {
        COMPARE("Sí, compararlas"),
        DO_NOT_COMPARE("No"),
        IGNORE("Sí, ignorarlas"),
        INCLUDE("No, incluirlas"),
        /** The same two for a single row. */
        IGNORE_ONE("Sí, ignorarla"),
        INCLUDE_ONE("No, incluirla"),
        USE_AMOUNT("Usar Monto"),
        KEEP_TEXT("Dejar Texto"),
        DAY_FIRST("Día/mes"),
        MONTH_FIRST("Mes/día"),
        SHOW("Ver cuáles"),
        UNDERSTOOD("Entendido");

        final String label;

        Answer(String label) {
            this.label = label;
        }
    }

    static Notice pending(String id, String text, Answer... answers) {
        return new Notice(id, text, List.of(answers), false, false);
    }

    static Notice decided(String id, String text) {
        return new Notice(id, text, List.of(), true, true);
    }

    static Notice understood(String id, String text, Answer... answers) {
        return new Notice(id, text, List.of(answers), true, false);
    }
}
