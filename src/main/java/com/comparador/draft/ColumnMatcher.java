package com.comparador.draft;

import com.comparador.compare.ColumnRule;
import com.comparador.draft.Proposal.Match;
import com.comparador.draft.Proposal.Pair;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/** Suggests the key and the columns to compare. */
class ColumnMatcher {

    private static final double SAME_COLUMN = 0.8;
    private static final int MAX_RECORDS = 5_000;

    private record Similarity(Pair pair, double value) {
    }

    private final SideData left;
    private final SideData right;
    private final Set<Integer> usedLeft = new HashSet<>();
    private final Set<Integer> usedRight = new HashSet<>();
    private final List<Match> matches = new ArrayList<>();
    private List<Proposal.LostZero> lostZeros = List.of();
    /** Some of the records found in both sides. */
    private List<SuggestionFinder.Common> common = List.of();

    ColumnMatcher(FileLayout left, FileLayout right) {
        DateOrderResolver.Sides sides = new DateOrderResolver().resolve(new SideData(left), new SideData(right));
        this.left = sides.left();
        this.right = sides.right();
    }

    Proposal propose() {
        List<String> numberingLeft = new ArrayList<>();
        List<String> numberingRight = new ArrayList<>();
        Optional<KeyFinder.Key> key = new KeyFinder(left, right).find();
        List<Pair> keyColumns = key.map(KeyFinder.Key::columns).orElse(List.of());
        keyColumns.forEach(this::use);
        setNumberingAside(numberingLeft, numberingRight);

        matchByName();
        if (key.isPresent()) {
            matchByValues(keyColumns);
        }
        List<Proposal.Suggestion> suggestions = new SuggestionFinder(left, right, common, this::typeOf)
                .find(free(left, usedLeft), free(right, usedRight));
        matches.sort(Comparator.comparingInt(match -> match.columns().left()));
        return new Proposal(
                side(left, key.map(KeyFinder.Key::repeatedLeft).orElse(0), numberingLeft, usedLeft),
                side(right, key.map(KeyFinder.Key::repeatedRight).orElse(0), numberingRight, usedRight),
                keyColumns, keyColumns.stream().map(this::typeOfKey).toList(), lostZeros, matches,
                suggestions);
    }

    private void use(Pair pair) {
        usedLeft.add(pair.left());
        usedRight.add(pair.right());
    }

    /** If a column numbers the rows in one side, the one with the same name does it in the other too. */
    private void setNumberingAside(List<String> namesLeft, List<String> namesRight) {
        Set<String> names = new HashSet<>();
        for (int column : free(left, usedLeft)) {
            if (left.onlyNumbersRows(column)) {
                names.add(left.simpleName(column));
            }
        }
        for (int column : free(right, usedRight)) {
            if (right.onlyNumbersRows(column)) {
                names.add(right.simpleName(column));
            }
        }
        names.remove("");
        setAside(left, usedLeft, names, namesLeft);
        setAside(right, usedRight, names, namesRight);
    }

    private void setAside(SideData side, Set<Integer> used, Set<String> names, List<String> found) {
        for (int column : free(side, used)) {
            if (side.onlyNumbersRows(column) || names.contains(side.simpleName(column))) {
                used.add(column);
                found.add(side.layout.columns().get(column));
            }
        }
    }

    private void matchByName() {
        for (int l : free(left, usedLeft)) {
            String name = left.simpleName(l);
            List<Integer> same = free(right, usedRight).stream()
                    .filter(r -> !name.isEmpty() && name.equals(right.simpleName(r))).toList();
            long sameInLeft = free(left, usedLeft).stream()
                    .filter(other -> name.equals(left.simpleName(other))).count();
            if (same.size() == 1 && sameInLeft == 1) {
                add(new Pair(l, same.get(0)), false);
            }
        }
    }

    /** Uses the records whose key is only once in each side. */
    private void matchByValues(List<Pair> key) {
        Map<List<String>, Integer> leftRows = left.uniqueRecords(key.stream().map(Pair::left).toList());
        Map<List<String>, Integer> rightRows = right.uniqueRecords(key.stream().map(Pair::right).toList());
        List<List<String>> shared = leftRows.keySet().stream().filter(rightRows::containsKey).toList();
        // The dates of the key can be written in another way, but any other column must have the same text.
        List<Pair> texts = key.stream().filter(pair -> typeOfKey(pair) == ColumnRule.Type.TEXT).toList();
        lostZeros = shared.stream().filter(values -> texts.stream().anyMatch(pair ->
                        !left.value(leftRows.get(values), pair.left())
                                .equals(right.value(rightRows.get(values), pair.right()))))
                .sorted(Comparator.comparing(leftRows::get))
                .map(values -> new Proposal.LostZero(
                        key.stream().map(pair -> left.value(leftRows.get(values), pair.left())).toList(),
                        key.stream().map(pair -> right.value(rightRows.get(values), pair.right())).toList()))
                .toList();
        int step = Math.max(1, (int) Math.ceil(shared.size() / (double) MAX_RECORDS));
        List<List<String>> chosen = IntStream.range(0, shared.size())
                .filter(i -> i % step == 0).mapToObj(shared::get).toList();
        common = chosen.stream()
                .map(values -> new SuggestionFinder.Common(leftRows.get(values), rightRows.get(values))).toList();

        Map<Integer, List<String>> leftValues = values(left, usedLeft, chosen, leftRows);
        Map<Integer, List<String>> rightValues = values(right, usedRight, chosen, rightRows);
        List<Similarity> similar = new ArrayList<>();
        leftValues.forEach((l, one) -> rightValues.forEach((r, other) -> {
            double value = similarity(one, other);
            if (value >= SAME_COLUMN) {
                similar.add(new Similarity(new Pair(l, r), value));
            }
        }));
        similar.sort(Comparator.comparingDouble(Similarity::value).reversed()
                .thenComparingInt(item -> item.pair().left()).thenComparingInt(item -> item.pair().right()));
        for (Similarity item : similar) {
            if (!usedLeft.contains(item.pair().left()) && !usedRight.contains(item.pair().right())) {
                add(item.pair(), true);
            }
        }
    }

    private Map<Integer, List<String>> values(
            SideData side, Set<Integer> used, List<List<String>> keys, Map<List<String>, Integer> rows) {
        Map<Integer, List<String>> values = new HashMap<>();
        for (int column : free(side, used)) {
            values.put(column, keys.stream().map(key -> side.comparable(rows.get(key), column)).toList());
        }
        return values;
    }

    /** Part of the records with the same value, without counting the ones that are empty in both sides. */
    private double similarity(List<String> one, List<String> other) {
        int equal = 0;
        int total = 0;
        for (int i = 0; i < one.size(); i++) {
            if (!one.get(i).isEmpty() || !other.get(i).isEmpty()) {
                total++;
                equal += one.get(i).equals(other.get(i)) ? 1 : 0;
            }
        }
        return total == 0 ? 0 : (double) equal / total;
    }

    private void add(Pair pair, boolean byValues) {
        use(pair);
        ColumnRule.Type type = typeOf(pair);
        matches.add(new Match(pair, type, byValues, notAmounts(pair, type)));
    }

    private Optional<Proposal.NotAmounts> notAmounts(Pair pair, ColumnRule.Type type) {
        if (type == ColumnRule.Type.DATE) {
            return Optional.empty();
        }
        boolean text = type == ColumnRule.Type.TEXT;
        if (text && !(left.halfAreAmounts(pair.left()) && right.halfAreAmounts(pair.right())
                && (left.hasAmountsWithDecimals(pair.left()) || right.hasAmountsWithDecimals(pair.right())))) {
            return Optional.empty();
        }
        Proposal.OddValues one = left.notAmounts(pair.left(), text);
        Proposal.OddValues other = right.notAmounts(pair.right(), text);
        return one.records().isEmpty() && other.records().isEmpty()
                ? Optional.empty() : Optional.of(new Proposal.NotAmounts(one, other));
    }

    /** An amount is never part of a key. */
    private ColumnRule.Type typeOfKey(Pair pair) {
        return left.isDate(pair.left()) && right.isDate(pair.right()) ? ColumnRule.Type.DATE : ColumnRule.Type.TEXT;
    }

    /** Text is the strictest type, so it is the one used in case of doubt. */
    private ColumnRule.Type typeOf(Pair pair) {
        if (left.isAmount(pair.left()) && right.isAmount(pair.right())
                && (left.hasDecimals(pair.left()) || right.hasDecimals(pair.right()))) {
            return ColumnRule.Type.AMOUNT;
        }
        return left.isDate(pair.left()) && right.isDate(pair.right()) ? ColumnRule.Type.DATE : ColumnRule.Type.TEXT;
    }

    private List<Integer> free(SideData side, Set<Integer> used) {
        return IntStream.range(0, side.columnCount())
                .filter(column -> side.isUsable(column) && !used.contains(column)).boxed().toList();
    }

    private Proposal.Side side(SideData side, int repeatedKeys, List<String> numbering, Set<Integer> used) {
        List<String> unmatched = IntStream.range(0, side.columnCount())
                .filter(column -> !used.contains(column) && !side.layout.columns().get(column).isEmpty())
                .mapToObj(column -> side.layout.columns().get(column)).toList();
        return new Proposal.Side(
                side.layout.columns(), side.formats, repeatedKeys, numbering, unmatched);
    }
}
