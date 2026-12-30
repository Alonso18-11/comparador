package com.comparador.ui;

import com.comparador.compare.Amounts;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.InvalidValue;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.KeyPair;
import com.comparador.compare.RecordKey;
import com.comparador.compare.Totals;
import com.comparador.compare.ValueDifference;
import com.comparador.config.ComparisonConfig;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.draft.ComparisonProposal.Columns;
import com.comparador.report.SummaryReport;
import com.comparador.ui.Problem.Group;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** What the third step shows about a result. It never decides whether something matches: the engine already did. */
class ResultView {

    /** @param different true to highlight the values */
    record SummaryLine(String label, String left, String right, String outcome, boolean different) {
    }

    /** A column of the chosen record. */
    record DetailLine(String column, String left, String right, String outcome, boolean different) {
    }

    private static final String NO_VALUE = "—";

    private record Cell(long row, String column) {
    }

    private final ComparisonConfig config;
    private final ComparisonResult result;
    private final List<Columns> notCompared;
    private final List<String> unconfirmed;
    private final List<String> notes = new ArrayList<>();
    private final List<Problem> problems = new ArrayList<>();
    private final Map<Group, Integer> counts = new EnumMap<>(Group.class);
    private final Map<RecordKey, RecordKey> rightKeys = new HashMap<>();
    private final Map<RecordKey, RecordKey> leftKeys = new HashMap<>();
    private final Map<Cell, String> invalidLeft = new HashMap<>();
    private final Map<Cell, String> invalidRight = new HashMap<>();
    private final Set<ValueDifference> differences;

    /**
     * @param unconfirmed decisions taken for the user, to show them with the result
     * @param notCompared pairs of columns that are not compared, to show them together
     */
    ResultView(ComparisonConfig config, ComparisonResult result, List<String> unconfirmed, List<Columns> notCompared) {
        this.config = config;
        this.result = result;
        this.notCompared = notCompared;
        this.unconfirmed = unconfirmed;
        this.differences = new HashSet<>(result.differences());
        notes.addAll(new SummaryReport().notes(config, result));
        notes.addAll(unconfirmed);
        for (KeyPair pair : result.lostZeros()) {
            rightKeys.put(pair.left(), pair.right());
            leftKeys.put(pair.right(), pair.left());
        }
        addProblems();
        problems.forEach(problem -> counts.merge(problem.group(), 1, Integer::sum));
    }

    ComparisonConfig config() {
        return config;
    }

    ComparisonResult result() {
        return result;
    }

    boolean matches() {
        return result.matches();
    }

    String verdict() {
        return matches() ? "CUADRA" : "NO CUADRA";
    }

    String explanation() {
        long records = result.totals().leftCount();
        if (matches()) {
            return records == 1 ? "El único registro coincide." : "Los " + records + " registros coinciden.";
        }
        if (result.onlyTotalsDiffer()) {
            return "Los registros coinciden, pero las sumas no.";
        }
        return problems.size() == 1 ? "1 problema encontrado" : problems.size() + " problemas encontrados";
    }

    /** Decisions taken for the user. */
    List<String> unconfirmed() {
        return unconfirmed;
    }

    /** What the user should know besides the problems. */
    List<String> notes() {
        return notes;
    }

    List<SummaryLine> summary() {
        List<SummaryLine> lines = new ArrayList<>();
        Totals totals = result.totals();
        boolean sameCount = totals.leftCount() == totals.rightCount();
        lines.add(new SummaryLine("Registros", String.valueOf(totals.leftCount()), String.valueOf(totals.rightCount()),
                sameCount ? "= Igual" : "≠ Distinto", !sameCount));
        int skippedLeft = result.left().table().skippedRows().orElse(0);
        int skippedRight = result.right().table().skippedRows().orElse(0);
        if (skippedLeft + skippedRight > 0) {
            lines.add(new SummaryLine(
                    "Filas ignoradas", String.valueOf(skippedLeft), String.valueOf(skippedRight), "", false));
        }
        for (Totals.Sums sums : totals.sums()) {
            String outcome = !sums.match() ? "≠ Distinta"
                    : sums.left().compareTo(sums.right()) == 0 ? "= Igual" : "= Dentro de la tolerancia";
            lines.add(new SummaryLine(SummaryReport.sumLabel(sums, totals), sums.left().toPlainString(),
                    sums.right().toPlainString(), outcome, !sums.match()));
        }
        return lines;
    }

    /** Groups to list, with their number of problems. */
    Map<Group, Integer> groups() {
        Map<Group, Integer> groups = new EnumMap<>(Group.class);
        for (Group group : Group.values()) {
            int count = counts.getOrDefault(group, 0);
            if (count > 0 || group.alwaysListed) {
                groups.put(group, count);
            }
        }
        return groups;
    }

    int problemCount() {
        return problems.size();
    }

    /**
     * @param group empty for all of them
     * @param search part of the key, as it is written in any of the sides
     */
    List<Problem> problems(Optional<Group> group, String search) {
        String text = search.strip();
        return problems.stream()
                .filter(problem -> group.isEmpty() || problem.group() == group.get())
                .filter(problem -> text.isEmpty() || problem.isFor(text)).toList();
    }

    /** Why the table is empty. */
    String emptyMessage(String search) {
        if (!search.isBlank() && !problems.isEmpty()) {
            return "Ningún problema coincide con la búsqueda.";
        }
        List<String> reasons = new SummaryReport().notes(config, result);
        return reasons.isEmpty() ? "No hay problemas que listar." : String.join("\n", reasons);
    }

    // Problems

    private void addProblems() {
        KeyIndex left = result.left();
        KeyIndex right = result.right();
        for (RecordKey key : result.onlyInLeft()) {
            DataRow row = left.uniqueRows().get(key);
            problems.add(new Problem(Group.ONLY_IN_LEFT, "Solo en izquierda", Problem.text(key), "",
                    left.table().rowLabel(row.number()), NO_VALUE, NO_VALUE, NO_VALUE, row, null));
        }
        for (RecordKey key : result.onlyInRight()) {
            DataRow row = right.uniqueRows().get(key);
            problems.add(new Problem(Group.ONLY_IN_RIGHT, "Solo en derecha", Problem.text(key), "",
                    right.table().rowLabel(row.number()), NO_VALUE, NO_VALUE, NO_VALUE, null, row));
        }
        result.lostZeros().forEach(this::addLostZero);
        for (ValueDifference difference : result.differences()) {
            RecordKey key = difference.key();
            DataRow row = left.uniqueRows().get(key);
            problems.add(new Problem(Group.DIFFERENCES, "Diferencia", Problem.text(key), rightKey(key),
                    left.table().rowLabel(row.number()), names(difference.rule().left(), difference.rule().right()),
                    difference.leftValue(), difference.rightValue(), row, rightRow(key)));
        }
        addDuplicates(left, "izquierda");
        addDuplicates(right, "derecha");
        addEmptyKeys(left, true);
        addEmptyKeys(right, false);
        addInvalid(result.invalidAmountsLeft(), "Monto inválido", true);
        addInvalid(result.invalidAmountsRight(), "Monto inválido", false);
        addInvalid(result.invalidDatesLeft(), "Fecha inválida", true);
        addInvalid(result.invalidDatesRight(), "Fecha inválida", false);
    }

    private void addLostZero(KeyPair pair) {
        List<String> one = pair.left().values();
        List<String> other = pair.right().values();
        List<Integer> changed = IntStream.range(0, one.size()).filter(i -> !one.get(i).equals(other.get(i))).boxed().toList();
        DataRow row = result.left().uniqueRows().get(pair.left());
        problems.add(new Problem(Group.LOST_ZEROS, "Cero inicial perdido", Problem.text(pair.left()),
                Problem.text(pair.right()), result.left().table().rowLabel(row.number()),
                changed.stream().map(i -> names(config.leftKey().get(i), config.rightKey().get(i)))
                        .collect(Collectors.joining(", ")),
                changed.stream().map(one::get).collect(Collectors.joining(", ")),
                changed.stream().map(other::get).collect(Collectors.joining(", ")),
                row, result.right().uniqueRows().get(pair.right())));
    }

    private void addDuplicates(KeyIndex side, String name) {
        side.duplicateRowNumbers().forEach((key, rows) -> problems.add(new Problem(Group.DUPLICATE_KEYS,
                "Clave duplicada en " + name, Problem.text(key), "",
                rows.stream().map(side.table()::rowLabel).collect(Collectors.joining(", ")),
                NO_VALUE, NO_VALUE, NO_VALUE, null, null)));
    }

    private void addEmptyKeys(KeyIndex side, boolean left) {
        Map<Long, DataRow> rows = rows(side.table(), new HashSet<>(side.emptyKeyRowNumbers()));
        for (long number : side.emptyKeyRowNumbers()) {
            DataRow row = rows.get(number);
            problems.add(new Problem(Group.EMPTY_KEYS, "Clave vacía en " + (left ? "izquierda" : "derecha"), "", "",
                    side.table().rowLabel(number), NO_VALUE, NO_VALUE, NO_VALUE, left ? row : null, left ? null : row));
        }
    }

    private void addInvalid(List<InvalidValue> values, String what, boolean left) {
        KeyIndex side = left ? result.left() : result.right();
        Map<Long, DataRow> rows = rows(side.table(),
                values.stream().map(InvalidValue::rowNumber).collect(Collectors.toSet()));
        for (InvalidValue invalid : values) {
            (left ? invalidLeft : invalidRight).put(new Cell(invalid.rowNumber(), invalid.column()), what);
            DataRow row = rows.get(invalid.rowNumber());
            RecordKey key = invalid.key();
            // Only a key that is once in its side can be looked for in the other one.
            boolean unique = side.uniqueRows().get(key) == row;
            DataRow other = !unique ? null : left ? rightRow(key) : leftRow(key);
            RecordKey otherKey = left ? rightKeys.get(key) : leftKeys.get(key);
            problems.add(new Problem(Group.INVALID_VALUES, what + " en " + (left ? "izquierda" : "derecha"),
                    Problem.text(key), otherKey == null ? "" : Problem.text(otherKey),
                    side.table().rowLabel(invalid.rowNumber()), invalid.column(),
                    left ? invalid.value() : NO_VALUE, left ? NO_VALUE : invalid.value(),
                    left ? row : other, left ? other : row));
        }
    }

    private Map<Long, DataRow> rows(DataTable table, Set<Long> numbers) {
        return numbers.isEmpty() ? Map.of() : table.rows().stream().filter(row -> numbers.contains(row.number()))
                .collect(Collectors.toMap(DataRow::number, row -> row));
    }

    private String rightKey(RecordKey leftKey) {
        return rightKeys.containsKey(leftKey) ? Problem.text(rightKeys.get(leftKey)) : "";
    }

    private DataRow rightRow(RecordKey leftKey) {
        return result.right().uniqueRows().get(rightKeys.getOrDefault(leftKey, leftKey));
    }

    private DataRow leftRow(RecordKey rightKey) {
        return result.left().uniqueRows().get(leftKeys.getOrDefault(rightKey, rightKey));
    }

    private static String names(String left, String right) {
        return left.equals(right) ? left : left + " con " + right;
    }

    // Chosen record

    /** Empty if there is no single record to show. */
    List<DetailLine> detail(Problem problem) {
        if (problem.leftRow() == null && problem.rightRow() == null) {
            return List.of();
        }
        List<DetailLine> lines = new ArrayList<>();
        Set<String> leftShown = new HashSet<>();
        Set<String> rightShown = new HashSet<>();
        for (int i = 0; i < config.leftKey().size(); i++) {
            String left = config.leftKey().get(i);
            String right = config.rightKey().get(i);
            leftShown.add(left);
            rightShown.add(right);
            lines.add(line(problem, left, right, keyOutcome(problem, i, left, right)));
        }
        for (ColumnRule rule : config.rules()) {
            leftShown.add(rule.left());
            rightShown.add(rule.right());
            lines.add(line(problem, rule.left(), rule.right(), outcome(problem, rule)));
        }
        for (Columns pair : notCompared) {
            if (!leftShown.contains(pair.left()) && !rightShown.contains(pair.right())) {
                leftShown.add(pair.left());
                rightShown.add(pair.right());
                lines.add(line(problem, pair.left(), pair.right(), "No se compara"));
            }
        }
        addOthers(lines, problem.leftRow(), result.left().table(), leftShown, true);
        addOthers(lines, problem.rightRow(), result.right().table(), rightShown, false);
        return lines;
    }

    private void addOthers(List<DetailLine> lines, DataRow row, DataTable table, Set<String> shown, boolean left) {
        for (int i = 0; row != null && i < table.columns().size(); i++) {
            String column = table.columns().get(i);
            if (!shown.contains(column)) {
                String value = row.values().get(i);
                lines.add(new DetailLine(column, left ? value : NO_VALUE, left ? NO_VALUE : value, "No se compara", false));
            }
        }
    }

    private DetailLine line(Problem problem, String left, String right, String outcome) {
        return new DetailLine(names(left, right), value(result.left(), problem.leftRow(), left),
                value(result.right(), problem.rightRow(), right), outcome, outcome.startsWith("≠"));
    }

    private String value(KeyIndex side, DataRow row, String column) {
        return row == null ? NO_VALUE : row.values().get(side.table().columnIndex(column));
    }

    private String keyOutcome(Problem problem, int position, String left, String right) {
        Optional<String> special = invalidOrAlone(problem, left, right);
        if (special.isPresent()) {
            return special.get();
        }
        // The two rows are together, so only the zeros can be different.
        boolean lostZero = result.lostZeros().stream()
                .filter(pair -> result.left().uniqueRows().get(pair.left()) == problem.leftRow())
                .anyMatch(pair -> !pair.left().values().get(position).equals(pair.right().values().get(position)));
        return lostZero ? "≠ Perdió el cero inicial" : "Igual";
    }

    private String outcome(Problem problem, ColumnRule rule) {
        Optional<String> special = invalidOrAlone(problem, rule.left(), rule.right());
        if (special.isPresent()) {
            return special.get();
        }
        String left = value(result.left(), problem.leftRow(), rule.left());
        String right = value(result.right(), problem.rightRow(), rule.right());
        boolean different = differences.stream().anyMatch(difference -> difference.rule().equals(rule)
                && result.left().uniqueRows().get(difference.key()) == problem.leftRow());
        if (different) {
            return "≠ Distinto";
        }
        return switch (rule.type()) {
            case TEXT -> left.equals(right) ? "Igual" : "Equivalente";
            case DATE -> "Igual";
            case AMOUNT -> {
                Optional<BigDecimal> one = Amounts.parse(left, result.left().table().format());
                Optional<BigDecimal> other = Amounts.parse(right, result.right().table().format());
                yield one.isPresent() && other.isPresent() && one.get().compareTo(other.get()) != 0
                        ? "Dentro de la tolerancia" : "Igual";
            }
        };
    }

    private Optional<String> invalidOrAlone(Problem problem, String left, String right) {
        DataRow leftRow = problem.leftRow();
        DataRow rightRow = problem.rightRow();
        String invalid = leftRow == null ? null : invalidLeft.get(new Cell(leftRow.number(), left));
        if (invalid == null && rightRow != null) {
            invalid = invalidRight.get(new Cell(rightRow.number(), right));
        }
        if (invalid != null) {
            return Optional.of("≠ " + invalid);
        }
        if (leftRow != null && rightRow != null) {
            return Optional.empty();
        }
        return Optional.of(switch (problem.group()) {
            case ONLY_IN_LEFT -> "No está en la derecha";
            case ONLY_IN_RIGHT -> "No está en la izquierda";
            default -> "No se pudo comparar";
        });
    }
}
