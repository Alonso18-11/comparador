package com.comparador.compare;

import java.util.List;

/** Compares the records of two files. */
public class RecordComparator {

    public ComparisonResult compare(KeyIndex left, KeyIndex right) {
        List<RecordKey> inBoth = left.uniqueRows().keySet().stream()
                .filter(right.uniqueRows()::containsKey)
                .toList();
        return new ComparisonResult(left, right, missingFrom(right, left), missingFrom(left, right), inBoth);
    }

    /** A key duplicated in the other file is not missing: it is already reported there as a duplicate. */
    private List<RecordKey> missingFrom(KeyIndex other, KeyIndex index) {
        return index.uniqueRows().keySet().stream()
                .filter(key -> !other.contains(key))
                .toList();
    }
}
