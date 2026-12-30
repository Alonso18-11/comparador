package com.comparador.draft;

import com.comparador.compare.Amounts;
import com.comparador.compare.Dates;
import com.comparador.data.DataRow;
import com.comparador.data.ValueFormat;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Values of one side, by column. */
class SideData {

    final FileLayout layout;
    final FormatDetector.Formats formats;
    final List<List<String>> filled = new ArrayList<>();

    private final ValueFormat format;
    private final Dates dates;

    SideData(FileLayout layout) {
        this.layout = layout;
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
        this.formats = new FormatDetector().detect(filled);
        this.format = formats.toValueFormat();
        this.dates = new Dates(format.dateFormat());
    }

    int columnCount() {
        return layout.columns().size();
    }

    /** Empty cells at the end of a row may be missing. */
    String value(DataRow row, int column) {
        return column < row.values().size() ? row.values().get(column) : "";
    }

    /** A column without a name, or with a repeated one, cannot be used in a configuration. */
    boolean isUsable(int column) {
        String name = layout.columns().get(column);
        return !name.isEmpty() && layout.columns().indexOf(name) == layout.columns().lastIndexOf(name);
    }

    /** Without accents, spaces, signs or upper case, so "Fecha Vto." and "FECHA_VTO" are the same name. */
    String simpleName(int column) {
        return !layout.header() ? "" : Normalizer.normalize(layout.columns().get(column), Normalizer.Form.NFD)
                .replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT);
    }

    Set<String> distinct(int column) {
        return new HashSet<>(filled.get(column));
    }

    boolean isAmount(int column) {
        return FormatDetector.mostly(filled.get(column), value -> FormatDetector.isAmount(value, format));
    }

    /** Only integers could be a code or a quantity, so they do not say that the column has amounts. */
    boolean hasDecimals(int column) {
        return filled.get(column).stream().anyMatch(value -> value.contains(".") || value.contains(","));
    }

    boolean isDate(int column) {
        return FormatDetector.mostly(filled.get(column), this::isDate);
    }

    private boolean isDate(String value) {
        return FormatDetector.looksLikeDate(value) && dates.parse(value).isPresent();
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
    String comparable(DataRow row, int column) {
        String value = value(row, column);
        if (FormatDetector.isAmount(value, format)) {
            return Amounts.parse(value, format).orElseThrow().stripTrailingZeros().toPlainString();
        }
        return isDate(value) ? dates.parse(value).orElseThrow().toString() : value;
    }
}
