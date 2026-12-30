package com.comparador.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.csv.CsvReader;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RecordComparatorTest {

    private static final Path RESOURCES = Path.of("src", "test", "resources", "csv");

    private final KeyIndexer indexer = new KeyIndexer();
    private final RecordComparator comparator = new RecordComparator();

    @Test
    @DisplayName("SPEC 1: identical files match")
    void identicalFilesMatch() {
        ComparisonResult result = compareKeys(file("base.csv"), file("base.csv"));

        assertTrue(result.matches());
        assertEquals(List.of(key("04172893"), key("31860427"), key("00718294")), result.inBoth());
        assertEquals(List.of(), result.onlyInLeft());
        assertEquals(List.of(), result.onlyInRight());
    }

    @Test
    @DisplayName("SPEC 2: an extra record on the right is reported as only in right")
    void reportsExtraRecordOnTheRight() {
        ComparisonResult result = compareKeys(file("base.csv"), file("one-extra.csv"));

        assertFalse(result.matches());
        assertEquals(List.of(key("41936027")), result.onlyInRight());
        assertEquals(List.of(), result.onlyInLeft());
    }

    @Test
    @DisplayName("SPEC 3: a record missing on the right is reported as only in left")
    void reportsRecordMissingOnTheRight() {
        ComparisonResult result = compareKeys(file("base.csv"), file("one-missing.csv"));

        assertFalse(result.matches());
        assertEquals(List.of(key("31860427")), result.onlyInLeft());
        assertEquals(List.of(), result.onlyInRight());
    }

    @Test
    @DisplayName("SPEC 7: a key without its leading zero is another key")
    void keepsLeadingZerosInKeys() {
        ComparisonResult result = compareKeys(keys("04172893"), keys("4172893"));

        assertFalse(result.matches());
        assertEquals(List.of(key("04172893")), result.onlyInLeft());
        assertEquals(List.of(key("4172893")), result.onlyInRight());
    }

    @Test
    void ignoresRecordOrder() {
        assertTrue(compareKeys(keys("04172893", "31860427"), keys("31860427", "04172893")).matches());
    }

    @Test
    void doesNotReportDuplicateKeyAsMissing() {
        KeyIndex single = keys("04172893", "31860427");
        KeyIndex duplicated = keys("04172893", "04172893", "31860427");

        for (ComparisonResult result : List.of(
                compareKeys(single, duplicated), compareKeys(duplicated, single))) {
            assertFalse(result.matches());
            assertEquals(List.of(), result.onlyInLeft());
            assertEquals(List.of(), result.onlyInRight());
            assertEquals(List.of(key("31860427")), result.inBoth());
        }
        assertEquals(Map.of(key("04172893"), List.of(2L, 3L)), duplicated.duplicateRowNumbers());
    }

    @Test
    @DisplayName("SPEC 20: files with an empty key do not match")
    void emptyKeyInEitherFileDoesNotMatch() {
        assertFalse(compareKeys(keys("04172893", ""), keys("04172893")).matches());
        assertFalse(compareKeys(keys("04172893"), keys("04172893", "")).matches());
    }

    private ComparisonResult compareKeys(KeyIndex left, KeyIndex right) {
        return comparator.compare(left, right, List.of());
    }

    private KeyIndex file(String name) {
        return indexer.index(new CsvReader().read(CsvSource.withDefaults(RESOURCES.resolve(name))), List.of("DNI"));
    }

    private KeyIndex keys(String... values) {
        List<DataRow> rows = new ArrayList<>();
        for (String value : values) {
            rows.add(new DataRow(rows.size() + 2, List.of(value)));
        }
        return indexer.index(new DataTable("el archivo test.csv", List.of("DNI"), rows), List.of("DNI"));
    }

    private static RecordKey key(String value) {
        return new RecordKey(List.of(value));
    }
}
