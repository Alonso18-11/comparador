package com.comparador.excel;

import com.comparador.data.DataTable;
import com.comparador.data.TableSource;
import java.nio.file.Path;

/**
 * Where an Excel table is.
 *
 * @param firstRow row where the table starts, as Excel numbers it; anything above is ignored
 * @param header true if that row has the column names
 */
public record ExcelSource(Path path, int firstRow, boolean header) implements TableSource {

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
        return path.toString();
    }
}
