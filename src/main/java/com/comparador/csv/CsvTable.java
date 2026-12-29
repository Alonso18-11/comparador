package com.comparador.csv;

import java.util.List;

/**
 * Content of a CSV file.
 *
 * @param columns header names, or positions ("1", "2", ...) when the file has no header
 */
public record CsvTable(List<String> columns, List<CsvRow> rows) {

    public CsvTable {
        columns = List.copyOf(columns);
        rows = List.copyOf(rows);
    }
}
