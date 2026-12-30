package com.comparador.ui;

import java.nio.file.Path;
import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser.ExtensionFilter;

/** First step: choosing both files. */
class FilesPane extends StepPane {

    final FilesStep step = new FilesStep();
    private final Runnable onChange;
    private final Button removeConfig = new Button("Quitar configuración");

    final FileSidePane left;
    final FileSidePane right;

    /**
     * @param onChange called when any file or sheet changes
     * @param onNext called when the user wants to go to the next step
     */
    FilesPane(Runnable onChange, Runnable onNext) {
        super(new Button("Siguiente"));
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
        openConfig.setOnAction(event -> chooseConfig());
        removeConfig.setOnAction(event -> {
            step.closeConfig();
            left.reload();
            right.reload();
        });
        secondaryActions.getChildren().addAll(openConfig, removeConfig);

        primary.setOnAction(event -> onNext.run());
        update();
    }

    private void chooseConfig() {
        Dialogs.openFile(getScene(), "Abrir configuración", new ExtensionFilter("Configuración", "*.yml", "*.yaml"))
                .ifPresent(this::openConfig);
    }

    void openConfig(Path file) {
        Background.run("open-config", () -> OpenedConfig.read(file), config -> {
            step.open(config);
            left.choose(ConfiguredFile.pathOf(config.config().left()));
            right.choose(ConfiguredFile.pathOf(config.config().right()));
        }, error -> Dialogs.message(getScene(), "No se pudo abrir la configuración", UserMessage.of(error)));
    }

    @Override
    void focusStart() {
        if (step.canContinue()) {
            super.focusStart();
        } else {
            left.focusStart();
        }
    }

    void clear() {
        step.closeConfig();
        left.clear();
        right.clear();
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
        String config = step.opened().map(opened -> "Configuración: " + opened.file().getFileName() + ". ").orElse("");
        status.setText(config + step.status());
        removeConfig.setVisible(!config.isEmpty());
        removeConfig.setManaged(!config.isEmpty());
        primary.setDisable(!step.canContinue());
        onChange.run();
    }
}
