package com.comparador.compare;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * A record with its outcome, ready to be listed.
 *
 * @param rightKey the key in the right side, only if it lost or kept leading zeros and is not the same text
 * @param leftRow row number in the left side, or empty if it is not there
 * @param rightRow row number in the right side, or empty if it is not there
 * @param values one pair for each compared column, in the configured order
 */
public record RecordLine(
        RecordStatus status, RecordKey key, Optional<RecordKey> rightKey, OptionalLong leftRow, OptionalLong rightRow,
        List<Pair> values) {

    public record Pair(Value left, Value right) {
    }

    /**
     * @param text the value as it was read; empty if the record is not in that side
     * @param amount present only if it is a valid amount
     * @param problem true if this value explains why the record does not match
     */
    public record Value(String text, Optional<BigDecimal> amount, boolean problem) {
    }
}
