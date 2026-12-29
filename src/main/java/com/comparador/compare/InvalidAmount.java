package com.comparador.compare;

/** Data error: a value that should be an amount and is not. */
public record InvalidAmount(RecordKey key, long rowNumber, String column, String value) {
}
