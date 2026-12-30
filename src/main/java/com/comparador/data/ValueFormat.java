package com.comparador.data;

/**
 * How one side writes its values when they are text.
 *
 * @param thousandsSeparator true if amounts can be written as 1,234.50
 */
public record ValueFormat(boolean thousandsSeparator) {

    public static final ValueFormat DEFAULT = new ValueFormat(false);
}
