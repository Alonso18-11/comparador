package com.comparador.compare;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Number of records and sum of amounts of each file.
 *
 * @param sums empty if no column was configured to be added up
 */
public record Totals(long leftCount, long rightCount, Optional<Sums> sums) {

    public record Sums(BigDecimal left, BigDecimal right, BigDecimal tolerance) {

        public boolean match() {
            return Amounts.areEqual(left, right, tolerance);
        }
    }

    public boolean match() {
        return leftCount == rightCount && sums.map(Sums::match).orElse(true);
    }
}
