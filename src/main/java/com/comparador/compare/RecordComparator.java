package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.ValueFormat;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Compares the records of two files. */
public class RecordComparator {

    private final TotalsCalculator totalsCalculator = new TotalsCalculator();
    private final LostZeroFinder lostZeroFinder = new LostZeroFinder();

    /** Compares without adding up any column. */
    public ComparisonResult compare(KeyIndex left, KeyIndex right, List<ColumnRule> rules) {
        return compare(left, right, rules, List.of());
    }

    public ComparisonResult compare(
            KeyIndex left, KeyIndex right, List<ColumnRule> rules, List<TotalColumns> totalColumns) {
        List<RecordKey> inBoth = left.uniqueRows().keySet().stream()
                .filter(right.uniqueRows()::containsKey)
                .toList();
        List<RecordKey> onlyInLeft = missingFrom(right, left);
        List<RecordKey> onlyInRight = missingFrom(left, right);
        List<KeyPair> lostZeros = lostZeroFinder.find(left, right, onlyInLeft, onlyInRight);
        // Their other columns are compared too: otherwise the lost zero would hide a wrong amount.
        List<KeyPair> compared =
                Stream.concat(inBoth.stream().map(key -> new KeyPair(key, key)), lostZeros.stream()).toList();
        return new ComparisonResult(
                left,
                right,
                without(onlyInLeft, lostZeros.stream().map(KeyPair::left)),
                without(onlyInRight, lostZeros.stream().map(KeyPair::right)),
                lostZeros,
                inBoth,
                findDifferences(left, right, compared, rules),
                countEquivalents(left, right, compared, rules),
                findInvalidAmounts(left, rules, ColumnRule::left, totalColumns.stream().map(TotalColumns::left)),
                findInvalidAmounts(right, rules, ColumnRule::right, totalColumns.stream().map(TotalColumns::right)),
                findInvalidDates(left, rules, ColumnRule::left),
                findInvalidDates(right, rules, ColumnRule::right),
                totalsCalculator.calculate(left.table(), right.table(), totalColumns, rules));
    }

    /** A key duplicated in the other file is not missing: it is already reported there as a duplicate. */
    private List<RecordKey> missingFrom(KeyIndex other, KeyIndex index) {
        return index.uniqueRows().keySet().stream()
                .filter(key -> !other.contains(key))
                .toList();
    }

    private List<RecordKey> without(List<RecordKey> keys, Stream<RecordKey> excluded) {
        Set<RecordKey> found = excluded.collect(Collectors.toSet());
        return keys.stream().filter(key -> !found.contains(key)).toList();
    }

    private List<ValueDifference> findDifferences(
            KeyIndex left, KeyIndex right, List<KeyPair> keys, List<ColumnRule> rules) {
        List<ValueDifference> differences = new ArrayList<>();
        for (ColumnRule rule : rules) {
            int leftPosition = left.table().columnIndex(rule.left());
            int rightPosition = right.table().columnIndex(rule.right());
            BiPredicate<String, String> differ = differenceCheck(rule, left.table().format(), right.table().format());
            for (KeyPair key : keys) {
                String leftValue = left.uniqueRows().get(key.left()).values().get(leftPosition);
                String rightValue = right.uniqueRows().get(key.right()).values().get(rightPosition);
                if (differ.test(leftValue, rightValue)) {
                    differences.add(new ValueDifference(key.left(), rule, leftValue, rightValue));
                }
            }
        }
        return List.copyOf(differences);
    }

    private int countEquivalents(KeyIndex left, KeyIndex right, List<KeyPair> keys, List<ColumnRule> rules) {
        int count = 0;
        for (ColumnRule rule : rules) {
            int leftPosition = left.table().columnIndex(rule.left());
            int rightPosition = right.table().columnIndex(rule.right());
            for (KeyPair key : keys) {
                String leftValue = left.uniqueRows().get(key.left()).values().get(leftPosition);
                String rightValue = right.uniqueRows().get(key.right()).values().get(rightPosition);
                count += rule.areEquivalent(leftValue, rightValue) ? 1 : 0;
            }
        }
        return count;
    }

    private BiPredicate<String, String> differenceCheck(ColumnRule rule, ValueFormat left, ValueFormat right) {
        return switch (rule.type()) {
            case TEXT -> (leftValue, rightValue) ->
                    !leftValue.equals(rightValue) && !rule.areEquivalent(leftValue, rightValue);
            case AMOUNT -> differenceCheck(amountParser(left), amountParser(right),
                    (one, other) -> Amounts.areEqual(one, other, rule.tolerance()));
            case DATE -> differenceCheck(dateParser(left), dateParser(right), LocalDate::equals);
        };
    }

    /** Equal texts are parsed too: the same text can be a different date in each side. */
    private <V> BiPredicate<String, String> differenceCheck(
            Function<String, Optional<V>> leftParser, Function<String, Optional<V>> rightParser,
            BiPredicate<V, V> areEqual) {
        return (left, right) -> {
            if (left.isEmpty() || right.isEmpty()) {
                return !left.equals(right) && !isInvalid(left, leftParser) && !isInvalid(right, rightParser);
            }
            Optional<V> leftValue = leftParser.apply(left);
            Optional<V> rightValue = rightParser.apply(right);
            // Invalid values are reported by findInvalid, not as a difference.
            return leftValue.isPresent() && rightValue.isPresent()
                    && !areEqual.test(leftValue.get(), rightValue.get());
        };
    }

    private Function<String, Optional<BigDecimal>> amountParser(ValueFormat format) {
        return text -> Amounts.parse(text, format);
    }

    private Function<String, Optional<LocalDate>> dateParser(ValueFormat format) {
        return new Dates(format.dateFormat())::parse;
    }

    private List<InvalidValue> findInvalidAmounts(
            KeyIndex index, List<ColumnRule> rules, Function<ColumnRule, String> columnOf, Stream<String> totals) {
        Stream<String> columns = Stream.concat(columnsOf(rules, ColumnRule.Type.AMOUNT, columnOf), totals);
        return findInvalid(index, columns, amountParser(index.table().format()));
    }

    private List<InvalidValue> findInvalidDates(
            KeyIndex index, List<ColumnRule> rules, Function<ColumnRule, String> columnOf) {
        Stream<String> columns = Stream.concat(
                index.keyReader().dateColumns().stream(), columnsOf(rules, ColumnRule.Type.DATE, columnOf));
        return findInvalid(index, columns,
                dateParser(index.table().format()));
    }

    private Stream<String> columnsOf(
            List<ColumnRule> rules, ColumnRule.Type type, Function<ColumnRule, String> columnOf) {
        return rules.stream().filter(rule -> rule.type() == type).map(columnOf);
    }

    /** Checks every row, so a bad value is reported even if its record is in only one file. */
    private <V> List<InvalidValue> findInvalid(
            KeyIndex index, Stream<String> columns, Function<String, Optional<V>> parser) {
        List<InvalidValue> invalid = new ArrayList<>();
        for (String column : columns.distinct().toList()) {
            int position = index.table().columnIndex(column);
            for (DataRow row : index.table().rows()) {
                String value = row.values().get(position);
                if (isInvalid(value, parser)) {
                    invalid.add(new InvalidValue(index.keyOf(row), row.number(), column, value));
                }
            }
        }
        return List.copyOf(invalid);
    }

    /** An empty value is missing, not invalid. */
    private <V> boolean isInvalid(String value, Function<String, Optional<V>> parser) {
        return !value.isEmpty() && parser.apply(value).isEmpty();
    }
}
