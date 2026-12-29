package com.comparador.csv;

import java.util.List;

/**
 * One data row. Values are always text, already trimmed.
 *
 * @param number row number in the file as a spreadsheet shows it: the first row, header included, is 1
 */
public record CsvRow(long number, List<String> values) {

    public CsvRow {
        values = List.copyOf(values);
    }

    public boolean isEmpty() {
        return values.stream().allMatch(String::isEmpty);
    }
}
