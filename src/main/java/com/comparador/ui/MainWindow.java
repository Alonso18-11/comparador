package com.comparador.ui;

import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/** Content of the window: one tab for each step. The ones that cannot be used yet are disabled. */
class MainWindow extends TabPane {

    final FilesPane files;

    MainWindow() {
        setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        for (Step step : Step.values()) {
            Tab tab = new Tab(step.tabTitle(), new StepPane());
            tab.setDisable(step != Step.FILES);
            getTabs().add(tab);
        }
        getTabs().get(getTabs().size() - 1).getStyleClass().add("last-tab");

        files = new FilesPane(this::filesChanged, () -> getSelectionModel().select(tab(Step.REVIEW)));
        tab(Step.FILES).setContent(files);
    }

    private Tab tab(Step step) {
        return getTabs().get(step.ordinal());
    }

    /** What came after no longer belongs to the chosen files. */
    private void filesChanged() {
        // It is also called while the first step is being created.
        tab(Step.REVIEW).setDisable(files == null || !files.canContinue());
        tab(Step.RESULT).setDisable(true);
    }
}
