package com.comparador.compare;

import com.comparador.csv.CsvRow;
import com.comparador.csv.CsvTable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Groups the rows of a table by key and sets aside the ones that cannot be compared. */
public class KeyIndexer {

    public KeyIndex index(CsvTable table, List<String> keyColumns) {
        List<Integer> positions = keyColumns.stream().map(table::columnIndex).toList();

        Map<RecordKey, List<CsvRow>> rowsByKey = new LinkedHashMap<>();
        List<Long> emptyKeys = new ArrayList<>();
        for (CsvRow row : table.rows()) {
            RecordKey key = new RecordKey(positions.stream().map(row.values()::get).toList());
            if (key.isEmpty()) {
                emptyKeys.add(row.number());
            } else {
                rowsByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            }
        }

        Map<RecordKey, CsvRow> unique = new LinkedHashMap<>();
        Map<RecordKey, List<Long>> duplicates = new LinkedHashMap<>();
        rowsByKey.forEach((key, rows) -> {
            if (rows.size() == 1) {
                unique.put(key, rows.get(0));
            } else {
                duplicates.put(key, rows.stream().map(CsvRow::number).toList());
            }
        });
        return new KeyIndex(unique, duplicates, emptyKeys);
    }
}
