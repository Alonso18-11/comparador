package com.comparador.draft;

import com.comparador.data.DataRow;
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
 * @param doubtfulRows numbers of other rows that do not look like records
 * @param columns names of the columns, or their positions if there is no header
 * @param records rows of the table, without totals or doubtful ones
 */
record FileLayout(
        Path path, Optional<CsvFormat> csv, Optional<String> sheet, long firstRow, boolean header,
        Map<String, List<Long>> totalRows, List<Long> doubtfulRows, List<String> columns,
        List<DataRow> records) {

    record CsvFormat(char delimiter, Charset encoding) {
    }
}
