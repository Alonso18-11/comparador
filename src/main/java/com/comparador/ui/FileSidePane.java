package com.comparador.ui;

import com.comparador.draft.SourceFile;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import javafx.concurrent.Task;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/** One side of the first step: its file, and what was read from it or why it could not be read. */
class FileSidePane extends VBox {

    private static final String NO_VALUE = "—";
    /** Folder of the last file chosen in either side. Forgotten when the program closes. */
    private static File lastFolder;

    private final String title;
    private final FileSide side;
    private final Runnable onChange;
    private final TextField pathField = new TextField();
    private final StackPane panel = new StackPane();
    private final Label records = new Label();
    private final Label firstRow = new Label();
    private final Label sheetError = new Label();

    FileSidePane(String title, FileSide side, Runnable onChange) {
        this.title = title;
        this.side = side;
        this.onChange = onChange;

        Label heading = heading(title);
        heading.setLabelFor(pathField);
        pathField.setEditable(false);
        pathField.setPromptText("Ningún archivo elegido");
        HBox.setHgrow(pathField, Priority.ALWAYS);
        Button browse = new Button("Buscar…");
        browse.setAccessibleText("Buscar el archivo: " + title);
        browse.setOnAction(event -> browse());
        HBox chooser = new HBox(pathField, browse);
        chooser.getStyleClass().add("chooser");

        records.getStyleClass().add("strong");
        firstRow.getStyleClass().add("strong");
        sheetError.getStyleClass().add("error-text");
        sheetError.setWrapText(true);
        panel.getStyleClass().add("panel");
        panel.setOnDragOver(this::acceptFile);
        panel.setOnDragDropped(this::dropFile);
        VBox.setVgrow(panel, Priority.ALWAYS);

        getStyleClass().add("side");
        getChildren().addAll(heading, chooser, panel);
        show();
    }

    /** Reads the file without freezing the window. */
    void choose(Path path) {
        int attempt = side.startReading(path);
        Task<SourceFile> reading = new Task<>() {
            @Override
            protected SourceFile call() {
                return SourceFile.read(path);
            }
        };
        reading.setOnSucceeded(event -> {
            side.loaded(attempt, reading.getValue());
            show();
        });
        reading.setOnFailed(event -> {
            side.failed(attempt, reading.getException());
            show();
        });
        Thread thread = new Thread(reading, "read-file");
        // Closing the window ends the program even if a file is still being read.
        thread.setDaemon(true);
        thread.start();
        show();
    }

    private void browse() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Elegir archivo: " + title);
        chooser.getExtensionFilters().addAll(
                // .xls is offered too: choosing one explains how to convert it.
                new FileChooser.ExtensionFilter("CSV o Excel", "*.csv", "*.txt", "*.xlsx", "*.xls"),
                new FileChooser.ExtensionFilter("Todos los archivos", "*.*"));
        if (lastFolder != null && lastFolder.isDirectory()) {
            chooser.setInitialDirectory(lastFolder);
        }
        File file = chooser.showOpenDialog(getScene().getWindow());
        if (file != null) {
            lastFolder = file.getParentFile();
            choose(file.toPath());
        }
    }

    private void acceptFile(DragEvent event) {
        // With two or more it would not be clear which one goes to this side.
        if (event.getDragboard().getFiles().size() == 1) {
            event.acceptTransferModes(TransferMode.COPY);
        }
        event.consume();
    }

    private void dropFile(DragEvent event) {
        List<File> files = event.getDragboard().getFiles();
        if (files.size() == 1) {
            choose(files.get(0).toPath());
        }
        event.setDropCompleted(files.size() == 1);
        event.consume();
    }

    private void show() {
        pathField.setText(side.path() == null ? "" : side.path().toString());
        panel.getChildren().setAll(switch (side.state()) {
            case EMPTY -> hint("Arrastra aquí un archivo CSV o Excel");
            case READING -> hint("Leyendo " + side.path().getFileName() + "…");
            case FAILED -> scrollable(errorContent());
            case READY -> scrollable(fileContent());
        });
        onChange.run();
    }

    private Label hint(String text) {
        Label hint = new Label(text);
        hint.getStyleClass().add("secondary");
        return hint;
    }

    private Label heading(String text) {
        Label heading = new Label(text);
        heading.getStyleClass().add("strong");
        return heading;
    }

    private ScrollPane scrollable(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        return scroll;
    }

    private Node errorContent() {
        Label message = new Label(side.error());
        message.setWrapText(true);
        Label advice = new Label("Corrige el archivo, guárdalo y vuelve a cargarlo. También puedes buscar otro archivo.");
        advice.setWrapText(true);
        Button reload = new Button("Volver a cargar");
        reload.setOnAction(event -> choose(side.path()));
        VBox text = new VBox(heading("No se pudo leer " + side.path().getFileName()), message, advice, reload);
        text.getStyleClass().add("error-content");
        HBox.setHgrow(text, Priority.ALWAYS);

        Label icon = new Label("✕");
        icon.getStyleClass().add("error-icon");
        HBox content = new HBox(icon, text);
        content.getStyleClass().add("error-panel");
        return content;
    }

    private Node fileContent() {
        GridPane facts = new GridPane();
        for (int width : new int[] {45, 55}) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(width);
            facts.getColumnConstraints().add(column);
        }
        addFact(facts, "Archivo", new Label(side.path().getFileName().toString()));
        addFact(facts, "Cantidad de registros", records);
        addFact(facts, "La tabla empieza en la fila", firstRow);

        VBox content = new VBox(facts);
        if (!side.file().sheets().isEmpty()) {
            VBox sheets = new VBox(heading("Hojas que se van a usar"));
            sheets.getStyleClass().add("sheets");
            side.file().sheets().forEach(sheet -> sheets.getChildren().add(sheetOption(sheet)));
            sheets.getChildren().add(sheetError);
            content.getChildren().add(sheets);
        }
        showSelection();
        return content;
    }

    private void addFact(GridPane facts, String name, Label value) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("secondary");
        int row = facts.getRowCount();
        int column = 0;
        for (Label label : List.of(nameLabel, value)) {
            StackPane cell = new StackPane(label);
            cell.getStyleClass().add("fact");
            facts.add(cell, column++, row);
        }
    }

    private Node sheetOption(SourceFile.Sheet sheet) {
        CheckBox option = new CheckBox(sheet.name() + " (" + describe(sheet) + ")");
        // A name such as "Pagos_2026" must not lose its underscore.
        option.setMnemonicParsing(false);
        option.setSelected(side.chosenSheets().contains(sheet.name()));
        option.setDisable(!sheet.canBeUsed());
        option.selectedProperty().addListener((property, before, chosen) -> {
            side.chooseSheet(sheet.name(), chosen);
            // Only the values change: drawing everything again would take the keyboard focus away.
            showSelection();
            onChange.run();
        });
        if (sheet.error().isEmpty()) {
            return option;
        }
        Label reason = new Label(sheet.error().get());
        reason.getStyleClass().add("secondary");
        reason.setWrapText(true);
        return new VBox(option, reason);
    }

    private static String describe(SourceFile.Sheet sheet) {
        if (sheet.error().isPresent()) {
            return "no se puede leer";
        }
        if (sheet.empty()) {
            return "vacía";
        }
        return sheet.records() == 1 ? "1 registro" : sheet.records() + " registros";
    }

    private void showSelection() {
        records.setText(side.selection().map(found -> String.valueOf(found.records())).orElse(NO_VALUE));
        firstRow.setText(side.selection().map(found -> String.valueOf(found.firstRow())).orElse(NO_VALUE));
        sheetError.setText(side.sheetError().orElse(""));
        sheetError.setVisible(side.sheetError().isPresent());
        sheetError.setManaged(side.sheetError().isPresent());
    }
}
