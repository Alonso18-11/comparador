package com.comparador.ui;

import com.comparador.ComparatorException;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataTable;
import com.comparador.data.FormattedSource;
import com.comparador.data.TableSource;
import com.comparador.excel.ExcelSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * A file read exactly as a configuration says.
 *
 * @param sheets names of the sheets that were read, if the configuration chose them
 */
record ConfiguredFile(TableSource source, List<String> columns, int records, long firstRow, List<String> sheets) {

    /** @param path file to read instead of the one of the configuration; it can be the same */
    static ConfiguredFile read(TableSource options, Path path) {
        TableSource source = withPath(options, path);
        DataTable table = source.read();
        TableSource file = withoutFormat(source);
        List<String> sheets = file instanceof ExcelSource excel && excel.sheet().isPresent()
                ? List.of(excel.sheet().get())
                : table.sheets().stream().map(DataTable.SheetRecords::name).toList();
        return new ConfiguredFile(source, table.columns(), table.rows().size(),
                file instanceof CsvSource csv ? csv.firstRow() : ((ExcelSource) file).firstRow(), sheets);
    }

    static boolean isFile(TableSource source) {
        TableSource file = withoutFormat(source);
        return file instanceof CsvSource || file instanceof ExcelSource;
    }

    /** Only if it is a file. */
    static Path pathOf(TableSource source) {
        return withoutFormat(source) instanceof CsvSource csv
                ? csv.path() : ((ExcelSource) withoutFormat(source)).path();
    }

    /** The same source, with a path that tells in which folder it is. */
    static TableSource withCompletePath(TableSource source) {
        return withPath(source, pathOf(source).toAbsolutePath());
    }

    private static TableSource withoutFormat(TableSource source) {
        return source instanceof FormattedSource formatted ? formatted.source() : source;
    }

    private static TableSource withPath(TableSource source, Path path) {
        if (source instanceof FormattedSource formatted) {
            return new FormattedSource(withPath(formatted.source(), path), formatted.format());
        }
        if (source instanceof CsvSource csv) {
            // Read as text, its error would talk about the encoding.
            if (path.toString().toLowerCase(Locale.ROOT).matches(".*\\.xlsx?")) {
                throw new ComparatorException("La configuración espera un CSV en este lado, y " + path.getFileName()
                        + " es un Excel. Elige un CSV o quita la configuración.");
            }
            return new CsvSource(path, csv.delimiter(), csv.encoding(), csv.header(), csv.firstRow(),
                    csv.totalLabel(), csv.skipRows());
        }
        ExcelSource excel = (ExcelSource) source;
        return new ExcelSource(path, excel.sheet(), excel.firstRow(), excel.header(), excel.totalLabel(),
                excel.skipRows(), excel.sheets());
    }
}
