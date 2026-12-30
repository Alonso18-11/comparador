package com.comparador.compare;

import java.util.List;

/**
 * Outcome of comparing two files.
 *
 * @param left records of the left file, including its duplicate and empty keys
 * @param right records of the right file, including its duplicate and empty keys
 * @param onlyInLeft keys missing from the right file
 * @param onlyInRight keys missing from the left file
 * @param lostZeros keys that are different only because one side lost the leading zeros; not in the lists above
 * @param inBoth keys that appear exactly once in each file
 * @param differences values that do not match, for keys in both files or without their zeros; the key is the left one
 * @param equivalents values written in a different way that were accepted as equal, for the same keys
 * @param invalidAmountsLeft values of the left file that should be amounts and are not
 * @param invalidAmountsRight values of the right file that should be amounts and are not
 * @param invalidDatesLeft values of the left file that should be dates and are not
 * @param invalidDatesRight values of the right file that should be dates and are not
 * @param totals number of records and sum of amounts of each file
 */
public record ComparisonResult(
        KeyIndex left,
        KeyIndex right,
        List<RecordKey> onlyInLeft,
        List<RecordKey> onlyInRight,
        List<KeyPair> lostZeros,
        List<RecordKey> inBoth,
        List<ValueDifference> differences,
        int equivalents,
        List<InvalidValue> invalidAmountsLeft,
        List<InvalidValue> invalidAmountsRight,
        List<InvalidValue> invalidDatesLeft,
        List<InvalidValue> invalidDatesRight,
        Totals totals) {

    /** True means CUADRA, false means NO CUADRA. */
    public boolean matches() {
        return recordsMatch() && totals.match();
    }

    /** True if no single record explains why the files do not match. */
    public boolean onlyTotalsDiffer() {
        return recordsMatch() && !totals.match();
    }

    private boolean recordsMatch() {
        return onlyInLeft.isEmpty()
                && onlyInRight.isEmpty()
                && lostZeros.isEmpty()
                && differences.isEmpty()
                && !hasDataErrors();
    }

    private boolean hasDataErrors() {
        return left.hasKeyErrors()
                || right.hasKeyErrors()
                || !invalidAmountsLeft.isEmpty()
                || !invalidAmountsRight.isEmpty()
                || !invalidDatesLeft.isEmpty()
                || !invalidDatesRight.isEmpty();
    }
}
