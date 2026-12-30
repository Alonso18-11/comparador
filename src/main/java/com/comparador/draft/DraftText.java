package com.comparador.draft;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Text of the draft. It never includes values of the records, only options and row numbers. */
class DraftText {

    private static final int MAX_ROWS_SHOWN = 10;

    String create(FileLayout left, FileLayout right) {
        List<String> lines = new ArrayList<>();
        lines.add("# Borrador generado con init. Revísalo antes de comparar, sobre todo la clave.");
        lines.add("name: " + quote(nameOf(left) + " contra " + nameOf(right)));
        addSide(lines, "left", left);
        addSide(lines, "right", right);
        lines.add("key:                      # completa las columnas que identifican cada registro");
        lines.add("  left: []");
        lines.add("  right: []");
        lines.add("report:");
        lines.add("  path: \"reports/\"");
        lines.add("  excel: false            # con true se agrega un Excel con todos los registros");
        return String.join("\n", lines) + "\n";
    }

    private void addSide(List<String> lines, String side, FileLayout layout) {
        lines.add(side + ":");
        lines.add("  type: " + (layout.csv().isPresent() ? "csv" : "excel"));
        lines.add("  path: " + quote(layout.path().toString().replace('\\', '/')));
        layout.csv().ifPresent(csv -> {
            lines.add("  delimiter: " + quote(String.valueOf(csv.delimiter())));
            lines.add("  encoding: " + quote(csv.encoding().name()));
        });
        layout.sheet().ifPresent(sheet -> lines.add("  sheet: " + quote(sheet)));
        lines.add("  firstRow: " + layout.firstRow()
                + (layout.firstRow() > 1 ? "   # lo que está más arriba no se compara" : ""));
        lines.add("  header: " + layout.header());
        if (!layout.totalRows().isEmpty()) {
            layout.totalRows().forEach((label, rows) ->
                    lines.add("  # Empiezan con " + label + ": " + describe(rows) + "."));
            lines.add("  skipRows: [" + layout.totalRows().keySet().stream()
                    .map(this::quote).collect(Collectors.joining(", ")) + "]");
        }
        if (!layout.doubtfulRows().isEmpty()) {
            lines.add("  # No parecen registros: " + describe(layout.doubtfulRows()) + ".");
            lines.add("  # Si no lo son, agrega a skipRows el texto con el que empiezan.");
        }
    }

    private String describe(List<Long> rows) {
        String shown = rows.stream().limit(MAX_ROWS_SHOWN).map(String::valueOf).collect(Collectors.joining(", "));
        int hidden = rows.size() - MAX_ROWS_SHOWN;
        return (rows.size() == 1 ? "fila " : "filas ") + shown + (hidden > 0 ? " y " + hidden + " más" : "");
    }

    private String nameOf(FileLayout layout) {
        return layout.path().getFileName().toString().replaceFirst("\\.[^.]+$", "");
    }

    private String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\t", "\\t") + "\"";
    }
}
