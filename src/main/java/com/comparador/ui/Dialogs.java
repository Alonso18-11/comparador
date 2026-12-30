package com.comparador.ui;

import java.io.File;
import java.nio.file.Path;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.stage.FileChooser;
import javafx.stage.FileChooser.ExtensionFilter;

/** Windows that open over the main one. */
final class Dialogs {

    /** Folder of the last file chosen. Forgotten when the program closes. */
    private static File lastFolder;

    private Dialogs() {
    }

    static Optional<Path> openFile(Scene owner, String title, ExtensionFilter... filters) {
        FileChooser chooser = chooser(title, filters);
        return chosen(chooser.showOpenDialog(owner.getWindow()));
    }

    static Optional<Path> saveFile(Scene owner, String title, String name, ExtensionFilter filter) {
        FileChooser chooser = chooser(title, filter);
        chooser.setInitialFileName(name);
        return chosen(chooser.showSaveDialog(owner.getWindow()));
    }

    private static FileChooser chooser(String title, ExtensionFilter... filters) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().addAll(filters);
        if (lastFolder != null && lastFolder.isDirectory()) {
            chooser.setInitialDirectory(lastFolder);
        }
        return chooser;
    }

    private static Optional<Path> chosen(File file) {
        if (file != null) {
            lastFolder = file.getParentFile();
        }
        return Optional.ofNullable(file).map(File::toPath);
    }

    static void message(Scene owner, String title, String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setPrefWidth(560);
        show(owner, title, label);
    }

    /** Does not wait until it is closed. */
    static void show(Scene owner, String title, Node content) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner.getWindow());
        dialog.setTitle(title);
        dialog.getDialogPane().getStylesheets().addAll(owner.getStylesheets());
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType("Cerrar", ButtonType.CLOSE.getButtonData()));
        dialog.show();
    }
}
