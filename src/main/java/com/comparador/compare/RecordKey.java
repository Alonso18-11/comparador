package com.comparador.compare;

import java.util.List;

/** Values that identify a record. Kept as separate texts so ("1", "23") and ("12", "3") stay different. */
public record RecordKey(List<String> values) {

    public RecordKey {
        values = List.copyOf(values);
    }

    boolean isEmpty() {
        return values.stream().allMatch(String::isEmpty);
    }
}
