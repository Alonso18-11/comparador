package com.comparador.csv;

import com.comparador.ComparatorException;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/** Reads a CSV file into memory, keeping every value as trimmed text. */
public class CsvReader {

    private static final String BYTE_ORDER_MARK = "\uFEFF";

    public CsvTable read(CsvSource source) {
        requireFile(source.path());

        List<CsvRow> rows = readRows(source);
        removeTrailingEmptyRows(rows);
        if (rows.isEmpty()) {
            throw new ComparatorException("El archivo está vacío: " + source.path());
        }

        List<String> columns = source.header()
                ? rows.remove(0).values()
                : positions(rows.get(0).values().size());
        return new CsvTable(source.path(), columns, alignToColumns(rows, columns.size(), source.path()));
    }

    private void requireFile(Path path) {
        if (Files.notExists(path)) {
            throw new ComparatorException("No se encontró el archivo: " + path);
        }
        if (!Files.isRegularFile(path)) {
            throw new ComparatorException("La ruta no es un archivo: " + path);
        }
    }

    private List<CsvRow> readRows(CsvSource source) {
        // Empty lines are kept so that row numbers match what the user sees in the file.
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(source.delimiter())
                .setIgnoreEmptyLines(false)
                .setIgnoreSurroundingSpaces(true)
                .get();

        List<CsvRow> rows = new ArrayList<>();
        // This reader fails on bytes that do not match the encoding instead of replacing them silently.
        try (Reader reader = Files.newBufferedReader(source.path(), source.encoding());
                CSVParser parser = CSVParser.parse(reader, format)) {
            for (CSVRecord record : parser) {
                rows.add(toRow(record));
            }
            return rows;
        } catch (IOException | UncheckedIOException e) {
            throw readError(source, rows.size() + 1, e);
        }
    }

    private CsvRow toRow(CSVRecord record) {
        List<String> values = new ArrayList<>();
        for (String value : record) {
            // Excel adds this invisible mark at the start of UTF-8 files; it would corrupt the first column.
            boolean startsFile = record.getRecordNumber() == 1 && values.isEmpty();
            String clean = startsFile && value.startsWith(BYTE_ORDER_MARK) ? value.substring(1) : value;
            values.add(clean.strip());
        }
        return new CsvRow(record.getRecordNumber(), values);
    }

    private ComparatorException readError(CsvSource source, int rowNumber, Exception e) {
        Throwable cause = e instanceof UncheckedIOException ? e.getCause() : e;
        if (cause instanceof CharacterCodingException) {
            return new ComparatorException("El archivo " + source.path() + " no está en la codificación "
                    + source.encoding() + ". Revisa 'encoding' en la configuración.", e);
        }
        return new ComparatorException("No se pudo leer el archivo " + source.path() + ", cerca de la fila "
                + rowNumber + ". Revisa que las comillas estén bien cerradas y que tengas permiso de lectura.", e);
    }

    private void removeTrailingEmptyRows(List<CsvRow> rows) {
        while (!rows.isEmpty() && rows.get(rows.size() - 1).isEmpty()) {
            rows.remove(rows.size() - 1);
        }
    }

    private List<String> positions(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(String::valueOf).toList();
    }

    /** A row with missing or extra values could shift columns and hide a difference, so it is an error. */
    private List<CsvRow> alignToColumns(List<CsvRow> rows, int columnCount, Path path) {
        List<CsvRow> aligned = new ArrayList<>();
        for (CsvRow row : rows) {
            if (row.isEmpty()) {
                aligned.add(new CsvRow(row.number(), Collections.nCopies(columnCount, "")));
            } else if (row.values().size() == columnCount) {
                aligned.add(row);
            } else {
                throw new ComparatorException("La fila " + row.number() + " del archivo " + path
                        + " no tiene la cantidad de valores esperada (esperados: " + columnCount
                        + ", encontrados: " + row.values().size() + "). Revisa el separador y las comillas.");
            }
        }
        return aligned;
    }
}
