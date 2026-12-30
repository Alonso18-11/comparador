package com.comparador.compare;

/** Outcome of a single record. */
public enum RecordStatus {
    EQUAL, DIFFERENT, ONLY_IN_LEFT, ONLY_IN_RIGHT, DUPLICATE_KEY, EMPTY_KEY, INVALID_VALUE, LOST_ZERO
}
