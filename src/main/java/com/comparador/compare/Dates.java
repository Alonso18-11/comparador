package com.comparador.compare;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the dates of one side. The time, if any, is ignored. */
public final class Dates {

    /** Day, month and year in any usual order, all in digits and with a four-digit year. */
    private static final Pattern VALID_FORMAT = Pattern.compile(
            "dd?[/.-]MM?[/.-]yyyy|MM?[/.-]dd?[/.-]yyyy|yyyy[/.-]MM?[/.-]dd?|ddMMyyyy|MMddyyyy|yyyyMMdd");
    /** What databases and Excel cells return. It is always accepted because it is not ambiguous. */
    private static final Pattern ISO = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern WITH_TIME = Pattern.compile(
            "(\\S+)(?:T| +)(?:[01]?\\d|2[0-3]):[0-5]\\d(?::[0-5]\\d(?:\\.\\d+)?)?");

    /** Some reports leave spaces between the parts: 2026 - 03 - 05. */
    private static final Pattern SPACED_SEPARATOR = Pattern.compile("[\\s\u00A0]*([/.-])[\\s\u00A0]*");

    private final DateTimeFormatter formatter;

    public Dates(String format) {
        // Strict: otherwise Java turns 31/02/2026 into 28/02/2026. That mode needs "u" for the year.
        this.formatter = DateTimeFormatter.ofPattern(format.replace('y', 'u'))
                .withResolverStyle(ResolverStyle.STRICT);
    }

    public static boolean isValidFormat(String format) {
        return VALID_FORMAT.matcher(format).matches();
    }

    public static String withoutInnerSpaces(String text) {
        // Almost no text has spaces, and in a large file looking for the separators in all of them is slow.
        boolean spaces = text.chars().anyMatch(c -> c == '\u00A0' || Character.isWhitespace(c));
        return spaces ? SPACED_SEPARATOR.matcher(text).replaceAll("$1") : text;
    }

    /** Empty result if the text is not a date in the expected format, or if that day does not exist. */
    public Optional<LocalDate> parse(String text) {
        String compact = withoutInnerSpaces(text);
        Matcher withTime = WITH_TIME.matcher(compact);
        String date = withTime.matches() ? withTime.group(1) : compact;
        try {
            return Optional.of(ISO.matcher(date).matches()
                    ? LocalDate.parse(date)
                    : LocalDate.parse(date, formatter));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
