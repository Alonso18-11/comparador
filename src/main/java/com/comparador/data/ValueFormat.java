package com.comparador.data;

/**
 * How one side writes its values when they are text.
 *
 * @param thousandsSeparator true if amounts can be written as 1,234.50
 * @param dateFormat order and separator of its dates
 */
public record ValueFormat(boolean thousandsSeparator, String dateFormat) {

    public static final String DEFAULT_DATE_FORMAT = "dd/MM/yyyy";
    public static final ValueFormat DEFAULT = new ValueFormat(false);

    public ValueFormat(boolean thousandsSeparator) {
        this(thousandsSeparator, DEFAULT_DATE_FORMAT);
    }
}
