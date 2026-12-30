package com.comparador.compare;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Finds keys that are different only because one side lost the leading zeros, as Excel does with numbers. */
class LostZeroFinder {

    /** No real key is like this one, because a key has at least one column. */
    private static final RecordKey SEVERAL = new RecordKey(List.of());

    /**
     * @param onlyInLeft keys missing from the right file
     * @param onlyInRight keys missing from the left file
     */
    List<KeyPair> find(KeyIndex left, KeyIndex right, List<RecordKey> onlyInLeft, List<RecordKey> onlyInRight) {
        if (onlyInLeft.isEmpty() || onlyInRight.isEmpty()) {
            return List.of();
        }
        Map<RecordKey, RecordKey> leftKeys = keysWithoutZeros(left);
        Map<RecordKey, RecordKey> rightKeys = keysWithoutZeros(right);
        List<KeyPair> pairs = new ArrayList<>();
        for (RecordKey key : onlyInLeft) {
            RecordKey withoutZeros = withoutZeros(key);
            RecordKey match = rightKeys.get(withoutZeros);
            // A duplicated key is not among the unique rows, so it is never paired.
            if (leftKeys.get(withoutZeros).equals(key) && match != null && right.uniqueRows().containsKey(match)) {
                pairs.add(new KeyPair(key, match));
            }
        }
        return List.copyOf(pairs);
    }

    /** Every key counts, also the duplicated and the matched ones: with two candidates, any choice is a guess. */
    private Map<RecordKey, RecordKey> keysWithoutZeros(KeyIndex index) {
        Map<RecordKey, RecordKey> keys = new HashMap<>();
        Stream.concat(index.uniqueRows().keySet().stream(), index.duplicateRowNumbers().keySet().stream())
                .forEach(key -> keys.merge(withoutZeros(key), key, (one, other) -> SEVERAL));
        return keys;
    }

    private RecordKey withoutZeros(RecordKey key) {
        return new RecordKey(key.values().stream().map(this::withoutZeros).toList());
    }

    /** Only for numbers: "A012" and "A12" are different codes. "000" becomes "0". */
    private String withoutZeros(String value) {
        if (!value.startsWith("0") || !value.chars().allMatch(character -> character >= '0' && character <= '9')) {
            return value;
        }
        int start = 0;
        while (start < value.length() - 1 && value.charAt(start) == '0') {
            start++;
        }
        return value.substring(start);
    }
}
