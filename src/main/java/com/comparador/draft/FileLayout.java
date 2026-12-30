package com.comparador.draft;

import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * How a file is organized, as far as it can be told from its content.
 *
 * @param csv how to read it, or empty if it is an Excel file
 * @param sheet name of the sheet, if it was given
 * @param firstRow row where the table starts
 * @param header true if that row has the column names
 * @param totalRows numbers of the rows that start with each label of totals
 * @param doubtfulRows other rows that do not look like records
 * @param columns names of the columns, or their positions if there is no header
 * @param records rows of the table, without totals or doubtful ones
 * @param sheets names of the sheets joined in this layout, or empty if it is only one
 */
record FileLayout(
        Path path, Optional<CsvFormat> csv, Optional<String> sheet, long firstRow, boolean header,
        Map<String, List<Long>> totalRows, List<DataRow> doubtfulRows, List<String> columns,
        List<DataRow> records, List<String> sheets) {

    record CsvFormat(char delimiter, Charset encoding) {
    }

    /** A column without a name, or with a repeated one, cannot be used in a configuration. */
    boolean isUsable(int column) {
        String name = columns.get(column);
        return !name.isEmpty() && columns.indexOf(name) == columns.lastIndexOf(name);
    }

    /** The rows of joined sheets are numbered as in {@link DataTable#rowNumber}. */
    String rowLabel(long number) {
        return DataTable.rowLabel(sheets, number);
    }
}
