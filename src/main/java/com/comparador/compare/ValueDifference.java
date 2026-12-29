package com.comparador.compare;

/** A record present in both files whose value differs in one compared column. */
public record ValueDifference(RecordKey key, ColumnRule rule, String leftValue, String rightValue) {
}
