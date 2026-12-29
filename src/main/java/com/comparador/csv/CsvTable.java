package com.comparador.csv;

import com.comparador.ComparatorException;
import java.nio.file.Path;
import java.util.List;

/**
 * Content of a CSV file.
 *
 * @param path file the data came from, used in messages
 * @param columns header names, or positions ("1", "2", ...) when the file has no header
 */
public record CsvTable(Path path, List<String> columns, List<CsvRow> rows) {

    public CsvTable {
        columns = List.copyOf(columns);
        rows = List.copyOf(rows);
    }

    /** Position of a column inside each row. Fails if the name is missing or ambiguous. */
    public int columnIndex(String column) {
        int index = columns.indexOf(column);
        if (index < 0) {
            throw new ComparatorException("La columna '" + column + "' no existe en el archivo " + path
                    + ". Columnas disponibles: " + String.join(", ", columns));
        }
        if (index != columns.lastIndexOf(column)) {
            throw new ComparatorException("La columna '" + column + "' aparece más de una vez en el archivo "
                    + path + ".");
        }
        return index;
    }
}
