package com.comparador.ui;

import com.comparador.config.ComparisonConfig;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/** Content of the window: one tab for each step. The ones that cannot be used yet are disabled. */
class MainWindow extends TabPane {

    final FilesPane files;
    final ReviewPane review;
    private final StepPane result = new StepPane(new Button("Guardar Excel"));

    MainWindow() {
        setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        review = new ReviewPane(this::invalidateResult, () -> open(Step.FILES), this::compare);
        for (Step step : Step.values()) {
            Tab tab = new Tab(step.tabTitle());
            tab.setDisable(step != Step.FILES);
            getTabs().add(tab);
        }
        getTabs().get(getTabs().size() - 1).getStyleClass().add("last-tab");
        files = new FilesPane(this::filesChanged, () -> open(Step.REVIEW));
        tab(Step.FILES).setContent(files);
        tab(Step.REVIEW).setContent(review);
        tab(Step.RESULT).setContent(result);

        getSelectionModel().selectedIndexProperty().addListener((property, before, now) -> opened());
        opened();
    }

    private Tab tab(Step step) {
        return getTabs().get(step.ordinal());
    }

    private void open(Step step) {
        getSelectionModel().select(tab(step));
    }

    private void opened() {
        List<StepPane> steps = List.of(files, review, result);
        int open = getSelectionModel().getSelectedIndex();
        steps.forEach(step -> step.setActive(steps.indexOf(step) == open));
        if (open == Step.REVIEW.ordinal() && review.isEmpty()) {
            review.load(files.step.left, files.step.right);
        }
    }

    /** What came after no longer belongs to the chosen files. */
    private void filesChanged() {
        // It is also called while the first step is being created.
        tab(Step.REVIEW).setDisable(files == null || !files.canContinue());
        review.clear();
        invalidateResult();
    }

    private void invalidateResult() {
        tab(Step.RESULT).setDisable(true);
    }

    private void compare(ComparisonConfig config) {
        // The comparison itself is step 4 of the stage.
        review.status.setText("La propuesta está completa.");
    }
}
