package com.comparador.ui;

import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javafx.concurrent.Task;

/** Runs slow work without freezing the window. Its result is delivered where the window can be changed. */
final class Background {

    private Background() {
    }

    static <T> void run(String name, Callable<T> work, Consumer<T> onSuccess, Consumer<Throwable> onFailure) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(event -> onSuccess.accept(task.getValue()));
        task.setOnFailed(event -> onFailure.accept(task.getException()));
        Thread thread = new Thread(task, name);
        // Closing the window ends the program even if the work has not finished.
        thread.setDaemon(true);
        thread.start();
    }
}
