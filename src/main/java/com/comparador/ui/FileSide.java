package com.comparador.ui;

import com.comparador.ComparatorException;
import com.comparador.data.TableSource;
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
    private TableSource options;
    private ConfiguredFile configured;
    private String error;
    private final List<String> chosenSheets = new ArrayList<>();
    private Optional<SourceFile.Selection> selection = Optional.empty();
    private Optional<String> sheetError = Optional.empty();
    private int attempt;

    /** From now on, files are read as a configuration says, whatever the file. */
    void readAs(TableSource source) {
        options = source;
    }

    /** Files are looked at again to find out how to read them. */
    void readAsFound() {
        options = null;
    }

    /** Empty if there is no configuration. */
    Optional<TableSource> options() {
        return Optional.ofNullable(options);
    }

    /** Forgets the file, even if it is still being read. */
    void clear() {
        options = null;
        configured = null;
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
        configured = null;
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

    /** The same for a file read as a configuration says. */
    void loaded(int number, ConfiguredFile result) {
        if (number != attempt) {
            return;
        }
        configured = result;
        state = State.READY;
        selection = Optional.of(new SourceFile.Selection(result.records(), result.firstRow()));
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

    /** Present if the state is READY and the file was read as a configuration says. */
    Optional<ConfiguredFile> configured() {
        return Optional.ofNullable(configured);
    }

    /** Only if the state is READY and there is no configuration. */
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
