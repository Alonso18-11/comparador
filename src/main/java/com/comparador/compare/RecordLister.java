package com.comparador.compare;

import com.comparador.data.DataRow;
import com.comparador.data.ValueFormat;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/** Lists every record of both sides with its outcome. It does not compare again: it uses the result. */
public class RecordLister {

    private record Cell(long row, String column) {
    }

    private final KeyIndex left;
    private final KeyIndex right;
    private final List<ColumnRule> rules;
    private final Map<RecordKey, Set<ColumnRule>> differences = new HashMap<>();
    private final Map<RecordKey, RecordKey> lostZeros = new HashMap<>();
    private final Set<Cell> invalidLeft;
    private final Set<Cell> invalidRight;
    private final Set<Long> invalidRowsLeft = new HashSet<>();
    private final Set<Long> invalidRowsRight = new HashSet<>();

    public RecordLister(ComparisonResult result, List<ColumnRule> rules) {
        this.left = result.left();
        this.right = result.right();
        this.rules = rules;
        result.lostZeros().forEach(pair -> lostZeros.put(pair.left(), pair.right()));
        for (ValueDifference difference : result.differences()) {
            differences.computeIfAbsent(difference.key(), key -> new HashSet<>()).add(difference.rule());
        }
        this.invalidLeft = cells(invalidRowsLeft, result.invalidAmountsLeft(), result.invalidDatesLeft());
        this.invalidRight = cells(invalidRowsRight, result.invalidAmountsRight(), result.invalidDatesRight());
    }

    /** Records with problems first. Each group follows the left side, and then what is only in the right one. */
    public List<RecordLine> list() {
        List<RecordLine> problems = new ArrayList<>();
        List<RecordLine> equal = new ArrayList<>();
        for (DataRow row : left.table().rows()) {
            RecordLine line = leftLine(row);
            (line.status() == RecordStatus.EQUAL ? equal : problems).add(line);
        }
        Set<RecordKey> pairedWithoutZeros = new HashSet<>(lostZeros.values());
        for (DataRow row : right.table().rows()) {
            // If the key is unique in both sides or was paired, the record was already listed with its left row.
            RecordKey key = right.keyOf(row);
            boolean listed = left.uniqueRows().containsKey(key) && right.uniqueRows().containsKey(key)
                    || pairedWithoutZeros.contains(key);
            if (!listed) {
                problems.add(line(statusAlone(row, right, left, RecordStatus.ONLY_IN_RIGHT), key, null, row));
            }
        }
        problems.addAll(equal);
        return problems;
    }

    private RecordLine leftLine(DataRow row) {
        RecordKey key = left.keyOf(row);
        DataRow match = left.uniqueRows().containsKey(key) ? right.uniqueRows().get(lostZeros.getOrDefault(key, key)) : null;
        return match == null
                ? line(statusAlone(row, left, right, RecordStatus.ONLY_IN_LEFT), key, row, null)
                : line(statusOfPair(key, row, match), key, row, match);
    }

    /** A key duplicated in the other side is not missing there, but it could not be compared either. */
    private RecordStatus statusAlone(DataRow row, KeyIndex own, KeyIndex other, RecordStatus missing) {
        if (own.invalidKeyRowNumbers().contains(row.number())) {
            return RecordStatus.INVALID_VALUE;
        }
        RecordKey key = own.keyOf(row);
        if (key.isEmpty()) {
            return RecordStatus.EMPTY_KEY;
        }
        return own.duplicateRowNumbers().containsKey(key) || other.contains(key)
                ? RecordStatus.DUPLICATE_KEY
                : missing;
    }

    private RecordStatus statusOfPair(RecordKey key, DataRow leftRow, DataRow rightRow) {
        if (invalidRowsLeft.contains(leftRow.number()) || invalidRowsRight.contains(rightRow.number())) {
            return RecordStatus.INVALID_VALUE;
        }
        if (lostZeros.containsKey(key)) {
            return RecordStatus.LOST_ZERO;
        }
        return differences.containsKey(key) ? RecordStatus.DIFFERENT : RecordStatus.EQUAL;
    }

    private RecordLine line(RecordStatus status, RecordKey key, DataRow leftRow, DataRow rightRow) {
        List<RecordLine.Pair> values = new ArrayList<>();
        for (ColumnRule rule : rules) {
            boolean differs = leftRow != null && rightRow != null
                    && differences.getOrDefault(key, Set.of()).contains(rule);
            values.add(new RecordLine.Pair(
                    value(left, leftRow, rule.left(), rule, differs, invalidLeft),
                    value(right, rightRow, rule.right(), rule, differs, invalidRight)));
        }
        return new RecordLine(status, key, Optional.ofNullable(lostZeros.get(key)), number(leftRow), number(rightRow), List.copyOf(values));
    }

    private RecordLine.Value value(
            KeyIndex side, DataRow row, String column, ColumnRule rule, boolean differs, Set<Cell> invalid) {
        if (row == null) {
            return new RecordLine.Value("", Optional.empty(), false);
        }
        String text = row.values().get(side.table().columnIndex(column));
        ValueFormat format = side.table().format();
        Optional<BigDecimal> amount = rule.type() == ColumnRule.Type.AMOUNT
                ? Amounts.parse(text, format)
                : Optional.empty();
        return new RecordLine.Value(text, amount, differs || invalid.contains(new Cell(row.number(), column)));
    }

    private OptionalLong number(DataRow row) {
        return row == null ? OptionalLong.empty() : OptionalLong.of(row.number());
    }

    @SafeVarargs
    private static Set<Cell> cells(Set<Long> rows, List<InvalidValue>... groups) {
        Set<Cell> cells = new HashSet<>();
        for (List<InvalidValue> group : groups) {
            for (InvalidValue invalid : group) {
                cells.add(new Cell(invalid.rowNumber(), invalid.column()));
                rows.add(invalid.rowNumber());
            }
        }
        return cells;
    }
}
