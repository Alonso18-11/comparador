package com.comparador.ui;

import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** Common shape of every step: its content and, always visible below, the bar with the actions. */
class StepPane extends BorderPane {

    /** Secondary actions go to the left, before the status message. */
    final HBox secondaryActions = new HBox();
    final Label status = new Label();
    /** Going back and forward goes to the right. */
    final HBox mainActions = new HBox();

    StepPane() {
        getStyleClass().add("step");
        secondaryActions.getStyleClass().add("actions");
        mainActions.getStyleClass().add("actions");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox bar = new HBox(secondaryActions, status, space, mainActions);
        bar.getStyleClass().add("bottom-bar");
        setBottom(bar);
    }
}
