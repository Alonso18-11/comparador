package com.comparador.draft;

import com.comparador.compare.Amounts;
import com.comparador.compare.Dates;
import com.comparador.data.ValueFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Finds out how the amounts and the dates of one side are written. */
class FormatDetector {

    /** In order of preference: if two read the same dates, day/month goes first. */
    private static final List<String> DATE_FORMATS = List.of("dd/MM/yyyy", "d/M/yyyy", "MM/dd/yyyy", "M/d/yyyy",
            "dd-MM-yyyy", "d-M-yyyy", "MM-dd-yyyy", "M-d-yyyy", "dd.MM.yyyy", "d.M.yyyy", "yyyy/MM/dd", "yyyyMMdd");
    private static final Pattern ISO = Pattern.compile("\\d{4}-\\d{2}-\\d{2}([T ].*)?");
    private static final Pattern DATE_SHAPE = Pattern.compile("\\d{1,4}([/.-])\\d{1,2}\\1\\d{1,4}([T ].*)?");
    /** Only recent years, because many identifiers also have eight digits. */
    private static final Pattern JOINED_DATE = Pattern.compile("(19|20)\\d{6}");
    private static final Pattern LEADING_ZERO = Pattern.compile("[+-]?0\\d.*");

    enum DateOrder {
        /** Only one order can read the dates, or there are none. */
        CLEAR,
        /** The same dates can be read as day/month or as month/day. */
        DOUBTFUL,
        /** Both orders can read them, and the other side told which one is right. */
        DECIDED
    }

    /**
     * @param dateFormat empty if no date needs a format
     * @param dateOrder how sure the order of day and month is
     */
    record Formats(boolean thousandsSeparator, Optional<String> dateFormat, DateOrder dateOrder) {

        boolean ambiguousDates() {
            return dateOrder == DateOrder.DOUBTFUL;
        }

        Formats withSwappedDates() {
            return new Formats(thousandsSeparator, dateFormat.map(FormatDetector::swap), dateOrder);
        }

        Formats decided() {
            return ambiguousDates() ? new Formats(thousandsSeparator, dateFormat, DateOrder.DECIDED) : this;
        }

        ValueFormat toValueFormat() {
            return new ValueFormat(thousandsSeparator, dateFormat.orElse(ValueFormat.DEFAULT_DATE_FORMAT));
        }
    }

    /** @param columns values of each column, without the empty ones */
    Formats detect(List<List<String>> columns) {
        ValueFormat grouped = new ValueFormat(true);
        boolean thousands = columns.stream().anyMatch(values -> mostly(values, value -> isAmount(value, grouped))
                && values.stream().anyMatch(value -> value.contains(",") && isAmount(value, grouped)));

        Map<String, Integer> readings = readDates(columns);
        Optional<String> best = Optional.empty();
        for (Map.Entry<String, Integer> entry : readings.entrySet()) {
            if (best.isEmpty() || entry.getValue() > readings.get(best.get())) {
                best = Optional.of(entry.getKey());
            }
        }
        return new Formats(thousands, best, best.isPresent() && isAmbiguous(best.get(), readings) ? DateOrder.DOUBTFUL : DateOrder.CLEAR);
    }

    /** True if changing the order of day and month reads the same number of dates. */
    private boolean isAmbiguous(String format, Map<String, Integer> readings) {
        return format.startsWith("d") && readings.get(format).equals(readings.get(swap(format)));
    }

    private static String swap(String format) {
        return format.replace('d', '?').replace('M', 'd').replace('?', 'M');
    }

    /** Number of dates that each format reads, only in the columns where it reads almost everything. */
    private Map<String, Integer> readDates(List<List<String>> columns) {
        List<List<String>> dates = new ArrayList<>();
        for (List<String> values : columns) {
            // Dates such as 2026-03-05 are always accepted, so they say nothing about the format.
            List<String> others = values.stream().filter(value -> !isIso(value)).toList();
            if (mostly(others, FormatDetector::looksLikeDate)) {
                dates.add(others);
            }
        }
        Map<String, Integer> readings = new LinkedHashMap<>();
        for (String format : DATE_FORMATS) {
            Dates reader = new Dates(format);
            for (List<String> values : dates) {
                Map<String, Boolean> read = new HashMap<>();
                Predicate<String> isRead = value ->
                        read.computeIfAbsent(value, text -> reader.parse(text).isPresent());
                if (mostly(values, isRead)) {
                    int count = (int) values.stream().filter(isRead).count();
                    readings.merge(format, count, Integer::sum);
                }
            }
        }
        return readings;
    }

    private static boolean isIso(String value) {
        return ISO.matcher(Dates.withoutInnerSpaces(value)).matches();
    }

    static boolean looksLikeDate(String value) {
        return DATE_SHAPE.matcher(Dates.withoutInnerSpaces(value)).matches() || JOINED_DATE.matcher(value).matches();
    }

    /** A number with leading zeros is a code. */
    static boolean isAmount(String value, ValueFormat format) {
        return Amounts.parse(value, format).isPresent() && !LEADING_ZERO.matcher(value).matches();
    }

    /** True for at least 95 % of the values. Stops as soon as there are too many exceptions. */
    static <T> boolean mostly(List<T> values, Predicate<T> condition) {
        int exceptions = 0;
        int allowed = values.size() * 5 / 100;
        for (T value : values) {
            if (!condition.test(value) && ++exceptions > allowed) {
                return false;
            }
        }
        return !values.isEmpty();
    }
}
