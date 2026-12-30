package com.comparador.csv;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.data.RecordFilter;
import com.comparador.data.ValueFormat;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/** Reads a CSV file into memory, keeping every value as trimmed text. */
public class CsvReader {

    private static final String BYTE_ORDER_MARK = "\uFEFF";
    /** Byte 0x1A, written by AS/400 exports after the last line. */
    private static final String END_OF_FILE_MARK = "\032";

    public DataTable read(CsvSource source) {
        List<DataRow> rows = readRows(source);
        if (rows.isEmpty()) {
            throw new ComparatorException("El archivo está vacío: " + source.path());
        }

        rows.removeIf(row -> row.number() < source.firstRow());
        if (rows.isEmpty() || rows.get(0).isEmpty()) {
            throw new ComparatorException("La fila " + source.firstRow() + " del archivo " + source.path()
                    + ", donde debe empezar la tabla, está vacía.");
        }

        DataRow first = rows.get(0);
        if (source.header()) {
            rows.remove(0);
        }
        int skippedRows = removeRowsThatAreNotRecords(rows, source);
        List<String> columns = source.header()
                ? first.values()
                : positions((rows.isEmpty() ? first : rows.get(0)).values().size());
        boolean unnamedLastColumn = source.header() && columns.size() > 1
                && columns.get(columns.size() - 1).isEmpty();
        if (unnamedLastColumn) {
            columns = columns.subList(0, columns.size() - 1);
        }
        return new DataTable("el archivo " + source.path(), columns,
                alignToColumns(rows, columns.size(), unnamedLastColumn, source.path()), ValueFormat.DEFAULT,
                source.skipRows().isEmpty() ? OptionalInt.empty() : OptionalInt.of(skippedRows));
    }

    /** Done before checking the number of values: titles, notes and totals can have any. */
    private int removeRowsThatAreNotRecords(List<DataRow> rows, CsvSource source) {
        RecordFilter filter = new RecordFilter(source.path(), source.skipRows(), source.totalLabel());
        List<DataRow> withData = rows.stream().filter(row -> !row.isEmpty()).toList();
        Set<Long> skipped = filter.findSkipped(source.firstRow(), withData);
        List<DataRow> records = filter.withoutTotals(
                withData.stream().filter(row -> !skipped.contains(row.number())).toList());

        long lastRecord = records.isEmpty() ? 0 : records.get(records.size() - 1).number();
        rows.removeIf(row -> row.number() > lastRecord || skipped.contains(row.number()));
        return skipped.size();
    }

    /** Every row as it is in the file, with titles, notes and totals, up to the last one with data. */
    public List<DataRow> readRows(CsvSource source) {
        requireFile(source.path());

        List<DataRow> rows = parse(source);
        removeTrailingEmptyRows(rows);
        removeEndOfFileMark(rows);
        return rows;
    }

    private void requireFile(Path path) {
        if (Files.notExists(path)) {
            throw new ComparatorException("No se encontró el archivo: " + path);
        }
        if (!Files.isRegularFile(path)) {
            throw new ComparatorException("La ruta no es un archivo: " + path);
        }
    }

    private List<DataRow> parse(CsvSource source) {
        // Empty lines are kept so that row numbers match what the user sees in the file.
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(source.delimiter())
                .setIgnoreEmptyLines(false)
                .setIgnoreSurroundingSpaces(true)
                .get();

        List<DataRow> rows = new ArrayList<>();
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

    private DataRow toRow(CSVRecord record) {
        List<String> values = new ArrayList<>();
        for (String value : record) {
            // Excel adds this invisible mark at the start of UTF-8 files; it would corrupt the first column.
            boolean startsFile = record.getRecordNumber() == 1 && values.isEmpty();
            String clean = startsFile && value.startsWith(BYTE_ORDER_MARK) ? value.substring(1) : value;
            values.add(clean.strip());
        }
        return new DataRow(record.getRecordNumber(), values);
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

    private void removeTrailingEmptyRows(List<DataRow> rows) {
        while (!rows.isEmpty() && rows.get(rows.size() - 1).isEmpty()) {
            rows.remove(rows.size() - 1);
        }
    }

    /** Only the end of the last value is checked: anywhere else the mark is unexpected data. */
    private void removeEndOfFileMark(List<DataRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        DataRow lastRow = rows.remove(rows.size() - 1);
        List<String> values = new ArrayList<>(lastRow.values());
        String lastValue = values.remove(values.size() - 1);
        while (lastValue.endsWith(END_OF_FILE_MARK)) {
            lastValue = lastValue.substring(0, lastValue.length() - 1).strip();
        }
        values.add(lastValue);
        rows.add(new DataRow(lastRow.number(), values));
        removeTrailingEmptyRows(rows);
    }

    private List<String> positions(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(String::valueOf).toList();
    }

    /**
     * A row with missing or extra values could shift columns and hide a difference, so it is an error.
     * If the header ends with an unnamed column, that column is dropped, but only while it has no data.
     */
    private List<DataRow> alignToColumns(
            List<DataRow> rows, int columnCount, boolean unnamedLastColumn, Path path) {
        int expectedValues = unnamedLastColumn ? valuesPerRow(rows, columnCount) : columnCount;
        List<DataRow> aligned = new ArrayList<>();
        for (DataRow row : rows) {
            if (row.isEmpty()) {
                aligned.add(new DataRow(row.number(), Collections.nCopies(columnCount, "")));
            } else if (unnamedLastColumn && row.values().size() == columnCount + 1
                    && !row.values().get(columnCount).isEmpty()) {
                throw new ComparatorException("La fila " + row.number() + " del archivo " + path
                        + " tiene un dato en la columna final, que no tiene nombre en la cabecera."
                        + " Revisa si las columnas están corridas.");
            } else if (row.values().size() == expectedValues) {
                aligned.add(new DataRow(row.number(), row.values().subList(0, columnCount)));
            } else {
                throw new ComparatorException("La fila " + row.number() + " del archivo " + path
                        + " no tiene la cantidad de valores esperada (esperados: " + expectedValues
                        + ", encontrados: " + row.values().size() + "). Revisa el separador y las comillas.");
            }
        }
        return aligned;
    }

    /**
     * Rows may or may not include the unnamed column of the header, but all must do the same. Otherwise a
     * row that lost a value would look like one without that column.
     */
    private int valuesPerRow(List<DataRow> rows, int columnCount) {
        boolean included = rows.stream()
                .filter(row -> !row.isEmpty())
                .findFirst()
                .filter(row -> row.values().size() == columnCount + 1)
                .isPresent();
        return included ? columnCount + 1 : columnCount;
    }
}
