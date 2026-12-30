package com.comparador.ui;

import java.util.Optional;

/** State of the first step: both files. */
class FilesStep {

    final FileSide left = new FileSide();
    final FileSide right = new FileSide();

    private OpenedConfig opened;

    /** The files still have to be read. */
    void open(OpenedConfig config) {
        opened = config;
        left.readAs(config.config().left());
        right.readAs(config.config().right());
    }

    /** Keeps the files, which have to be read again. */
    void closeConfig() {
        opened = null;
        left.readAsFound();
        right.readAsFound();
    }

    Optional<OpenedConfig> opened() {
        return Optional.ofNullable(opened);
    }

    /** What to review if a configuration is open: nothing has to be proposed. Only if it is possible to continue. */
    Optional<ReviewStep> openedReview() {
        return opened().map(config -> {
            ConfiguredFile leftFile = left.configured().orElseThrow();
            ConfiguredFile rightFile = right.configured().orElseThrow();
            return ReviewStep.open(config.config().withSources(leftFile.source(), rightFile.source()),
                    leftFile.columns(), rightFile.columns());
        });
    }

    boolean canContinue() {
        return left.selection().isPresent() && right.selection().isPresent();
    }

    /** What is missing to continue, or an empty text. */
    String status() {
        if (left.state() == FileSide.State.EMPTY && right.state() == FileSide.State.EMPTY) {
            return "Elige los dos archivos para continuar.";
        }
        String leftStatus = status(left, "izquierdo");
        return leftStatus.isEmpty() ? status(right, "derecho") : leftStatus;
    }

    private String status(FileSide side, String name) {
        return switch (side.state()) {
            case EMPTY -> "Elige el archivo " + name + " para continuar.";
            case READING -> "Leyendo el archivo " + name + "…";
            case FAILED -> "Corrige el archivo " + name + " para continuar.";
            case READY -> side.selection().isPresent() ? ""
                    : side.sheetError().isPresent() ? "Revisa las hojas del archivo " + name + "."
                    : "Elige al menos una hoja del archivo " + name + ".";
        };
    }
}
