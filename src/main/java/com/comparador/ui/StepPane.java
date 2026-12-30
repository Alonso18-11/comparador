package com.comparador.ui;

import javafx.scene.control.Button;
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
    /** The one that Enter presses. */
    final Button primary;

    StepPane(Button primary) {
        this.primary = primary;
        primary.getStyleClass().add("primary");
        mainActions.getChildren().add(primary);
        getStyleClass().add("step");
        secondaryActions.getStyleClass().add("actions");
        mainActions.getStyleClass().add("actions");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox bar = new HBox(secondaryActions, status, space, mainActions);
        bar.getStyleClass().add("bottom-bar");
        setBottom(bar);
        // The Tab key follows this order, and the content is read before the bar.
        centerProperty().addListener((property, before, center) -> {
            setBottom(null);
            setBottom(bar);
        });
    }

    /** Where the keyboard starts. Without it, the keys would go to a button of the step that was left. */
    void focusStart() {
        primary.requestFocus();
    }

    /** Only one button of the whole window can answer to Enter, even if the others are not visible. */
    void setActive(boolean active) {
        primary.setDefaultButton(active);
    }
}
