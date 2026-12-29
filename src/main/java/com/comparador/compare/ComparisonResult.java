package com.comparador.compare;

import java.util.List;

/**
 * Outcome of comparing two files.
 *
 * @param left records of the left file, including its duplicate and empty keys
 * @param right records of the right file, including its duplicate and empty keys
 * @param onlyInLeft keys missing from the right file
 * @param onlyInRight keys missing from the left file
 * @param inBoth keys that appear exactly once in each file
 */
public record ComparisonResult(
        KeyIndex left,
        KeyIndex right,
        List<RecordKey> onlyInLeft,
        List<RecordKey> onlyInRight,
        List<RecordKey> inBoth) {

    /** True means CUADRA, false means NO CUADRA. */
    public boolean matches() {
        return onlyInLeft.isEmpty()
                && onlyInRight.isEmpty()
                && !left.hasKeyErrors()
                && !right.hasKeyErrors();
    }
}
