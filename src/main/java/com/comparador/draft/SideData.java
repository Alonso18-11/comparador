package com.comparador.draft;

import com.comparador.compare.Amounts;
import com.comparador.compare.Dates;
import com.comparador.data.DataRow;
import com.comparador.data.ValueFormat;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Values of one side, by column. */
class SideData {

    /** Only of numbers, and "000" keeps one. */
    private static final Pattern LEADING_ZEROS = Pattern.compile("^0+(?=[0-9]+$)");

    private static final ValueFormat GROUPED = new ValueFormat(true);

    final FileLayout layout;
    final FormatDetector.Formats formats;
    /** Values of each column, without the empty ones. */
    final List<List<String>> filled;

    private final ValueFormat format;
    private final Dates dates;
    /** Each text is read only once: a large file repeats the same dates many times. */
    private final Map<String, Optional<LocalDate>> readDates = new HashMap<>();
    private final Map<Integer, Boolean> dateColumns = new HashMap<>();
    private final Map<Integer, List<String>> keyValues = new HashMap<>();

    SideData(FileLayout layout) {
        this(layout, filledValues(layout));
    }

    private SideData(FileLayout layout, List<List<String>> filled) {
        this(layout, filled, new FormatDetector().detect(filled));
    }

    private SideData(FileLayout layout, List<List<String>> filled, FormatDetector.Formats formats) {
        this.layout = layout;
        this.filled = filled;
        this.formats = formats;
        this.format = formats.toValueFormat();
        this.dates = new Dates(format.dateFormat());
    }

    /** The same side, reading month/day instead of day/month. */
    SideData withSwappedDates() {
        return new SideData(layout, filled, formats.withSwappedDates());
    }

    /** The same side, once the other one has confirmed the order of its dates. */
    SideData decided() {
        return new SideData(layout, filled, formats.decided());
    }

    private static List<List<String>> filledValues(FileLayout layout) {
        List<List<String>> filled = new ArrayList<>();
        for (int column = 0; column < layout.columns().size(); column++) {
            List<String> values = new ArrayList<>();
            for (DataRow row : layout.records()) {
                String value = value(row, column);
                if (!value.isEmpty()) {
                    values.add(value);
                }
            }
            filled.add(values);
        }
        return filled;
    }

    int columnCount() {
        return layout.columns().size();
    }

    /** Empty cells at the end of a row may be missing. */
    private static String value(DataRow row, int column) {
        return column < row.values().size() ? row.values().get(column) : "";
    }

    boolean isUsable(int column) {
        return layout.isUsable(column);
    }

    /** Without accents, spaces, signs or upper case, so "Fecha Vto." and "FECHA_VTO" are the same name. */
    String simpleName(int column) {
        return !layout.header() ? "" : Normalizer.normalize(layout.columns().get(column), Normalizer.Form.NFD)
                .replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT);
    }

    /** Without the empty ones, and written as in {@link #keyValues}. */
    Set<String> distinctKeyValues(int column) {
        Set<String> values = new HashSet<>(keyValues(column));
        values.remove("");
        return values;
    }

    /**
     * Value of each record to look for the key: the same date is the same text, and an identifier does not have
     * its leading zeros, because one of the sides can have lost them.
     */
    List<String> keyValues(int column) {
        return keyValues.computeIfAbsent(column, c -> layout.records().stream().map(row -> {
            String value = value(row, c);
            if (isDate(c) && isDate(value)) {
                return toIso(value);
            }
            return value.startsWith("0") ? LEADING_ZEROS.matcher(value).replaceFirst("") : value;
        }).toList());
    }

    /** Position of each record whose key is only once, by its key. */
    Map<List<String>, Integer> uniqueRecords(List<Integer> columns) {
        Map<List<String>, Integer> records = new HashMap<>();
        Set<List<String>> repeated = new HashSet<>();
        for (int i = 0; i < layout.records().size(); i++) {
            List<String> key = keyOf(i, columns);
            if (records.put(key, i) != null) {
                repeated.add(key);
            }
        }
        records.keySet().removeAll(repeated);
        return records;
    }

    List<String> keyOf(int record, List<Integer> columns) {
        return columns.stream().map(column -> keyValues(column).get(record)).toList();
    }

    String value(int record, int column) {
        return value(layout.records().get(record), column);
    }

    boolean isAmount(int column) {
        return FormatDetector.mostly(filled.get(column), value -> FormatDetector.isAmount(value, format));
    }

    /** Enough to suspect that the column has amounts, although it was proposed as text. */
    boolean halfAreAmounts(int column) {
        List<String> values = filled.get(column);
        long amounts = values.stream().filter(value -> FormatDetector.isAmount(value, GROUPED)).count();
        return amounts > 0 && amounts * 2 >= values.size();
    }

    boolean hasAmountsWithDecimals(int column) {
        return filled.get(column).stream()
                .anyMatch(value -> value.contains(".") && FormatDetector.isAmount(value, GROUPED));
    }

    /**
     * Values of a column of amounts that are not amounts, without the empty ones.
     *
     * @param proposedAsText true if the column was proposed as text, so a number with leading zeros is a code; as
     *     an amount, the comparison would read it
     */
    Proposal.OddValues notAmounts(int column, boolean proposedAsText) {
        List<Integer> odd = new ArrayList<>();
        boolean needsThousands = false;
        for (int i = 0; i < layout.records().size(); i++) {
            String value = value(i, column);
            if (value.isEmpty()) {
                continue;
            }
            boolean amount = proposedAsText
                    ? FormatDetector.isAmount(value, GROUPED) : Amounts.parse(value, format).isPresent();
            if (!amount) {
                odd.add(i);
            } else if (Amounts.parse(value, format).isEmpty()) {
                needsThousands = true;
            }
        }
        return new Proposal.OddValues(odd, needsThousands);
    }

    /** Only integers could be a code or a quantity, so they do not say that the column has amounts. */
    boolean hasDecimals(int column) {
        return filled.get(column).stream().anyMatch(value -> value.contains(".") || value.contains(","));
    }

    boolean isDate(int column) {
        return dateColumns.computeIfAbsent(column, c -> FormatDetector.mostly(filled.get(c), this::isDate));
    }

    private boolean isDate(String value) {
        return readDate(value).isPresent();
    }

    /** True for 1, 2, 3...: it matches in both sides even if the records are different. */
    boolean onlyNumbersRows(int column) {
        List<String> values = filled.get(column);
        if (values.size() < 2 || values.size() != layout.records().size() || !values.get(0).matches("\\d{1,9}")) {
            return false;
        }
        int first = Integer.parseInt(values.get(0));
        for (int i = 0; i < values.size(); i++) {
            if (!values.get(i).equals(String.valueOf(first + i))) {
                return false;
            }
        }
        return true;
    }

    /** The same amount or date gives the same text, whatever its format in each side. */
    String comparable(int record, int column) {
        String value = value(record, column);
        if (FormatDetector.isAmount(value, format)) {
            return Amounts.parse(value, format).orElseThrow().stripTrailingZeros().toPlainString();
        }
        return isDate(value) ? toIso(value) : value;
    }

    private String toIso(String date) {
        return readDate(date).orElseThrow().toString();
    }

    private Optional<LocalDate> readDate(String value) {
        if (!FormatDetector.looksLikeDate(value)) {
            return Optional.empty();
        }
        return readDates.computeIfAbsent(value, dates::parse);
    }
}
