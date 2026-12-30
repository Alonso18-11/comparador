package com.comparador.ui;

/** Steps of a comparison, in order. Each one has its tab. */
enum Step {
    FILES("Elegir archivos"),
    REVIEW("Revisar la propuesta"),
    RESULT("Resultado");

    private final String title;

    Step(String title) {
        this.title = title;
    }

    String tabTitle() {
        return (ordinal() + 1) + ". " + title;
    }
}
