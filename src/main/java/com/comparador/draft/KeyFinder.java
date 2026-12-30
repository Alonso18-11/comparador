package com.comparador.draft;

import com.comparador.draft.Proposal.Pair;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Looks for the smallest combination of columns that identifies the records in both sides. */
class KeyFinder {

    private static final int MAX_KEY_COLUMNS = 3;
    /** Limits the combinations to try when many columns have values in common. */
    private static final int MAX_PAIRS = 8;
    private static final int PROBES = 200;

    /** @param repeatedLeft rows whose key was already in another row */
    record Key(List<Pair> columns, int common, int repeatedLeft, int repeatedRight, boolean repeatedInBoth) {

        int repeated() {
            return repeatedLeft + repeatedRight;
        }
    }

    private record Keys(Map<List<String>, Integer> times, int incomplete) {

        int repeated() {
            return times.values().stream().mapToInt(count -> count - 1).sum();
        }
    }

    private record Candidate(Pair pair, boolean sameName, double overlap) {
    }

    private final SideData left;
    private final SideData right;

    KeyFinder(SideData left, SideData right) {
        this.left = left;
        this.right = right;
    }

    Optional<Key> find() {
        List<Pair> pairs = findPairs();
        List<Key> complete = new ArrayList<>();
        for (int size = 1; size <= MAX_KEY_COLUMNS; size++) {
            List<Key> keys = combinations(pairs, size);
            // A key repeated in both sides is not an error of the data: another column is missing in it.
            Optional<Key> best = best(keys.stream().filter(key -> !key.repeatedInBoth()).toList());
            if (best.isPresent()) {
                return best.get().columns().stream().allMatch(this::isDate)
                        ? withIdentifier(combinations(pairs, size + 1)).or(() -> best)
                        : best;
            }
            if (complete.isEmpty()) {
                best(keys).ifPresent(complete::add);
            }
        }
        return complete.stream().findFirst();
    }

    /**
     * In a small file the dates may not be repeated by chance, but what identifies a payment is also its client.
     * A report with one row for each day does not have such a column, and there the date is enough.
     */
    private Optional<Key> withIdentifier(List<Key> keys) {
        return best(keys.stream().filter(key -> !key.repeatedInBoth())
                .filter(key -> key.columns().stream().anyMatch(pair -> !isDate(pair) && hasCodes(pair))).toList());
    }

    private boolean isDate(Pair pair) {
        return left.isDate(pair.left()) && right.isDate(pair.right());
    }

    private boolean hasCodes(Pair pair) {
        return FormatDetector.mostly(left.filled.get(pair.left()), value -> value.chars().anyMatch(Character::isDigit));
    }

    private List<Key> combinations(List<Pair> pairs, int size) {
        List<Key> keys = new ArrayList<>();
        addCombinations(pairs, 0, size, List.of(), keys);
        return keys;
    }

    /** Pairs of columns that share at least half of their values. */
    private List<Pair> findPairs() {
        List<Set<String>> rightValues = new ArrayList<>();
        for (int column = 0; column < right.columnCount(); column++) {
            rightValues.add(canBeKey(right, column) ? right.distinctKeyValues(column) : Set.of());
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int l = 0; l < left.columnCount(); l++) {
            if (!canBeKey(left, l)) {
                continue;
            }
            Set<String> values = left.distinctKeyValues(l);
            for (int r = 0; r < right.columnCount(); r++) {
                double overlap = overlap(values, rightValues.get(r));
                if (overlap >= 0.5) {
                    String name = left.simpleName(l);
                    candidates.add(new Candidate(
                            new Pair(l, r), !name.isEmpty() && name.equals(right.simpleName(r)), overlap));
                }
            }
        }
        return candidates.stream()
                .sorted(Comparator.comparing(Candidate::sameName).thenComparing(Candidate::overlap).reversed())
                .limit(MAX_PAIRS)
                .map(Candidate::pair)
                .sorted(Comparator.comparing(Pair::left))
                .toList();
    }

    private boolean canBeKey(SideData side, int column) {
        return side.isUsable(column) && !side.filled.get(column).isEmpty() && !side.onlyNumbersRows(column)
                && !(side.isAmount(column) && side.hasDecimals(column));
    }

    private double overlap(Set<String> one, Set<String> other) {
        Set<String> small = one.size() <= other.size() ? one : other;
        Set<String> large = small == one ? other : one;
        if (small.isEmpty()) {
            return 0;
        }
        // Unrelated columns are discarded with some values spread over the column, to be fast in large files.
        int step = Math.max(1, small.size() / PROBES);
        int position = 0;
        int probes = 0;
        int found = 0;
        for (String value : small) {
            if (position++ % step == 0) {
                probes++;
                found += large.contains(value) ? 1 : 0;
            }
        }
        if (step > 1 && found < probes * 0.3) {
            return 0;
        }
        return (double) small.stream().filter(large::contains).count() / small.size();
    }

    private void addCombinations(List<Pair> pairs, int from, int missing, List<Pair> chosen, List<Key> keys) {
        if (missing == 0) {
            evaluate(chosen).ifPresent(keys::add);
            return;
        }
        for (int i = from; i < pairs.size(); i++) {
            Pair pair = pairs.get(i);
            if (chosen.stream().noneMatch(used -> used.left() == pair.left() || used.right() == pair.right())) {
                List<Pair> next = new ArrayList<>(chosen);
                next.add(pair);
                addCombinations(pairs, i + 1, missing - 1, next, keys);
            }
        }
    }

    /** Empty if those columns do not identify the records well enough. */
    private Optional<Key> evaluate(List<Pair> columns) {
        Keys leftKeys = read(left, columns.stream().map(Pair::left).toList());
        Keys rightKeys = read(right, columns.stream().map(Pair::right).toList());
        if (!isReliable(leftKeys, left) || !isReliable(rightKeys, right)) {
            return Optional.empty();
        }
        int common = 0;
        boolean repeatedInBoth = false;
        for (Map.Entry<List<String>, Integer> entry : leftKeys.times().entrySet()) {
            int inRight = rightKeys.times().getOrDefault(entry.getKey(), 0);
            common += inRight > 0 ? 1 : 0;
            repeatedInBoth |= entry.getValue() > 1 && inRight > 1;
        }
        if (common == 0 || common * 2 < Math.min(leftKeys.times().size(), rightKeys.times().size())) {
            return Optional.empty();
        }
        return Optional.of(new Key(columns, common, leftKeys.repeated(), rightKeys.repeated(), repeatedInBoth));
    }

    private Keys read(SideData side, List<Integer> columns) {
        Map<List<String>, Integer> times = new HashMap<>();
        int incomplete = 0;
        for (int record = 0; record < side.layout.records().size(); record++) {
            List<String> key = side.keyOf(record, columns);
            if (key.contains("")) {
                incomplete++;
            } else {
                times.merge(key, 1, Integer::sum);
            }
        }
        return new Keys(times, incomplete);
    }

    /** Some repeated or empty keys are accepted: they can be the error that the comparison must find. */
    private boolean isReliable(Keys keys, SideData side) {
        int allowed = tolerated(side.layout.records().size());
        return keys.repeated() <= allowed && keys.incomplete() <= allowed;
    }

    private static int tolerated(int count) {
        return Math.max(1, count * 5 / 100);
    }

    /** Among the ones with almost the same matches, the least repeated, then without dates and then the first columns. */
    private Optional<Key> best(List<Key> keys) {
        int most = keys.stream().mapToInt(Key::common).max().orElse(0);
        return keys.stream()
                .filter(key -> key.common() >= most - tolerated(most))
                .min(Comparator.comparingInt(Key::repeated).thenComparingLong(
                        key -> key.columns().stream().filter(pair -> left.isDate(pair.left())).count()));
    }
}
