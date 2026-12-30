package com.comparador.compare;

import com.comparador.data.ValueFormat;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** Reads amounts. Always BigDecimal: double cannot represent values such as 0.01 exactly. */
public final class Amounts {

    /** Digits with an optional decimal point. Commas and scientific notation are rejected, not guessed. */
    private static final Pattern FORMAT = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)");

    /**
     * Groups of exactly three digits. It cannot start with 0: "0,123" is more likely a decimal comma.
     */
    private static final Pattern WITH_THOUSANDS = Pattern.compile("[+-]?[1-9]\\d{0,2}(,\\d{3})+(\\.\\d*)?");

    private Amounts() {
    }

    /** Empty result if the text is not a valid amount. */
    public static Optional<BigDecimal> parse(String text) {
        return FORMAT.matcher(text).matches() ? Optional.of(new BigDecimal(text)) : Optional.empty();
    }

    /** Also accepts thousands separators, but only if that side is configured to have them. */
    public static Optional<BigDecimal> parse(String text, ValueFormat format) {
        boolean grouped = format.thousandsSeparator() && WITH_THOUSANDS.matcher(text).matches();
        return parse(grouped ? text.replace(",", "") : text);
    }

    /** A difference exactly equal to the tolerance is accepted. */
    static boolean areEqual(BigDecimal left, BigDecimal right, BigDecimal tolerance) {
        return left.subtract(right).abs().compareTo(tolerance) <= 0;
    }
}
