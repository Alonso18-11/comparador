package com.comparador.draft;

import com.comparador.compare.ColumnRule;
import com.comparador.draft.Proposal.Pair;
import com.comparador.draft.Proposal.Suggestion;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Looks for columns that could be the same one with other values, such as PAGADO and PAG. It is never sure, so a
 * person has to accept them.
 */
class SuggestionFinder {

    private static final int MIN_VALUES = 2;
    private static final int MAX_VALUES = 20;
    private static final int MIN_NAME = 3;

    /** Positions of the same record in each side. */
    record Common(int left, int right) {
    }

    /** @param values value of the right side for each one of the left; empty if they do not correspond */
    private record Candidate(Pair pair, boolean similarName, Map<String, String> values) {
    }

    private final SideData left;
    private final SideData right;
    private final List<Common> records;
    private final Function<Pair, ColumnRule.Type> typeOf;

    /** @param records some of the records found in both sides */
    SuggestionFinder(
            SideData left, SideData right, List<Common> records, Function<Pair, ColumnRule.Type> typeOf) {
        this.left = left;
        this.right = right;
        this.records = records;
        this.typeOf = typeOf;
    }

    /** Each column is suggested once at most, first with the ones that also have a similar name. */
    List<Suggestion> find(List<Integer> freeLeft, List<Integer> freeRight) {
        List<Integer> fewLeft = freeLeft.stream()
                .filter(column -> hasFewValues(records.stream().map(r -> left.value(r.left(), column)).toList())).toList();
        List<Integer> fewRight = freeRight.stream()
                .filter(column -> hasFewValues(records.stream().map(r -> right.value(r.right(), column)).toList())).toList();
        List<Candidate> candidates = new ArrayList<>();
        for (int l : freeLeft) {
            for (int r : freeRight) {
                Pair pair = new Pair(l, r);
                boolean similarName = haveSimilarNames(left.simpleName(l), right.simpleName(r));
                Map<String, String> values = fewLeft.contains(l) && fewRight.contains(r)
                        && typeOf.apply(pair) == ColumnRule.Type.TEXT ? correspondence(pair) : Map.of();
                // If no value is repeated, any two columns correspond by chance.
                if (similarName || !values.isEmpty() && records.size() >= values.size() * 2) {
                    candidates.add(new Candidate(pair, similarName, values));
                }
            }
        }
        candidates.sort(Comparator.comparing((Candidate candidate) -> !candidate.similarName())
                .thenComparing(candidate -> candidate.values().isEmpty()));

        List<Suggestion> suggestions = new ArrayList<>();
        Set<Integer> usedLeft = new HashSet<>();
        Set<Integer> usedRight = new HashSet<>();
        for (Candidate candidate : candidates) {
            Pair pair = candidate.pair();
            if (!usedLeft.contains(pair.left()) && !usedRight.contains(pair.right())) {
                usedLeft.add(pair.left());
                usedRight.add(pair.right());
                suggestions.add(new Suggestion(pair, typeOf.apply(pair), equivalents(candidate.values())));
            }
        }
        suggestions.sort(Comparator.comparingInt(suggestion -> suggestion.columns().left()));
        return suggestions;
    }

    private boolean haveSimilarNames(String one, String other) {
        return Math.min(one.length(), other.length()) >= MIN_NAME && (one.startsWith(other) || other.startsWith(one));
    }

    private boolean hasFewValues(List<String> values) {
        Set<String> distinct = new HashSet<>();
        for (String value : values) {
            if (!value.isEmpty() && distinct.add(value) && distinct.size() > MAX_VALUES) {
                return false;
            }
        }
        return distinct.size() >= MIN_VALUES;
    }

    /** Empty unless each value has its own one in the other side in at least 95 % of the records. */
    private Map<String, String> correspondence(Pair pair) {
        Map<String, Map<String, Integer>> fromLeft = new TreeMap<>();
        Map<String, Map<String, Integer>> fromRight = new HashMap<>();
        int total = 0;
        for (Common common : records) {
            String one = left.value(common.left(), pair.left());
            String other = right.value(common.right(), pair.right());
            if (one.isEmpty() && other.isEmpty()) {
                continue;
            }
            total++;
            if (!one.isEmpty() && !other.isEmpty()) {
                fromLeft.computeIfAbsent(one, key -> new HashMap<>()).merge(other, 1, Integer::sum);
                fromRight.computeIfAbsent(other, key -> new HashMap<>()).merge(one, 1, Integer::sum);
            }
        }
        Map<String, String> values = new TreeMap<>();
        int consistent = 0;
        for (Map.Entry<String, Map<String, Integer>> entry : fromLeft.entrySet()) {
            String other = mostCommon(entry.getValue());
            if (mostCommon(fromRight.get(other)).equals(entry.getKey())) {
                values.put(entry.getKey(), other);
                consistent += entry.getValue().get(other);
            }
        }
        return values.size() >= MIN_VALUES && consistent * 100L >= total * 95L ? values : Map.of();
    }

    private String mostCommon(Map<String, Integer> times) {
        return times.entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .orElseThrow().getKey();
    }

    /** Without the ones that are already equal. */
    private Map<String, String> equivalents(Map<String, String> values) {
        Map<String, String> different = new TreeMap<>(values);
        different.entrySet().removeIf(entry -> entry.getKey().equals(entry.getValue()));
        // If A is B in the other side and B is A, joining them would accept A and B as equal everywhere.
        boolean crossed = different.entrySet().stream().anyMatch(entry ->
                values.containsKey(entry.getValue()) || values.containsValue(entry.getKey()));
        return crossed ? Map.of() : different;
    }
}
