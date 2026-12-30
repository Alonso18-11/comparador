package com.comparador.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CsvReaderTest {

    private static final Path RESOURCES = Path.of("src", "test", "resources", "csv");
    private static final List<String> COLUMNS = List.of("No", "DNI", "MONTO", "OBSERVACIONES");

    private static final String AS400_HEADER = "No , DNI      , MONTO     , OBSERVACIONES ,\r\n";
    /** Byte 0x1A: marks the end of the file in AS/400 exports. */
    private static final String END_OF_FILE = "\032";

    private final CsvReader reader = new CsvReader();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 8: spaces around values are removed and leading zeros are kept")
    void trimsValuesAndKeepsLeadingZeros() {
        DataTable table = reader.read(CsvSource.withDefaults(RESOURCES.resolve("spaces.csv")));

        assertEquals(COLUMNS, table.columns());
        assertEquals(List.of(
                new DataRow(2, List.of("1", "04172893", "493.25", "")),
                new DataRow(3, List.of("2", "31860427", "974.27", "pago parcial"))), table.rows());
    }

    @Test
    @DisplayName("SPEC 12: a missing file gives a clear error")
    void failsWhenFileDoesNotExist() {
        Path missing = tempDir.resolve("no-existe.csv");

        assertEquals("No se encontró el archivo: " + missing, errorFor(CsvSource.withDefaults(missing)));
    }

    @Test
    @DisplayName("SPEC 14: the configured delimiter is used")
    void readsSemicolonDelimiter() {
        DataTable table = reader.read(
                new CsvSource(RESOURCES.resolve("semicolon.csv"), ';', StandardCharsets.UTF_8, true));

        assertEquals(COLUMNS, table.columns());
        assertEquals(List.of("1", "04172893", "493.25", "casa, dpto"), table.rows().get(0).values());
        assertEquals(2, table.rows().size());
    }

    @Test
    @DisplayName("SPEC 15: empty rows at the end are ignored, but not the ones in the middle")
    void ignoresOnlyTrailingEmptyRows() {
        DataTable table = reader.read(CsvSource.withDefaults(RESOURCES.resolve("empty-rows.csv")));

        assertEquals(List.of(
                new DataRow(2, List.of("1", "04172893", "493.25", "")),
                new DataRow(3, List.of("", "", "", "")),
                new DataRow(4, List.of("3", "31860427", "974.27", ""))), table.rows());
    }

    @Test
    void namesColumnsByPositionWhenThereIsNoHeader() {
        DataTable table = reader.read(
                new CsvSource(RESOURCES.resolve("no-header.csv"), ',', StandardCharsets.UTF_8, false));

        assertEquals(List.of("1", "2", "3"), table.columns());
        assertEquals(new DataRow(1, List.of("1", "04172893", "493.25")), table.rows().get(0));
        assertEquals(2, table.rows().size());
    }

    @Test
    void readsConfiguredEncoding() throws IOException {
        Charset windows = Charset.forName("windows-1252");
        Path file = write("DNI,AÑO\n04172893,2024\n", windows);

        assertEquals(List.of("DNI", "AÑO"), reader.read(new CsvSource(file, ',', windows, true)).columns());
    }

    @Test
    void failsWhenEncodingDoesNotMatch() throws IOException {
        Path file = write("DNI,AÑO\n04172893,2024\n", Charset.forName("windows-1252"));

        String message = errorFor(CsvSource.withDefaults(file));

        assertTrue(message.contains("no está en la codificación UTF-8"), message);
    }

    @Test
    void ignoresByteOrderMark() throws IOException {
        Path file = write("\uFEFFDNI,MONTO\n04172893,493.25\n", StandardCharsets.UTF_8);

        assertEquals(List.of("DNI", "MONTO"), reader.read(CsvSource.withDefaults(file)).columns());
    }

    @Test
    @DisplayName("SPEC 21: a row with extra values is an error that names file and row")
    void failsWhenRowHasExtraValuesWithoutShowingThem() throws IOException {
        Path file = write("DNI,MONTO\n04172893,493.25\n31860427,1,974.27\n", StandardCharsets.UTF_8);

        assertEquals("La fila 3 del archivo " + file + " no tiene la cantidad de valores esperada"
                + " (esperados: 2, encontrados: 3). Revisa el separador y las comillas.", errorFor(CsvSource.withDefaults(file)));
    }

    @Test
    @DisplayName("SPEC 21: a row with missing values is an error")
    void failsWhenRowHasMissingValues() throws IOException {
        Path file = write("DNI,MONTO\n04172893\n", StandardCharsets.UTF_8);

        assertTrue(errorFor(CsvSource.withDefaults(file)).contains("(esperados: 2, encontrados: 1)"));
    }

    @Test
    @DisplayName("SPEC 24: AS/400 file whose rows also have the unnamed final column")
    void readsAs400FileWithUnnamedColumnInRows() throws IOException {
        assertAs400FileIsRead(AS400_HEADER
                + "1,04172893,     493.25,          ,\r\n"
                + "2,31860427,     974.27, pago     ,\r\n" + END_OF_FILE);
    }

    @Test
    @DisplayName("SPEC 25: AS/400 file whose rows do not have the unnamed final column")
    void readsAs400FileWithUnnamedColumnOnlyInHeader() throws IOException {
        assertAs400FileIsRead(AS400_HEADER
                + "1,04172893,     493.25,\r\n"
                + "2,31860427,     974.27, pago\r\n" + END_OF_FILE);
    }

    private void assertAs400FileIsRead(String content) throws IOException {
        DataTable table = reader.read(CsvSource.withDefaults(write(content, StandardCharsets.UTF_8)));

        assertEquals(COLUMNS, table.columns());
        assertEquals(List.of(
                new DataRow(2, List.of("1", "04172893", "493.25", "")),
                new DataRow(3, List.of("2", "31860427", "974.27", "pago"))), table.rows());
    }

    @Test
    @DisplayName("SPEC 26: data in the unnamed final column is an error with its row, without showing the data")
    void failsWhenUnnamedColumnHasData() throws IOException {
        String withColumn = "1,04172893,493.25,,\r\n";
        String withoutColumn = "1,04172893,493.25,\r\n";
        for (String firstRow : List.of(withColumn, withoutColumn)) {
            Path file = write(AS400_HEADER + firstRow + "2,31860427,974.27,,SECRETO\r\n" + END_OF_FILE,
                    StandardCharsets.UTF_8);

            assertEquals("La fila 3 del archivo " + file + " tiene un dato en la columna final, que no tiene"
                    + " nombre en la cabecera. Revisa si las columnas están corridas.",
                    errorFor(CsvSource.withDefaults(file)));
        }
    }

    @Test
    @DisplayName("SPEC 21: a row that lost a value is not mistaken for one without the unnamed column")
    void failsWhenRowsMixBothAs400Formats() throws IOException {
        Path file = write(AS400_HEADER + "1,04172893,493.25,,\r\n2,974.27,,\r\n", StandardCharsets.UTF_8);

        String message = errorFor(CsvSource.withDefaults(file));

        assertTrue(message.startsWith("La fila 3 ") && message.contains("(esperados: 5, encontrados: 4)"), message);
    }

    @Test
    @DisplayName("SPEC 27: the end of file mark is ignored only at the end")
    void ignoresEndOfFileMarkOnlyAtTheEnd() throws IOException {
        for (String ending : List.of("\n" + END_OF_FILE, END_OF_FILE, "\n" + END_OF_FILE + END_OF_FILE + "\n")) {
            Path file = write("DNI,MONTO\n04172893,493.25" + ending, StandardCharsets.UTF_8);
            assertEquals(List.of(new DataRow(2, List.of("04172893", "493.25"))),
                    reader.read(CsvSource.withDefaults(file)).rows());
        }

        Path middle = write("DNI,MONTO\n" + END_OF_FILE + "\n04172893,493.25\n", StandardCharsets.UTF_8);
        assertTrue(errorFor(CsvSource.withDefaults(middle)).startsWith("La fila 2 "));
    }

    @Test
    void failsWhenQuoteIsNotClosed() throws IOException {
        Path file = write("DNI,MONTO\n04172893,493.25\n31860427,\"974.27\n", StandardCharsets.UTF_8);

        String message = errorFor(CsvSource.withDefaults(file));

        assertTrue(message.contains("cerca de la fila 3"), message);
    }

    @Test
    void failsWhenFileIsEmpty() throws IOException {
        Path file = write("", StandardCharsets.UTF_8);

        assertEquals("El archivo está vacío: " + file, errorFor(CsvSource.withDefaults(file)));
    }

    private Path write(String content, Charset encoding) throws IOException {
        return Files.writeString(tempDir.resolve("input.csv"), content, encoding);
    }

    private String errorFor(CsvSource source) {
        return assertThrows(ComparatorException.class, () -> reader.read(source)).getMessage();
    }

    @Test
    void countsColumnsFromFirstRecordWhenThereIsNoHeader(@TempDir Path folder) throws IOException {
        Path file = Files.writeString(folder.resolve("notes.csv"), "SUBTOTAL\n1,10\n2,20\n");

        DataTable table = reader.read(new CsvSource(
                file, ',', StandardCharsets.UTF_8, false, 1, Optional.empty(), List.of("SUBTOTAL")));

        assertEquals(List.of("1", "2"), table.columns());
        assertEquals(List.of(2L, 3L), table.rows().stream().map(row -> row.number()).toList());
    }
}
