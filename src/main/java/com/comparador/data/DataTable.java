package com.comparador.data;

import com.comparador.ComparatorException;
import java.util.List;
import java.util.OptionalInt;

/**
 * Data to compare, already read from its source.
 *
 * @param origin where the data came from, ready to use in a message: "el archivo datos.csv"
 * @param columns header names, or positions ("1", "2", ...) when a file has no header
 * @param format how its text values are written
 * @param skippedRows rows left out because they are not records; empty if the source does not look for them
 */
public record DataTable(
        String origin, List<String> columns, List<DataRow> rows, ValueFormat format, OptionalInt skippedRows) {

    public DataTable {
        columns = List.copyOf(columns);
        rows = List.copyOf(rows);
    }

    public DataTable(String origin, List<String> columns, List<DataRow> rows, ValueFormat format) {
        this(origin, columns, rows, format, OptionalInt.empty());
    }

    public DataTable(String origin, List<String> columns, List<DataRow> rows) {
        this(origin, columns, rows, ValueFormat.DEFAULT);
    }

    DataTable withFormat(ValueFormat newFormat) {
        return new DataTable(origin, columns, rows, newFormat, skippedRows);
    }

    /** Position of a column inside each row. Fails if the name is missing or ambiguous. */
    public int columnIndex(String column) {
        int index = columns.indexOf(column);
        if (index < 0) {
            throw new ComparatorException("La columna '" + column + "' no existe en " + origin
                    + ". Columnas disponibles: " + String.join(", ", columns));
        }
        if (index != columns.lastIndexOf(column)) {
            throw new ComparatorException("La columna '" + column + "' aparece más de una vez en "
                    + origin + ".");
        }
        return index;
    }
}
