package com.comparador.ui;

import com.comparador.ComparatorException;
import com.comparador.config.ConfigWriter;
import com.comparador.report.ReportWriter;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Locale;

/** The files that the user can save from a result. */
enum SavedFile {
    EXCEL("Guardar Excel", "Excel", ".xlsx", ".xlsx") {
        @Override
        void write(Path file, ResultView view, LocalDateTime date) {
            new ReportWriter().writeExcel(file, view.config(), view.result(), date);
        }

        @Override
        String saved(Path file) {
            return "Se guardó en:\n" + file
                    + "\n\nContiene datos de todos los registros, no solo de los que tienen problemas.";
        }
    },
    // Git ignores this ending, so the path of the files is not published by mistake.
    CONFIG("Guardar configuración", "Configuración", ".local.yml", ".yml") {
        @Override
        void write(Path file, ResultView view, LocalDateTime date) {
            new ConfigWriter().write(file, view.config(), view.unconfirmed());
        }

        @Override
        String saved(Path file) {
            return "Se guardó en:\n" + file
                    + "\n\nPuedes abrirla aquí o usarla por línea de comandos.";
        }
    };

    final String title;
    final String kind;
    final String extension;
    private final String proposedEnding;

    SavedFile(String title, String kind, String proposedEnding, String extension) {
        this.title = title;
        this.kind = kind;
        this.proposedEnding = proposedEnding;
        this.extension = extension;
    }

    abstract void write(Path file, ResultView view, LocalDateTime date);

    /** What to tell the user once it is saved. */
    abstract String saved(Path file);

    String proposedName(ResultView view, LocalDateTime date) {
        return ReportWriter.baseName(view.config(), date) + proposedEnding;
    }

    /** Returns the file written, which always has its extension. Never replaces another one. */
    Path save(Path chosen, ResultView view, LocalDateTime date) {
        Path file = chosen.toString().toLowerCase(Locale.ROOT).endsWith(extension)
                ? chosen : chosen.resolveSibling(chosen.getFileName() + extension);
        try {
            write(file, view, date);
            return file;
        } catch (ComparatorException e) {
            if (e.getCause() instanceof FileAlreadyExistsException) {
                throw new ComparatorException("No se guardó, porque ya existe un archivo con ese nombre:\n" + file
                        + "\n\nEl comparador nunca reemplaza un archivo, aunque Windows haya preguntado si querías"
                        + " hacerlo. Vuelve a guardar con otro nombre.", e);
            }
            throw e;
        }
    }
}
