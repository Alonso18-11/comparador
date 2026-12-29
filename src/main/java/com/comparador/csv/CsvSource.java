package com.comparador.csv;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Where a CSV file is and how to read it. */
public record CsvSource(Path path, char delimiter, Charset encoding, boolean header) {

    /** Uses the defaults: comma, UTF-8, with header. */
    public static CsvSource withDefaults(Path path) {
        return new CsvSource(path, ',', StandardCharsets.UTF_8, true);
    }
}
