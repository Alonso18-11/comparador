package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Reads the key of each row of a table. */
class KeyReader {

    private final List<Integer> positions;
    private final List<ColumnRule.Type> types;
    private final List<String> dateColumns;
    private final Dates dates;

    /** @param types one for each column: text or date */
    KeyReader(DataTable table, List<String> columns, List<ColumnRule.Type> types) {
        this.positions = columns.stream().map(table::columnIndex).toList();
        this.types = List.copyOf(types);
        this.dateColumns = IntStream.range(0, columns.size())
                .filter(i -> types.get(i) == ColumnRule.Type.DATE)
                .mapToObj(columns::get).toList();
        this.dates = new Dates(table.format().dateFormat());
    }

    /** The same date gives the same key, however it is written. An invalid one stays as it was read. */
    RecordKey keyOf(DataRow row) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < positions.size(); i++) {
            String value = row.values().get(positions.get(i));
            values.add(types.get(i) == ColumnRule.Type.DATE
                    ? dates.parse(value).map(Object::toString).orElse(value)
                    : value);
        }
        return new RecordKey(values);
    }

    /** An empty value is missing, not invalid. */
    boolean hasInvalidDate(DataRow row) {
        return IntStream.range(0, positions.size())
                .filter(i -> types.get(i) == ColumnRule.Type.DATE)
                .mapToObj(i -> row.values().get(positions.get(i)))
                .anyMatch(value -> !value.isEmpty() && dates.parse(value).isEmpty());
    }

    List<String> dateColumns() {
        return dateColumns;
    }
}
