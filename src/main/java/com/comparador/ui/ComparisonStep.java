package com.comparador.ui;

import com.comparador.FileComparison;
import java.util.Optional;
import java.util.concurrent.CancellationException;

/** State of the third step: a comparison in progress, its result, or nothing. */
class ComparisonStep {

    /** One comparison. It runs in the background, so it can end after it stopped being wanted. */
    static class Run {
        private volatile boolean discarded;

        /** Stops the comparison, without waiting for it to finish, if it was discarded. */
        void checkpoint(FileComparison.Stage next) {
            if (discarded) {
                throw new CancellationException("Discarded before " + next);
            }
        }
    }

    private Run current;
    private ResultView result;

    /** Discards what there was before. */
    Run start() {
        discard();
        current = new Run();
        return current;
    }

    /** Returns false, and changes nothing, if that comparison was discarded. */
    boolean finished(Run run, ResultView view) {
        if (run != current) {
            return false;
        }
        current = null;
        result = view;
        return true;
    }

    /** Returns false if that comparison was discarded, so its error does not matter. */
    boolean failed(Run run) {
        if (run != current) {
            return false;
        }
        current = null;
        return true;
    }

    /** The user cancelled, or changed the files or the proposal: the result would not be the one of the screen. */
    void discard() {
        if (current != null) {
            current.discarded = true;
        }
        current = null;
        result = null;
    }

    boolean isRunning() {
        return current != null;
    }

    boolean isRunning(Run run) {
        return run == current;
    }

    Optional<ResultView> result() {
        return Optional.ofNullable(result);
    }
}
