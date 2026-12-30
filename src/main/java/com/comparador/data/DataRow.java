package com.comparador.data;

import java.util.List;

/**
 * One data row. Values are always text, already trimmed.
 *
 * @param number row number in its source; in a file, as a spreadsheet shows it: the header is row 1
 */
public record DataRow(long number, List<String> values) {

    public DataRow {
        values = List.copyOf(values);
    }

    public boolean isEmpty() {
        return values.stream().allMatch(String::isEmpty);
    }

    /** First value with data, or an empty text if there is none. */
    public String firstValue() {
        return values.stream().filter(value -> !value.isEmpty()).findFirst().orElse("");
    }
}
