package com.comparador.excel;

import com.comparador.data.DataTable;
import com.comparador.data.TableSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Where an Excel table is.
 *
 * @param sheet name of the sheet; it can be empty only if the file has a single one
 * @param firstRow row where the table starts, as Excel numbers it; anything above is ignored
 * @param header true if that row has the column names
 * @param totalLabel text at the start of the totals row, which is not a record and must be the last one
 * @param skipRows texts at the start of other rows that are not records, wherever they are
 * @param sheets names of the sheets to read as a single table, or only {@link #ALL_SHEETS}; empty to read one
 */
public record ExcelSource(
        Path path, Optional<String> sheet, int firstRow, boolean header, Optional<String> totalLabel,
        List<String> skipRows, List<String> sheets) implements TableSource {

    /** Excel does not allow this character in the name of a sheet. */
    public static final String ALL_SHEETS = "*";

    public ExcelSource {
        skipRows = List.copyOf(skipRows);
        sheets = List.copyOf(sheets);
    }

    public ExcelSource(Path path, Optional<String> sheet, int firstRow, boolean header,
            Optional<String> totalLabel, List<String> skipRows) {
        this(path, sheet, firstRow, header, totalLabel, skipRows, List.of());
    }

    public ExcelSource(
            Path path, Optional<String> sheet, int firstRow, boolean header, Optional<String> totalLabel) {
        this(path, sheet, firstRow, header, totalLabel, List.of());
    }

    /** Reads the only sheet of the file, without a totals row. */
    public ExcelSource(Path path, int firstRow, boolean header) {
        this(path, Optional.empty(), firstRow, header, Optional.empty());
    }

    /** Uses the defaults: the table starts in row 1, with header. */
    public static ExcelSource withDefaults(Path path) {
        return new ExcelSource(path, 1, true);
    }

    @Override
    public DataTable read() {
        return new ExcelReader().read(this);
    }

    @Override
    public String label() {
        if (sheets.contains(ALL_SHEETS)) {
            return path + " (todas las hojas)";
        }
        if (!sheets.isEmpty()) {
            return path + " (hojas " + String.join(", ", sheets) + ")";
        }
        return path + sheet.map(name -> " (hoja " + name + ")").orElse("");
    }
}
