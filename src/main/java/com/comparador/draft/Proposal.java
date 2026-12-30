package com.comparador.draft;

import com.comparador.compare.ColumnRule;
import java.util.List;

/**
 * Columns suggested for the draft.
 *
 * @param key columns that identify a record; empty if none is reliable
 * @param matches columns to compare
 */
record Proposal(Side left, Side right, List<Pair> key, List<Match> matches) {

    /** Positions of a column in each side. */
    record Pair(int left, int right) {
    }

    /** @param byValues true if the names are different and only the values suggest that it is the same column */
    record Match(Pair columns, ColumnRule.Type type, boolean byValues) {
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
