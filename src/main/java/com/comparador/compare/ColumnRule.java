package com.comparador.compare;

import java.math.BigDecimal;
import java.util.List;

/**
 * Which column of the left file is compared with which column of the right file, and how.
 *
 * @param tolerance largest accepted difference; only used for amounts
 * @param equivalents groups of values that mean the same; only used for texts
 */
public record ColumnRule(String left, String right, Type type, BigDecimal tolerance, List<List<String>> equivalents) {

    public static final BigDecimal DEFAULT_TOLERANCE = new BigDecimal("0.01");

    public enum Type { TEXT, AMOUNT, DATE }

    public ColumnRule {
        equivalents = equivalents.stream().map(List::copyOf).toList();
    }

    public static ColumnRule text(String left, String right) {
        return text(left, right, List.of());
    }

    public static ColumnRule text(String left, String right, List<List<String>> equivalents) {
        return new ColumnRule(left, right, Type.TEXT, BigDecimal.ZERO, equivalents);
    }

    public static ColumnRule date(String left, String right) {
        return new ColumnRule(left, right, Type.DATE, BigDecimal.ZERO, List.of());
    }

    public static ColumnRule amount(String left, String right, BigDecimal tolerance) {
        return new ColumnRule(left, right, Type.AMOUNT, tolerance, List.of());
    }

    /** True if the values are written in a different way but belong to the same group. */
    boolean areEquivalent(String leftValue, String rightValue) {
        return !leftValue.equals(rightValue)
                && equivalents.stream().anyMatch(group -> group.contains(leftValue) && group.contains(rightValue));
    }
}
