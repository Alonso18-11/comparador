package com.comparador.ui;

import com.comparador.FileComparison;
import com.comparador.config.ComparisonConfig;
import com.comparador.draft.ComparisonProposal;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;

/** Content of the window: one tab for each step. The ones that cannot be used yet are disabled. */
class MainWindow extends TabPane {

    final FilesPane files;
    final ReviewPane review;
    final ResultPane result;
    private final ComparisonStep comparison = new ComparisonStep();

    MainWindow() {
        setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        review = new ReviewPane(this::invalidateResult, () -> open(Step.FILES), this::compare);
        result = new ResultPane(this::cancel, () -> open(Step.REVIEW), this::restart);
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
            review.load(files.step);
        }
        // Later, because a click on a tab gives it the focus.
        Platform.runLater(() -> focusOn(steps.get(open)));
    }

    private void focusOn(StepPane step) {
        if (getSelectionModel().getSelectedItem().getContent() == step) {
            step.focusStart();
        }
    }

    /** What came after no longer belongs to the chosen files. */
    private void filesChanged() {
        // It is also called while the first step is being created.
        tab(Step.REVIEW).setDisable(files == null || !files.canContinue());
        review.clear();
        invalidateResult();
    }

    /** Also stops the comparison, if it is still running. */
    private void invalidateResult() {
        comparison.discard();
        tab(Step.RESULT).setDisable(true);
        result.clear();
    }

    private void compare(ComparisonConfig config) {
        List<String> unconfirmed = review.step().unconfirmed();
        List<ComparisonProposal.Columns> notCompared = review.step().notComparedPairs();
        ComparisonStep.Run run = comparison.start();
        result.showProgress(files.step.left.path().getFileName().toString(),
                files.step.right.path().getFileName().toString());
        tab(Step.RESULT).setDisable(false);
        open(Step.RESULT);
        Background.run("compare", () -> new ResultView(config, new FileComparison().run(config, stage -> {
            run.checkpoint(stage);
            Platform.runLater(() -> showStage(run, stage));
        }), unconfirmed, notCompared), view -> {
            if (comparison.finished(run, view)) {
                result.showResult(view);
                focusOn(result);
            }
        }, error -> {
            if (comparison.failed(run)) {
                invalidateResult();
                open(Step.REVIEW);
                review.showProblem(UserMessage.of(error));
            }
        });
    }

    private void showStage(ComparisonStep.Run run, FileComparison.Stage stage) {
        if (comparison.isRunning(run)) {
            result.showStage(stage);
        }
    }

    private void cancel() {
        invalidateResult();
        open(Step.REVIEW);
    }

    private void restart() {
        open(Step.FILES);
        files.clear();
    }
}
