package com.comparador.draft;

import com.comparador.compare.ColumnRule;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Columns suggested for the draft.
 *
 * @param key columns that identify a record; empty if none is reliable
 * @param keyTypes how each column of the key is compared: as text or as a date
 * @param lostZeros records found in both sides whose key only matches without its leading zeros
 * @param matches columns to compare
 * @param suggestions columns that could be the same one, although nothing proves it
 */
record Proposal(Side left, Side right, List<Pair> key, List<ColumnRule.Type> keyTypes,
        List<LostZero> lostZeros, List<Match> matches, List<Suggestion> suggestions) {

    /** Positions of a column in each side. */
    record Pair(int left, int right) {
    }

    /** Key of the same record in each side, as it is written there. */
    record LostZero(List<String> left, List<String> right) {
    }

    /** @param equivalents value of the right side that corresponds to each one of the left */
    record Suggestion(Pair columns, ColumnRule.Type type, Map<String, String> equivalents) {
    }

    /**
     * @param byValues true if the names are different and only the values suggest that it is the same column
     * @param notAmounts present if it looks like a column of amounts, but has other values
     */
    record Match(Pair columns, ColumnRule.Type type, boolean byValues, Optional<NotAmounts> notAmounts) {
    }

    /** Values that are not amounts in a column of amounts. At least one side has some. */
    record NotAmounts(OddValues left, OddValues right) {
    }

    /**
     * @param records positions of the records with those values
     * @param needsThousands true if the amounts can only be read with a thousands separator that was not detected
     */
    record OddValues(List<Integer> records, boolean needsThousands) {
    }

    /**
     * What is known about one side.
     *
     * @param repeatedKeys rows whose key was already in another row
     * @param numbering names of the columns that only number the rows
     * @param unmatched names of the columns without a pair in the other side
     */
    record Side(List<String> columns, FormatDetector.Formats formats, int repeatedKeys,
            List<String> numbering, List<String> unmatched) {
    }
}
