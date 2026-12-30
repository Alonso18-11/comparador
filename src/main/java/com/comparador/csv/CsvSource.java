package com.comparador.csv;

import com.comparador.data.DataTable;
import com.comparador.data.TableSource;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Where a CSV file is and how to read it. */
public record CsvSource(Path path, char delimiter, Charset encoding, boolean header)
        implements TableSource {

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
