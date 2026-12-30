package com.comparador.ui;

import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.VBox;

/** First step: choosing both files. */
class FilesPane extends StepPane {

    private final FilesStep step = new FilesStep();
    private final Button next = new Button("Siguiente");
    private final Runnable onChange;

    final FileSidePane left;
    final FileSidePane right;

    /**
     * @param onChange called when any file or sheet changes
     * @param onNext called when the user wants to go to the next step
     */
    FilesPane(Runnable onChange, Runnable onNext) {
        this.onChange = onChange;
        left = new FileSidePane("Izquierda", step.left, this::update);
        right = new FileSidePane("Derecha", step.right, this::update);

        Label privacy = new Label("Tus archivos no salen de esta computadora.");
        privacy.getStyleClass().add("secondary");
        GridPane sides = sides();
        VBox content = new VBox(sides, privacy);
        content.getStyleClass().add("content");
        VBox.setVgrow(sides, Priority.ALWAYS);
        setCenter(content);

        Button openConfig = new Button("Abrir configuración…");
        // Available from step 5 of the stage.
        openConfig.setDisable(true);
        secondaryActions.getChildren().add(openConfig);

        next.setDefaultButton(true);
        next.setOnAction(event -> onNext.run());
        mainActions.getChildren().add(next);
        update();
    }

    boolean canContinue() {
        return step.canContinue();
    }

    private GridPane sides() {
        GridPane sides = new GridPane();
        sides.getStyleClass().add("sides");
        for (int i = 0; i < 2; i++) {
            ColumnConstraints half = new ColumnConstraints();
            half.setPercentWidth(50);
            sides.getColumnConstraints().add(half);
        }
        RowConstraints height = new RowConstraints();
        height.setVgrow(Priority.ALWAYS);
        height.setValignment(VPos.TOP);
        sides.getRowConstraints().add(height);
        sides.addRow(0, left, right);
        return sides;
    }

    private void update() {
        status.setText(step.status());
        next.setDisable(!step.canContinue());
        onChange.run();
    }
}
