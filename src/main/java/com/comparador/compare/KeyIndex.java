package com.comparador.compare;

import com.comparador.csv.CsvRow;
import java.util.List;
import java.util.Map;

/**
 * Rows of one file grouped by key, in file order.
 *
 * @param uniqueRows keys that appear exactly once; the only ones that can be compared
 * @param duplicateRowNumbers keys that appear more than once, with every row where they appear
 * @param emptyKeyRowNumbers rows whose key is empty
 */
public record KeyIndex(
        Map<RecordKey, CsvRow> uniqueRows,
        Map<RecordKey, List<Long>> duplicateRowNumbers,
        List<Long> emptyKeyRowNumbers) {
}
