package com.comparador.ui;

import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/** Content of the window: one tab for each step. The ones that cannot be used yet are disabled. */
class MainWindow extends TabPane {

    MainWindow() {
        setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        for (Step step : Step.values()) {
            Tab tab = new Tab(step.tabTitle(), new StepPane());
            tab.setDisable(step != Step.FILES);
            getTabs().add(tab);
        }
        getTabs().get(getTabs().size() - 1).getStyleClass().add("last-tab");
    }
}
