package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.ValueFormat;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/** Compares the records of two files. */
public class RecordComparator {

    private final TotalsCalculator totalsCalculator = new TotalsCalculator();

    /** Compares without adding up any column. */
    public ComparisonResult compare(KeyIndex left, KeyIndex right, List<ColumnRule> rules) {
        return compare(left, right, rules, Optional.empty());
    }

    public ComparisonResult compare(
            KeyIndex left, KeyIndex right, List<ColumnRule> rules, Optional<TotalColumns> totalColumns) {
        List<RecordKey> inBoth = left.uniqueRows().keySet().stream()
                .filter(right.uniqueRows()::containsKey)
                .toList();
        return new ComparisonResult(
                left,
                right,
                missingFrom(right, left),
                missingFrom(left, right),
                inBoth,
                findDifferences(left, right, inBoth, rules),
                findInvalidAmounts(left, amountColumns(rules, ColumnRule::left, totalColumns.map(TotalColumns::left))),
                findInvalidAmounts(right, amountColumns(rules, ColumnRule::right, totalColumns.map(TotalColumns::right))),
                totalsCalculator.calculate(left.table(), right.table(), totalColumns, rules));
    }

    /** A key duplicated in the other file is not missing: it is already reported there as a duplicate. */
    private List<RecordKey> missingFrom(KeyIndex other, KeyIndex index) {
        return index.uniqueRows().keySet().stream()
                .filter(key -> !other.contains(key))
                .toList();
    }

    private List<ValueDifference> findDifferences(
            KeyIndex left, KeyIndex right, List<RecordKey> keys, List<ColumnRule> rules) {
        List<ValueDifference> differences = new ArrayList<>();
        for (ColumnRule rule : rules) {
            int leftPosition = left.table().columnIndex(rule.left());
            int rightPosition = right.table().columnIndex(rule.right());
            for (RecordKey key : keys) {
                String leftValue = left.uniqueRows().get(key).values().get(leftPosition);
                String rightValue = right.uniqueRows().get(key).values().get(rightPosition);
                if (differ(leftValue, left.table().format(), rightValue, right.table().format(), rule)) {
                    differences.add(new ValueDifference(key, rule, leftValue, rightValue));
                }
            }
        }
        return List.copyOf(differences);
    }

    private boolean differ(
            String left, ValueFormat leftFormat, String right, ValueFormat rightFormat, ColumnRule rule) {
        if (left.equals(right)) {
            return false;
        }
        if (rule.type() == ColumnRule.Type.TEXT) {
            return true;
        }
        if (isInvalidAmount(left, leftFormat) || isInvalidAmount(right, rightFormat)) {
            return false; // reported by findInvalidAmounts, not as a difference
        }
        Optional<BigDecimal> leftAmount = Amounts.parse(left, leftFormat);
        Optional<BigDecimal> rightAmount = Amounts.parse(right, rightFormat);
        if (leftAmount.isEmpty() || rightAmount.isEmpty()) {
            return true; // one side is empty and the other has an amount
        }
        return !Amounts.areEqual(leftAmount.get(), rightAmount.get(), rule.tolerance());
    }

    /** Columns of one file that must hold amounts: the ones compared as amounts and the one added up. */
    private List<String> amountColumns(
            List<ColumnRule> rules, Function<ColumnRule, String> columnOf, Optional<String> totalColumn) {
        Stream<String> compared = rules.stream()
                .filter(rule -> rule.type() == ColumnRule.Type.AMOUNT)
                .map(columnOf);
        return Stream.concat(compared, totalColumn.stream()).distinct().toList();
    }

    /** Checks every row, so a bad amount is reported even if its record is in only one file. */
    private List<InvalidAmount> findInvalidAmounts(KeyIndex index, List<String> columns) {
        List<InvalidAmount> invalid = new ArrayList<>();
        for (String column : columns) {
            int position = index.table().columnIndex(column);
            for (DataRow row : index.table().rows()) {
                String value = row.values().get(position);
                if (isInvalidAmount(value, index.table().format())) {
                    invalid.add(new InvalidAmount(index.keyOf(row), row.number(), column, value));
                }
            }
        }
        return List.copyOf(invalid);
    }

    /** An empty value is a missing amount, not an invalid one. */
    private boolean isInvalidAmount(String value, ValueFormat format) {
        return !value.isEmpty() && Amounts.parse(value, format).isEmpty();
    }
}
