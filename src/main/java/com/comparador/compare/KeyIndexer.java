package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Groups the rows of a table by key and sets aside the ones that cannot be compared. */
public class KeyIndexer {

    /** All the key columns are compared as text. */
    public KeyIndex index(DataTable table, List<String> keyColumns) {
        return index(table, keyColumns, Collections.nCopies(keyColumns.size(), ColumnRule.Type.TEXT));
    }

    /** @param keyTypes one for each column: text or date */
    public KeyIndex index(DataTable table, List<String> keyColumns, List<ColumnRule.Type> keyTypes) {
        KeyReader reader = new KeyReader(table, keyColumns, keyTypes);

        Map<RecordKey, List<DataRow>> rowsByKey = new LinkedHashMap<>();
        List<Long> emptyKeys = new ArrayList<>();
        Set<Long> invalidKeys = new HashSet<>();
        for (DataRow row : table.rows()) {
            RecordKey key = reader.keyOf(row);
            if (key.isEmpty()) {
                emptyKeys.add(row.number());
            } else if (reader.hasInvalidDate(row)) {
                invalidKeys.add(row.number());
            } else {
                rowsByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            }
        }

        Map<RecordKey, DataRow> unique = new LinkedHashMap<>();
        Map<RecordKey, List<Long>> duplicates = new LinkedHashMap<>();
        rowsByKey.forEach((key, rows) -> {
            if (rows.size() == 1) {
                unique.put(key, rows.get(0));
            } else {
                duplicates.put(key, rows.stream().map(DataRow::number).toList());
            }
        });
        return new KeyIndex(table, reader, unique, duplicates, emptyKeys, invalidKeys);
    }
}
