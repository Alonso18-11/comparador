package com.comparador.compare;

/** Data error: a value that should be an amount or a date and is not. */
public record InvalidValue(RecordKey key, long rowNumber, String column, String value) {
}
