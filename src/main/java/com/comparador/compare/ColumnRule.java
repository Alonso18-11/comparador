package com.comparador.compare;

import java.math.BigDecimal;

/**
 * Which column of the left file is compared with which column of the right file, and how.
 *
 * @param tolerance largest accepted difference; only used for amounts
 */
public record ColumnRule(String left, String right, Type type, BigDecimal tolerance) {

    public static final BigDecimal DEFAULT_TOLERANCE = new BigDecimal("0.01");

    public enum Type { TEXT, AMOUNT, DATE }

    public static ColumnRule text(String left, String right) {
        return new ColumnRule(left, right, Type.TEXT, BigDecimal.ZERO);
    }

    public static ColumnRule date(String left, String right) {
        return new ColumnRule(left, right, Type.DATE, BigDecimal.ZERO);
    }

    public static ColumnRule amount(String left, String right, BigDecimal tolerance) {
        return new ColumnRule(left, right, Type.AMOUNT, tolerance);
    }
}
