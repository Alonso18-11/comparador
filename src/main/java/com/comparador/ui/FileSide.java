package com.comparador.ui;

import com.comparador.ComparatorException;
import com.comparador.draft.SourceFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** File chosen for one side, from the moment it is chosen until it can be used. It knows nothing about windows. */
class FileSide {

    enum State {
        EMPTY, READING, READY, FAILED
    }

    private State state = State.EMPTY;
    private Path path;
    private SourceFile file;
    private String error;
    private final List<String> chosenSheets = new ArrayList<>();
    private Optional<SourceFile.Selection> selection = Optional.empty();
    private Optional<String> sheetError = Optional.empty();
    private int attempt;

    /** Forgets the file, even if it is still being read. */
    void clear() {
        attempt++;
        state = State.EMPTY;
        path = null;
        file = null;
        error = null;
        chosenSheets.clear();
        selection = Optional.empty();
        sheetError = Optional.empty();
    }

    /** Returns the number of this attempt, needed to deliver its result. */
    int startReading(Path newPath) {
        path = newPath;
        file = null;
        error = null;
        chosenSheets.clear();
        selection = Optional.empty();
        sheetError = Optional.empty();
        state = State.READING;
        return ++attempt;
    }

    /** Ignored if another file was chosen while this one was being read. */
    void loaded(int number, SourceFile result) {
        if (number != attempt) {
            return;
        }
        file = result;
        state = State.READY;
        List<String> withRecords = result.sheets().stream().filter(sheet -> sheet.records() > 0)
                .map(SourceFile.Sheet::name).toList();
        // With several, only the user knows which ones to compare.
        if (withRecords.size() == 1) {
            chosenSheets.addAll(withRecords);
        }
        updateSelection();
    }

    void failed(int number, Throwable cause) {
        if (number != attempt) {
            return;
        }
        error = UserMessage.of(cause);
        state = State.FAILED;
    }

    void chooseSheet(String name, boolean chosen) {
        if (!chosen) {
            chosenSheets.remove(name);
        } else if (!chosenSheets.contains(name)) {
            chosenSheets.add(name);
        }
        // In the order of the file, whatever the order of the clicks.
        List<String> order = file.sheets().stream().map(SourceFile.Sheet::name).toList();
        chosenSheets.sort((one, other) -> Integer.compare(order.indexOf(one), order.indexOf(other)));
        updateSelection();
    }

    private void updateSelection() {
        selection = Optional.empty();
        sheetError = Optional.empty();
        if (!file.sheets().isEmpty() && chosenSheets.isEmpty()) {
            return;
        }
        try {
            selection = Optional.of(file.select(chosenSheets));
        } catch (ComparatorException e) {
            sheetError = Optional.of(e.getMessage());
        }
    }

    State state() {
        return state;
    }

    Path path() {
        return path;
    }

    /** Only if the state is READY. */
    SourceFile file() {
        return file;
    }

    /** Only if the state is FAILED. */
    String error() {
        return error;
    }

    List<String> chosenSheets() {
        return List.copyOf(chosenSheets);
    }

    /** Present if the side can be used to compare. */
    Optional<SourceFile.Selection> selection() {
        return selection;
    }

    /** Why the chosen sheets cannot be used together. */
    Optional<String> sheetError() {
        return sheetError;
    }
}
