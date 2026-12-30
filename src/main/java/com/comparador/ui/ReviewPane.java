package com.comparador.ui;

import com.comparador.compare.ColumnRule.Type;
import com.comparador.config.ComparisonConfig;
import com.comparador.draft.ComparisonProposal;
import com.comparador.ui.Notice.Answer;
import com.comparador.ui.ReviewStep.ColumnsRow;
import com.comparador.ui.ReviewStep.EquivalentRow;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/** Second step: reviewing and correcting the proposal. */
class ReviewPane extends StepPane {

    private static final List<Type> KEY_TYPES = List.of(Type.TEXT, Type.DATE);
    private static final List<Type> COMPARED_TYPES = List.of(Type.AMOUNT, Type.TEXT, Type.DATE);

    private final Runnable onChange;
    private final Consumer<ComparisonConfig> onCompare;
    private final Label problem = new Label();
    private final Label noticesTitle = new Label();
    private final VBox notices = new VBox();
    private final VBox keyTable = new VBox();
    private final VBox comparedTable = new VBox();
    private final VBox equivalentsTable = new VBox();
    private final Label notes = new Label();
    private final ScrollPane scroll = new ScrollPane();
    private ReviewStep step;
    private int attempt;

    /**
     * @param onChange called when the user changes something that affects the result
     * @param onCompare receives the reviewed configuration
     */
    ReviewPane(Runnable onChange, Runnable onBack, Consumer<ComparisonConfig> onCompare) {
        super(new Button("Comparar"));
        this.onChange = onChange;
        this.onCompare = onCompare;

        Button back = new Button("Atrás");
        back.setOnAction(event -> onBack.run());
        mainActions.getChildren().add(0, back);
        primary.setOnAction(event -> compare());

        problem.getStyleClass().addAll("error-text", "strong");
        problem.setWrapText(true);
        noticesTitle.getStyleClass().add("strong");
        notes.getStyleClass().add("secondary");
        notes.setWrapText(true);
        notices.getStyleClass().add("table");

        VBox main = new VBox(
                section("Qué identifica cada registro", keyTable, addButton(() -> step.key), null),
                section("Qué se compara", comparedTable, addButton(() -> step.compared),
                        "Tolerancia: diferencia máxima que aceptas en un monto."),
                notes);
        main.getStyleClass().add("sections");
        HBox.setHgrow(main, Priority.ALWAYS);

        Button addPair = new Button("Agregar fila");
        addPair.setOnAction(event -> {
            List<String> columns = step.textColumns();
            step.equivalents.add(new EquivalentRow(columns.size() == 1 ? columns.get(0) : null, "", ""));
            showEquivalents();
            changed();
        });
        VBox equivalents = section("Valores equivalentes", equivalentsTable, addPair, null);
        Label hint = new Label("Los dos valores de cada fila se toman como iguales, solo en esa columna.");
        hint.getStyleClass().add("secondary");
        hint.setWrapText(true);
        equivalents.getChildren().add(hint);
        equivalents.getStyleClass().add("equivalents");

        HBox tables = new HBox(main, equivalents);
        tables.getStyleClass().add("tables");
        VBox review = new VBox(problem, new VBox(6, noticesTitle, notices), tables);
        review.getStyleClass().addAll("content", "review");
        scroll.setContent(review);
        scroll.setFitToWidth(true);
        clear();
    }

    /** The files have changed, so the proposal is no longer valid. */
    void clear() {
        attempt++;
        step = null;
        primary.setDisable(true);
        status.setText("");
        setCenter(null);
    }

    boolean isEmpty() {
        return getCenter() == null;
    }

    /** Prepares the proposal, which can take several seconds. */
    void load(FilesStep files) {
        clear();
        Optional<ReviewStep> opened = files.openedReview();
        if (opened.isPresent()) {
            show(opened.get());
            return;
        }
        FileSide left = files.left;
        FileSide right = files.right;
        int number = attempt;
        setCenter(message("Preparando la propuesta…", "secondary"));
        var leftFile = left.file();
        var rightFile = right.file();
        List<String> leftSheets = left.chosenSheets();
        List<String> rightSheets = right.chosenSheets();
        Background.run("prepare-proposal",
                () -> new ReviewStep(ComparisonProposal.create(leftFile, leftSheets, rightFile, rightSheets)),
                loaded -> {
                    if (number == attempt) {
                        show(loaded);
                    }
                },
                error -> {
                    if (number == attempt) {
                        setCenter(message(UserMessage.of(error), "error-text"));
                    }
                });
    }

    private void show(ReviewStep loaded) {
        step = loaded;
        setCenter(scroll);
        scroll.setVvalue(0);
        primary.setDisable(false);
        showProblem(null);
        showTables();
        notes.setText(String.join("\n", step.notes()));
        showNotices();
        // The user could be in another step by now.
        if (primary.isDefaultButton()) {
            focusStart();
        }
    }

    ReviewStep step() {
        return step;
    }

    /** The arrows move the page, Tab goes to the first notice and Enter compares. */
    @Override
    void focusStart() {
        scroll.requestFocus();
    }

    /** The first notice without an answer, which are the ones above, or the page if there is none. */
    private void focusPending() {
        Node next = step.pendingCount() == 0 ? null : notices.lookup(".button");
        if (next == null) {
            focusStart();
        } else {
            next.requestFocus();
        }
    }

    private Node message(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        StackPane pane = new StackPane(label);
        pane.getStyleClass().add("content");
        return pane;
    }

    private void compare() {
        Optional<String> found = step.problem();
        showProblem(found.orElse(null));
        if (found.isEmpty()) {
            onCompare.accept(step.config());
        }
    }

    /** @param text what to correct, or null if there is nothing */
    void showProblem(String text) {
        problem.setText(text == null ? "" : text);
        problem.setVisible(text != null);
        problem.setManaged(text != null);
        if (text != null) {
            scroll.setVvalue(0);
        }
    }

    private void changed() {
        showProblem(null);
        showNotices();
        onChange.run();
    }

    // Notices

    private void showNotices() {
        List<Notice> current = step.notices();
        int pending = step.pendingCount();
        noticesTitle.setText("Por revisar (" + pending + ")");
        notices.getChildren().setAll(current.stream().map(this::noticeRow).toList());
        if (current.isEmpty()) {
            Label nothing = new Label("No hay nada por revisar.");
            nothing.getStyleClass().addAll("secondary", "notice");
            notices.getChildren().add(nothing);
        }
        status.setText(step.status());
    }

    private Node noticeRow(Notice notice) {
        Label icon = new Label(notice.answered() ? "✓" : "!");
        icon.getStyleClass().add(notice.answered() ? "done-icon" : "warning-icon");
        Label text = new Label(notice.text());
        text.setWrapText(true);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(icon, text);
        for (Answer answer : notice.answers()) {
            row.getChildren().add(button(answer.label, () -> answer(notice, answer)));
        }
        if (notice.canChange()) {
            row.getChildren().add(button("Cambiar", () -> {
                step.takeBack(notice.id());
                showTables();
                changed();
            }));
        }
        row.getStyleClass().add("notice");
        return row;
    }

    private void answer(Notice notice, Answer answer) {
        if (answer == Answer.SHOW) {
            showLostZeros();
            return;
        }
        step.answer(notice.id(), answer);
        if (answer == Answer.UNDERSTOOD) {
            // It only informs, so the result is still valid.
            showNotices();
        } else {
            showTables();
            changed();
        }
    }

    private void showLostZeros() {
        ListView<String> records = new ListView<>();
        step.proposal().lostZeros().forEach(record ->
                records.getItems().add(record.left() + "   ≠   " + record.right()));
        records.setPrefSize(560, 320);
        Label title = new Label("A la izquierda del signo, la clave del archivo izquierdo. A la derecha, la del derecho.");
        title.getStyleClass().add("secondary");
        VBox content = new VBox(8, title, records);

        Dialogs.show(getScene(), "Registros que perdieron los ceros iniciales", content);
    }

    // Tables

    private VBox section(String title, VBox table, Button add, String hint) {
        Label heading = new Label(title);
        heading.getStyleClass().add("strong");
        table.getStyleClass().add("table");
        HBox below = new HBox(add);
        below.getStyleClass().add("below-table");
        if (hint != null) {
            Label label = new Label(hint);
            label.getStyleClass().add("secondary");
            below.getChildren().add(label);
        }
        VBox section = new VBox(heading, table, below);
        section.getStyleClass().add("section");
        return section;
    }

    private Button addButton(Supplier<List<ColumnsRow>> rows) {
        return button("Agregar fila", () -> {
            rows.get().add(new ColumnsRow(null, null, Type.TEXT));
            showTables();
            changed();
        });
    }

    private void showTables() {
        showColumns(keyTable, step.key, KEY_TYPES);
        showColumns(comparedTable, step.compared, COMPARED_TYPES);
        showEquivalents();
    }

    private void showColumns(VBox table, List<ColumnsRow> rows, List<Type> types) {
        boolean withTolerance = types.contains(Type.AMOUNT);
        table.getChildren().setAll(withTolerance
                ? Rows.row("table-header", Rows.text("Izquierda", 0), Rows.text("Derecha", 0), Rows.text("Tipo", 100),
                        Rows.text("Tolerancia", 90), Rows.text("", 90))
                : Rows.row("table-header", Rows.text("Izquierda", 0), Rows.text("Derecha", 0), Rows.text("Tipo", 100),
                        Rows.text("", 90)));
        for (ColumnsRow row : rows) {
            Node left = choice(step.proposal().left().columns(), row.left, "Columna izquierda", 0, value -> {
                row.left = value;
                showEquivalents();
            });
            Node right = choice(step.proposal().right().columns(), row.right, "Columna derecha", 0,
                    value -> row.right = value);
            TextField tolerance = field(row.tolerance, "Tolerancia", value -> row.tolerance = value);
            tolerance.setAlignment(Pos.CENTER_RIGHT);
            tolerance.setVisible(row.type == Type.AMOUNT);
            ComboBox<Type> type = choice(types, row.type, "Tipo", 100, value -> {
                row.type = value;
                tolerance.setVisible(value == Type.AMOUNT);
                showEquivalents();
            });
            type.setConverter(new TypeNames());
            Node remove = Rows.cell(button("Quitar", () -> {
                step.remove(row);
                showTables();
                changed();
            }), 90);
            table.getChildren().add(withTolerance
                    ? Rows.row("table-row", left, right, type, Rows.cell(tolerance, 90), remove)
                    : Rows.row("table-row", left, right, type, remove));
        }
    }

    private void showEquivalents() {
        equivalentsTable.getChildren().setAll(Rows.row("table-header",
                Rows.text("Columna", 0), Rows.text("Izquierda", 0), Rows.text("Derecha", 0), Rows.text("", 80)));
        for (EquivalentRow row : step.equivalents) {
            equivalentsTable.getChildren().add(Rows.row("table-row",
                    choice(step.textColumns(), row.column, "Columna", 0, value -> row.column = value),
                    Rows.cell(field(row.left, "Valor izquierdo", value -> row.left = value), 0),
                    Rows.cell(field(row.right, "Valor derecho", value -> row.right = value), 0),
                    Rows.cell(button("Quitar", () -> {
                        step.equivalents.remove(row);
                        showEquivalents();
                        changed();
                    }), 80)));
        }
    }

    private <T> ComboBox<T> choice(List<T> options, T value, String name, double width, Consumer<T> onChoose) {
        ComboBox<T> choice = new ComboBox<>();
        choice.getItems().setAll(options);
        choice.setValue(value);
        choice.setPromptText("Elegir…");
        choice.setAccessibleText(name);
        choice.valueProperty().addListener((property, before, chosen) -> {
            onChoose.accept(chosen);
            changed();
        });
        return Rows.sized(choice, width);
    }

    private TextField field(String value, String name, Consumer<String> onWrite) {
        TextField field = new TextField(value);
        field.setAccessibleText(name);
        field.textProperty().addListener((property, before, text) -> {
            onWrite.accept(text);
            changed();
        });
        return field;
    }

    private Button button(String text, Runnable action) {
        Button button = new Button(text);
        // A long notice takes more lines instead of cutting its buttons.
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> {
            action.run();
            // Its row was drawn again without it, so the keyboard would stay nowhere.
            if (button.getScene() == null) {
                focusPending();
            }
        });
        return button;
    }

    private static class TypeNames extends StringConverter<Type> {
        @Override
        public String toString(Type type) {
            return type == null ? "" : switch (type) {
                case AMOUNT -> "Monto";
                case TEXT -> "Texto";
                case DATE -> "Fecha";
            };
        }

        @Override
        public Type fromString(String text) {
            throw new UnsupportedOperationException("The list is not editable");
        }
    }
}
