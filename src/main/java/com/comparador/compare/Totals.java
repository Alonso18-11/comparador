package com.comparador.compare;

import java.math.BigDecimal;
import java.util.List;

/**
 * Number of records and sum of amounts of each file.
 *
 * @param sums one for each pair of columns configured to be added up
 */
public record Totals(long leftCount, long rightCount, List<Sums> sums) {

    public record Sums(TotalColumns columns, BigDecimal left, BigDecimal right, BigDecimal tolerance) {

        public boolean match() {
            return Amounts.areEqual(left, right, tolerance);
        }
    }

    public boolean match() {
        return leftCount == rightCount && sums.stream().allMatch(Sums::match);
    }
}
