package com.comparador.draft;

import com.comparador.draft.Proposal.Pair;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/** Decides between day/month and month/day with the dates that the same records have in the other side. */
class DateOrderResolver {

    /** Both sides, once the order of their dates is as clear as possible. */
    record Sides(SideData left, SideData right) {
    }

    Sides resolve(SideData left, SideData right) {
        if (!left.formats.ambiguousDates() && !right.formats.ambiguousDates()) {
            return new Sides(left, right);
        }
        Sides best = null;
        int most = 0;
        boolean tie = false;
        for (SideData one : options(left)) {
            for (SideData other : options(right)) {
                int matches = countMatches(one, other);
                tie = matches == most || matches < most && tie;
                if (matches > most) {
                    best = new Sides(one, other);
                    most = matches;
                }
            }
        }
        // With a tie any choice would be a guess: day/month stays, with its warning.
        return best == null || tie ? new Sides(left, right) : new Sides(best.left().decided(), best.right().decided());
    }

    private List<SideData> options(SideData side) {
        return side.formats.ambiguousDates() ? List.of(side, side.withSwappedDates()) : List.of(side);
    }

    /** Dates that are the same in both sides, in the records with the same key and in the key itself. */
    private int countMatches(SideData left, SideData right) {
        Optional<KeyFinder.Key> key = new KeyFinder(left, right).find();
        if (key.isEmpty()) {
            return 0;
        }
        List<Pair> columns = key.get().columns();
        int inKey = (int) columns.stream().filter(pair -> areDates(left, right, pair)).count();
        Map<List<String>, Integer> leftRecords = left.uniqueRecords(columns.stream().map(Pair::left).toList());
        Map<List<String>, Integer> rightRecords = right.uniqueRecords(columns.stream().map(Pair::right).toList());
        List<int[]> common = new ArrayList<>();
        leftRecords.forEach((values, record) -> {
            if (rightRecords.containsKey(values)) {
                common.add(new int[] {record, rightRecords.get(values)});
            }
        });

        int matches = inKey * key.get().common();
        for (int l : dates(left, columns.stream().map(Pair::left).toList())) {
            int best = 0;
            for (int r : dates(right, columns.stream().map(Pair::right).toList())) {
                int equal = (int) common.stream().filter(records -> {
                    String value = left.comparable(records[0], l);
                    return !value.isEmpty() && value.equals(right.comparable(records[1], r));
                }).count();
                best = Math.max(best, equal);
            }
            matches += best;
        }
        return matches;
    }

    private boolean areDates(SideData left, SideData right, Pair pair) {
        return left.isDate(pair.left()) && right.isDate(pair.right());
    }

    private List<Integer> dates(SideData side, List<Integer> key) {
        return IntStream.range(0, side.columnCount())
                .filter(column -> !key.contains(column) && side.isDate(column)).boxed().toList();
    }
}
