package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.math.BigDecimal;
import java.util.List;

/**
 * Counts and adds up every row with data, including duplicate and empty keys, so the totals are the ones
 * a spreadsheet would show. Empty and invalid amounts are not added; invalid ones are reported apart.
 */
class TotalsCalculator {

    Totals calculate(DataTable left, DataTable right, List<TotalColumns> columns, List<ColumnRule> rules) {
        return new Totals(count(left), count(right), columns.stream()
                .map(names -> new Totals.Sums(names,
                        sum(left, names.left()), sum(right, names.right()), toleranceFor(names, rules)))
                .toList());
    }

    private long count(DataTable table) {
        return table.rows().stream().filter(row -> !row.isEmpty()).count();
    }

    private BigDecimal sum(DataTable table, String column) {
        int position = table.columnIndex(column);
        BigDecimal sum = BigDecimal.ZERO;
        for (DataRow row : table.rows()) {
            sum = sum.add(Amounts.parse(row.values().get(position), table.format()).orElse(BigDecimal.ZERO));
        }
        return sum;
    }

    /** Uses the tolerance configured to compare those same columns, or the default one. */
    private BigDecimal toleranceFor(TotalColumns columns, List<ColumnRule> rules) {
        return rules.stream()
                .filter(rule -> rule.type() == ColumnRule.Type.AMOUNT)
                .filter(rule -> rule.left().equals(columns.left()) && rule.right().equals(columns.right()))
                .map(ColumnRule::tolerance)
                .findFirst()
                .orElse(ColumnRule.DEFAULT_TOLERANCE);
    }
}
