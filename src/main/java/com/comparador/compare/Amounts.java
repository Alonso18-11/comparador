package com.comparador.compare;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** Reads amounts. Always BigDecimal: double cannot represent values such as 0.01 exactly. */
public final class Amounts {

    /** Digits with an optional decimal point. Commas and scientific notation are rejected, not guessed. */
    private static final Pattern FORMAT = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)");

    private Amounts() {
    }

    /** Empty result if the text is not a valid amount. */
    public static Optional<BigDecimal> parse(String text) {
        return FORMAT.matcher(text).matches() ? Optional.of(new BigDecimal(text)) : Optional.empty();
    }

    /** A difference exactly equal to the tolerance is accepted. */
    static boolean areEqual(BigDecimal left, BigDecimal right, BigDecimal tolerance) {
        return left.subtract(right).abs().compareTo(tolerance) <= 0;
    }
}
