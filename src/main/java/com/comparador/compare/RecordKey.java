package com.comparador.compare;

import com.comparador.data.DataRow;
import java.util.List;

/** Values that identify a record. Kept as separate texts so ("1", "23") and ("12", "3") stay different. */
public record RecordKey(List<String> values) {

    public RecordKey {
        values = List.copyOf(values);
    }

    static RecordKey of(DataRow row, List<Integer> positions) {
        return new RecordKey(positions.stream().map(row.values()::get).toList());
    }

    boolean isEmpty() {
        return values.stream().allMatch(String::isEmpty);
    }
}
