package com.comparador.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.comparador.ComparatorException;
import com.comparador.csv.CsvReader;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class KeyIndexerTest {

    private static final String ORIGIN = "el archivo test.csv";

    private final KeyIndexer indexer = new KeyIndexer();

    @Test
    @DisplayName("SPEC 9: a duplicate key is reported with all its rows and is not comparable")
    void setsDuplicateKeysAside() {
        DataTable table = new CsvReader().read(
                CsvSource.withDefaults(Path.of("src", "test", "resources", "csv", "duplicate-key.csv")));

        KeyIndex index = indexer.index(table, List.of("DNI"));

        assertEquals(Map.of(key("04172893"), List.of(2L, 4L, 6L)), index.duplicateRowNumbers());
        // "4172893" has no leading zero, so it is another key and not a fourth duplicate.
        assertEquals(Set.of(key("31860427"), key("4172893")), index.uniqueRows().keySet());
    }

    @Test
    void indexesUniqueKeysInFileOrder() {
        DataTable table = table(List.of("DNI", "MONTO"), List.of("31860427", "1"), List.of("04172893", "2"));

        KeyIndex index = indexer.index(table, List.of("DNI"));

        assertEquals(List.of(key("31860427"), key("04172893")), new ArrayList<>(index.uniqueRows().keySet()));
        assertEquals(new DataRow(3, List.of("04172893", "2")), index.uniqueRows().get(key("04172893")));
        assertEquals(Map.of(), index.duplicateRowNumbers());
        assertEquals(List.of(), index.emptyKeyRowNumbers());
    }

    @Test
    @DisplayName("SPEC 20: empty keys are reported with their rows")
    void reportsEmptyKeysSeparatelyInsteadOfAsDuplicates() {
        DataTable table = table(List.of("DNI", "MONTO"),
                List.of("", "1"), List.of("04172893", "2"), List.of("", "3"));

        KeyIndex index = indexer.index(table, List.of("DNI"));

        assertEquals(List.of(2L, 4L), index.emptyKeyRowNumbers());
        assertEquals(Map.of(), index.duplicateRowNumbers());
        assertEquals(Set.of(key("04172893")), index.uniqueRows().keySet());
    }

    @Test
    void usesAllColumnsOfCompositeKey() {
        DataTable table = table(List.of("A", "B"),
                List.of("1", "23"), List.of("12", "3"), List.of("1", ""), List.of("1", "23"), List.of("", ""));

        KeyIndex index = indexer.index(table, List.of("A", "B"));

        assertEquals(Map.of(key("1", "23"), List.of(2L, 5L)), index.duplicateRowNumbers());
        assertEquals(Set.of(key("12", "3"), key("1", "")), index.uniqueRows().keySet());
        assertEquals(List.of(6L), index.emptyKeyRowNumbers());
    }

    @Test
    void failsWhenKeyColumnDoesNotExist() {
        DataTable table = table(List.of("DNI", "MONTO"));

        assertEquals("La columna 'CODIGO' no existe en el archivo test.csv. Columnas disponibles: DNI, MONTO",
                errorFor(table, "CODIGO"));
    }

    @Test
    void failsWhenKeyColumnIsRepeatedInHeader() {
        DataTable table = table(List.of("DNI", "DNI"));

        assertEquals("La columna 'DNI' aparece más de una vez en el archivo test.csv.", errorFor(table, "DNI"));
    }

    private String errorFor(DataTable table, String column) {
        return assertThrows(ComparatorException.class, () -> indexer.index(table, List.of(column))).getMessage();
    }

    private static RecordKey key(String... values) {
        return new RecordKey(List.of(values));
    }

    @SafeVarargs
    private static DataTable table(List<String> columns, List<String>... rows) {
        List<DataRow> csvRows = new ArrayList<>();
        for (List<String> values : rows) {
            csvRows.add(new DataRow(csvRows.size() + 2, values));
        }
        return new DataTable(ORIGIN, columns, csvRows);
    }
}
