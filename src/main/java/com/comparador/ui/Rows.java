package com.comparador.ui;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/** Builds the small tables, whose cells can have controls or colors. */
final class Rows {

    private Rows() {
    }

    static HBox row(String style, Node... cells) {
        HBox row = new HBox(cells);
        row.getStyleClass().add(style);
        return row;
    }

    /** @param width 0 to share the space that is left */
    static StackPane text(String text, double width) {
        return cell(new Label(text), width);
    }

    /** @param width 0 to share the space that is left */
    static StackPane cell(Node content, double width) {
        StackPane cell = new StackPane(content);
        cell.getStyleClass().add("cell");
        return sized(cell, width);
    }

    static <T extends Region> T sized(T cell, double width) {
        if (width > 0) {
            cell.setMinWidth(width);
            cell.setMaxWidth(width);
        } else {
            // The same base makes all of them equally wide, whatever their content.
            cell.setMinWidth(0);
            cell.setPrefWidth(100);
            cell.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(cell, Priority.ALWAYS);
        }
        return cell;
    }
}
