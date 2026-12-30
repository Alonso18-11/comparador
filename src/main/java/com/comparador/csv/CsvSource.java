package com.comparador.csv;

import com.comparador.data.DataTable;
import com.comparador.data.TableSource;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Where a CSV file is and how to read it.
 *
 * @param header true if the first row of the table has the column names
 * @param firstRow row where the table starts; anything above is ignored
 * @param totalLabel text at the start of the totals row, which is not a record and must be the last one
 * @param skipRows texts at the start of other rows that are not records, wherever they are
 */
public record CsvSource(
        Path path, char delimiter, Charset encoding, boolean header, int firstRow, Optional<String> totalLabel,
        List<String> skipRows) implements TableSource {

    public CsvSource {
        skipRows = List.copyOf(skipRows);
    }

    /** For a file that only has the table. */
    public CsvSource(Path path, char delimiter, Charset encoding, boolean header) {
        this(path, delimiter, encoding, header, 1, Optional.empty(), List.of());
    }

    /** Uses the defaults: comma, UTF-8, with header. */
    public static CsvSource withDefaults(Path path) {
        return new CsvSource(path, ',', StandardCharsets.UTF_8, true);
    }

    @Override
    public DataTable read() {
        return new CsvReader().read(this);
    }

    @Override
    public String label() {
        return path.toString();
    }
}
