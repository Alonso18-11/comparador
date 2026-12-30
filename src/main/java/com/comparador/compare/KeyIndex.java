package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rows of one file grouped by key, in file order.
 *
 * @param table all the rows of the file, comparable or not
 * @param keyReader reads the key of any row of the table
 * @param uniqueRows keys that appear exactly once; the only ones that can be compared
 * @param duplicateRowNumbers keys that appear more than once, with every row where they appear
 * @param emptyKeyRowNumbers rows whose key is empty
 * @param invalidKeyRowNumbers rows with an invalid date in the key, which cannot be compared
 */
public record KeyIndex(
        DataTable table,
        KeyReader keyReader,
        Map<RecordKey, DataRow> uniqueRows,
        Map<RecordKey, List<Long>> duplicateRowNumbers,
        List<Long> emptyKeyRowNumbers,
        Set<Long> invalidKeyRowNumbers) {

    /** True if the key is in the file, even when it is duplicated and cannot be compared. */
    boolean contains(RecordKey key) {
        return uniqueRows.containsKey(key) || duplicateRowNumbers.containsKey(key);
    }

    RecordKey keyOf(DataRow row) {
        return keyReader.keyOf(row);
    }

    boolean hasKeyErrors() {
        return !duplicateRowNumbers.isEmpty() || !emptyKeyRowNumbers.isEmpty();
    }
}
