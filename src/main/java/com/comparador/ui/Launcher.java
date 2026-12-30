package com.comparador.ui;

import javafx.application.Application;

/**
 * Desktop entry point. It is not the {@link Application} itself because Java refuses to start one directly
 * when JavaFX is inside the same .jar.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(ComparadorApp.class, args);
    }
}
