package com.comparador.ui;

import com.comparador.FileComparison;
import com.comparador.ui.Problem.Group;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser.ExtensionFilter;

/** Third step: the comparison in progress and its result. */
class ResultPane extends StepPane {

    private static final Map<FileComparison.Stage, String> STAGES = new EnumMap<>(Map.of(
            FileComparison.Stage.READ_LEFT, "Leer el archivo izquierdo",
            FileComparison.Stage.READ_RIGHT, "Leer el archivo derecho",
            FileComparison.Stage.COMPARE, "Comparar los registros"));

    /** A line of the list that filters the table. Without a group, it shows all the problems. */
    private record Filter(Optional<Group> group, String label, int count) {
    }

    private final Button cancel = new Button("Cancelar");
    private final Button back = new Button("Atrás");
    private final Button saveConfig = new Button("Guardar configuración");
    private final Button restart = new Button("Nueva comparación");

    private final Label progressTitle = strong("");
    private final VBox stages = table();
    private final Node progress;

    private final Label verdictIcon = new Label();
    private final Label verdict = new Label();
    private final Label explanation = new Label();
    private final Label notes = new Label();
    private final VBox summary = table();
    private final ListView<Filter> filters = new ListView<>();
    private final Label tableTitle = strong("");
    private final TextField search = new TextField();
    private final TableView<Problem> problems = new TableView<>();
    private final Label emptyTable = new Label();
    private final VBox detail = table();
    private final VBox detailSection;
    private final Node content;
    private ResultView view;

    ResultPane(Runnable onCancel, Runnable onBack, Runnable onRestart) {
        super(new Button("Guardar Excel"));
        cancel.setCancelButton(true);
        cancel.setOnAction(event -> onCancel.run());
        back.setOnAction(event -> onBack.run());
        restart.setOnAction(event -> onRestart.run());
        primary.setOnAction(event -> save(SavedFile.EXCEL, primary));
        saveConfig.setOnAction(event -> save(SavedFile.CONFIG, saveConfig));

        progress = progress();
        detailSection = detailSection();
        content = content();
        clear();
    }

    void clear() {
        view = null;
        setCenter(null);
        secondaryActions.getChildren().clear();
        mainActions.getChildren().clear();
        problems.getItems().clear();
    }

    @Override
    void focusStart() {
        if (view == null) {
            cancel.requestFocus();
        } else {
            problems.requestFocus();
        }
    }

    // In progress

    void showProgress(String left, String right) {
        clear();
        progressTitle.setText("Comparando " + left + " con " + right);
        showStage(FileComparison.Stage.READ_LEFT);
        setCenter(progress);
        mainActions.getChildren().setAll(cancel);
    }

    void showStage(FileComparison.Stage current) {
        stages.getChildren().setAll(STAGES.entrySet().stream().map(stage -> {
            int position = stage.getKey().compareTo(current);
            HBox row = Rows.row("result-row", Rows.text(stage.getValue(), 0),
                    Rows.text(position < 0 ? "✓ Listo" : position == 0 ? "En curso" : "Pendiente", 170));
            if (position == 0) {
                row.getStyleClass().add("strong");
            }
            return row;
        }).toList());
    }

    private Node progress() {
        // The engine does not know how much is left, and an invented percentage would be a lie.
        ProgressBar bar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        bar.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label("Si los archivos son grandes puede tardar. Puedes seguir usando tu computadora.");
        hint.getStyleClass().add("secondary");
        VBox box = new VBox(progressTitle, bar, stages, hint);
        box.getStyleClass().add("content");
        box.setMaxWidth(664);
        StackPane pane = new StackPane(box);
        pane.getStyleClass().add("progress-pane");
        return pane;
    }

    // Result

    void showResult(ResultView result) {
        clear();
        view = result;
        secondaryActions.getChildren().setAll(restart);
        mainActions.getChildren().setAll(back, saveConfig, primary);

        verdict.setText(view.verdict());
        verdictIcon.setText(view.matches() ? "✓" : "✕");
        for (Label label : List.of(verdict, verdictIcon)) {
            label.getStyleClass().removeAll("matches", "does-not-match");
            label.getStyleClass().add(view.matches() ? "matches" : "does-not-match");
        }
        explanation.setText(view.explanation());
        setText(notes, String.join("\n", view.notes()));
        showSummary();

        List<Filter> lines = new ArrayList<>();
        lines.add(new Filter(Optional.empty(), "Todos los problemas", view.problemCount()));
        view.groups().forEach((group, count) -> lines.add(new Filter(Optional.of(group), group.label, count)));
        search.clear();
        filters.getItems().setAll(lines);
        filters.getSelectionModel().selectFirst();
        setCenter(content);
        showProblems();
    }

    private void save(SavedFile kind, Button button) {
        LocalDateTime date = LocalDateTime.now();
        Dialogs.saveFile(getScene(), kind.title, kind.proposedName(view, date),
                new ExtensionFilter(kind.kind, "*" + kind.extension)).ifPresent(file -> save(kind, file, date, button));
    }

    /** With many records, the Excel file can take several seconds. */
    void save(SavedFile kind, Path file, LocalDateTime date, Button button) {
        ResultView saved = view;
        button.setDisable(true);
        status.setText("Guardando…");
        Background.run("save", () -> kind.save(file, saved, date), written -> {
            finishSaving(button);
            Dialogs.message(getScene(), kind.title, kind.saved(written));
        }, error -> {
            finishSaving(button);
            Dialogs.message(getScene(), "No se pudo guardar", UserMessage.of(error));
        });
    }

    private void finishSaving(Button button) {
        button.setDisable(false);
        status.setText("");
    }

    private Node content() {
        verdictIcon.getStyleClass().add("verdict-icon");
        verdict.getStyleClass().add("verdict");
        notes.setWrapText(true);
        VBox words = new VBox(verdict, explanation);
        HBox outcome = new HBox(verdictIcon, words);
        outcome.getStyleClass().add("outcome");
        VBox left = new VBox(6, outcome, notes);
        HBox.setHgrow(left, Priority.ALWAYS);
        ScrollPane totals = new ScrollPane(summary);
        totals.getStyleClass().add("summary");
        totals.setFitToWidth(true);
        HBox top = new HBox(20, left, totals);
        // If there is little space, the table is the one that shrinks.
        top.setMinHeight(Region.USE_PREF_SIZE);

        filters.setCellFactory(list -> new FilterCell());
        filters.getSelectionModel().selectedItemProperty().addListener((property, before, chosen) -> showProblems());
        VBox.setVgrow(filters, Priority.ALWAYS);
        Label groupsTitle = strong("Problemas");
        groupsTitle.getStyleClass().add("groups-title");
        VBox groups = new VBox(6, groupsTitle, filters);
        groups.getStyleClass().add("groups");

        Label searchLabel = new Label("Buscar DNI o RUC");
        searchLabel.setLabelFor(search);
        search.setAccessibleText("Buscar DNI o RUC");
        filters.setAccessibleText("Problemas");
        problems.setAccessibleText("Lista de problemas");
        search.textProperty().addListener((property, before, text) -> showProblems());
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox above = new HBox(8, tableTitle, space, searchLabel, search);
        above.getStyleClass().add("above-table");
        prepareTable();
        VBox.setVgrow(problems, Priority.ALWAYS);
        VBox list = new VBox(6, above, problems, detailSection);
        HBox.setHgrow(list, Priority.ALWAYS);

        HBox bottom = new HBox(12, groups, list);
        VBox.setVgrow(bottom, Priority.ALWAYS);
        VBox box = new VBox(top, bottom);
        box.getStyleClass().add("content");
        return box;
    }

    private void showSummary() {
        summary.getChildren().setAll(Rows.row("table-header", Rows.text("", 0), number("Izquierda", 125),
                number("Derecha", 125), Rows.text("", 165)));
        for (ResultView.SummaryLine line : view.summary()) {
            HBox row = Rows.row("result-row", Rows.text(line.label(), 0), number(line.left(), 125),
                    number(line.right(), 125), Rows.text(line.outcome(), 165));
            highlight(row, line.different());
            summary.getChildren().add(row);
        }
    }

    private void prepareTable() {
        // The minimum widths fit in the smallest window without cutting the types or the titles.
        addColumn("Tipo", 190, 185, Problem::description);
        addColumn("Clave", 190, 130, Problem::key);
        addColumn("Fila", 80, 55, Problem::rows).getStyleClass().add("number");
        addColumn("Columna", 170, 130, Problem::column);
        addColumn("Valor izquierdo", 130, 115, Problem::left);
        addColumn("Valor derecho", 130, 115, Problem::right);
        problems.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        emptyTable.setWrapText(true);
        StackPane empty = new StackPane(emptyTable);
        empty.getStyleClass().add("empty-table");
        problems.setPlaceholder(empty);
        problems.getSelectionModel().selectedItemProperty().addListener((property, before, chosen) -> showDetail(chosen));
    }

    private TableColumn<Problem, String> addColumn(
            String title, double width, double minWidth, Function<Problem, String> value) {
        TableColumn<Problem, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setMinWidth(minWidth);
        column.setReorderable(false);
        // The engine gives them in the order of the files.
        column.setSortable(false);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        problems.getColumns().add(column);
        return column;
    }

    private void showProblems() {
        Filter filter = filters.getSelectionModel().getSelectedItem();
        if (view == null || filter == null) {
            return;
        }
        List<Problem> found = view.problems(filter.group(), search.getText());
        problems.getItems().setAll(found);
        tableTitle.setText(filter.label() + " (" + (search.getText().isBlank()
                ? String.valueOf(filter.count()) : found.size() + " de " + filter.count()) + ")");
        emptyTable.setText(view.emptyMessage(search.getText()));
        problems.getSelectionModel().selectFirst();
        problems.scrollTo(0);
        showDetail(problems.getSelectionModel().getSelectedItem());
    }

    private VBox detailSection() {
        ScrollPane scroll = new ScrollPane(detail);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("detail");
        return new VBox(6, strong("Registro elegido"), scroll);
    }

    private void showDetail(Problem problem) {
        detailSection.setVisible(problem != null);
        detailSection.setManaged(problem != null);
        if (problem == null) {
            return;
        }
        List<ResultView.DetailLine> lines = view.detail(problem);
        if (lines.isEmpty()) {
            Label several = new Label("La misma clave está en las filas " + problem.rows()
                    + ". No se compara, porque no se puede saber cuál es la correcta.");
            several.setWrapText(true);
            several.getStyleClass().add("empty-table");
            detail.getChildren().setAll(several);
            return;
        }
        detail.getChildren().setAll(Rows.row("table-header", Rows.text("Columna", 0), Rows.text("Izquierda", 0),
                Rows.text("Derecha", 0), Rows.text("", 0)));
        for (ResultView.DetailLine line : lines) {
            HBox row = Rows.row("result-row", Rows.text(line.column(), 0), Rows.text(line.left(), 0),
                    Rows.text(line.right(), 0), Rows.text(line.outcome(), 0));
            highlight(row, line.different());
            detail.getChildren().add(row);
        }
    }

    /** All the cells except the first one, which is the name. */
    private void highlight(HBox row, boolean different) {
        if (different) {
            row.getChildren().stream().skip(1).forEach(cell -> cell.getStyleClass().add("different"));
        }
    }

    private static Node number(String text, double width) {
        Node cell = Rows.text(text, width);
        cell.getStyleClass().add("number");
        return cell;
    }

    private static void setText(Label label, String text) {
        label.setText(text);
        label.setVisible(!text.isEmpty());
        label.setManaged(!text.isEmpty());
    }

    private static Label strong(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("strong");
        return label;
    }

    private static VBox table() {
        VBox table = new VBox();
        table.getStyleClass().add("table");
        return table;
    }

    private static class FilterCell extends ListCell<Filter> {
        private final Label name = new Label();
        private final Label count = new Label();
        private final HBox line = new HBox(name, new Region(), count);

        FilterCell() {
            HBox.setHgrow(line.getChildren().get(1), Priority.ALWAYS);
            line.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(Filter filter, boolean empty) {
            super.updateItem(filter, empty);
            setGraphic(empty ? null : line);
            if (!empty) {
                name.setText(filter.label());
                count.setText(String.valueOf(filter.count()));
                setAccessibleText(filter.label() + ": " + filter.count());
            }
        }
    }
}
