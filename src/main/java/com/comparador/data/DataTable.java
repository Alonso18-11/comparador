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
 * @param sheets sheets that were joined to make this table, in order; empty if it comes from a single place
 */
public record DataTable(
        String origin, List<String> columns, List<DataRow> rows, ValueFormat format, OptionalInt skippedRows,
        List<SheetRecords> sheets) {

    /** More than the rows of a sheet, so a single number identifies the sheet and the row. */
    private static final long ROWS_PER_SHEET = 10_000_000;

    /** Number of records read from one sheet. */
    public record SheetRecords(String name, int records) {
    }

    public DataTable {
        columns = List.copyOf(columns);
        rows = List.copyOf(rows);
        sheets = List.copyOf(sheets);
    }

    public DataTable(
            String origin, List<String> columns, List<DataRow> rows, ValueFormat format, OptionalInt skippedRows) {
        this(origin, columns, rows, format, skippedRows, List.of());
    }

    public DataTable(String origin, List<String> columns, List<DataRow> rows, ValueFormat format) {
        this(origin, columns, rows, format, OptionalInt.empty());
    }

    public DataTable(String origin, List<String> columns, List<DataRow> rows) {
        this(origin, columns, rows, ValueFormat.DEFAULT);
    }

    DataTable withFormat(ValueFormat newFormat) {
        return new DataTable(origin, columns, rows, newFormat, skippedRows, sheets);
    }

    /**
     * Number for a row of a table made of several sheets.
     *
     * @param sheet position of the sheet, from 0
     */
    public static long rowNumber(int sheet, long row) {
        return sheet * ROWS_PER_SHEET + row;
    }

    /** How a person finds the row: its number, or "Enero!24" if the table was made of several sheets. */
    public String rowLabel(long number) {
        return rowLabel(sheets.stream().map(SheetRecords::name).toList(), number);
    }

    /** @param sheets names of the joined sheets, or empty if the table comes from a single place */
    public static String rowLabel(List<String> sheets, long number) {
        return sheets.isEmpty()
                ? String.valueOf(number)
                : sheets.get((int) (number / ROWS_PER_SHEET)) + "!" + number % ROWS_PER_SHEET;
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
