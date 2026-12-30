package com.comparador.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.csv.CsvReader;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TotalsTest {

    private static final Path RESOURCES = Path.of("src", "test", "resources", "csv");
    private static final TotalColumns MONTO = new TotalColumns("MONTO", "MONTO");

    private final KeyIndexer indexer = new KeyIndexer();
    private final RecordComparator comparator = new RecordComparator();

    @Test
    @DisplayName("SPEC 16: count and sum of each file match the ones calculated by hand")
    void calculatesCountAndSum() {
        // base:      493.25 + 974.27 + 120.00          = 1587.52
        // one-extra: 493.25 + 974.27 + 120.00 + 310.90 = 1898.42
        Totals totals = compare(file("base.csv"), file("one-extra.csv")).totals();

        assertEquals(3, totals.leftCount());
        assertEquals(4, totals.rightCount());
        assertEquals(new BigDecimal("1587.52"), totals.sums().orElseThrow().left());
        assertEquals(new BigDecimal("1898.42"), totals.sums().orElseThrow().right());
        assertFalse(totals.match());
    }

    @Test
    void identicalFilesHaveMatchingTotals() {
        ComparisonResult result = compare(file("base.csv"), file("base.csv"));

        assertTrue(result.totals().match());
        assertTrue(result.matches());
    }

    @Test
    @DisplayName("SPEC 18: accepted differences that add up above the tolerance do not match")
    void smallAcceptedDifferencesCanAddUpAboveTolerance() {
        KeyIndex left = rows(List.of("1", "10.000"), List.of("2", "10.000"), List.of("3", "10.000"));
        KeyIndex right = rows(List.of("1", "10.004"), List.of("2", "10.004"), List.of("3", "10.004"));

        ComparisonResult result = compare(left, right, amount("0.01"));

        assertEquals(List.of(), result.differences());
        assertFalse(result.totals().match());
        assertFalse(result.matches());
    }

    @Test
    void usesToleranceOfTheSameComparedColumn() {
        KeyIndex left = rows(List.of("1", "10.00"));
        KeyIndex right = rows(List.of("1", "10.50"));

        assertTrue(compare(left, right, amount("0.50")).totals().match());
        assertFalse(compare(left, right, amount("0.49")).totals().match());
        assertFalse(compare(left, right).totals().match());
    }

    @Test
    @DisplayName("SPEC 17: a totals difference equal to the tolerance is accepted, a larger one is not")
    void acceptsTotalsDifferenceEqualToTolerance() {
        KeyIndex left = rows(List.of("1", "10.00"));
        KeyIndex right = rows(List.of("1", "10.01"));

        assertTrue(compare(left, right, amount("0.01")).totals().match());
        assertFalse(compare(left, right, amount("0.009")).totals().match());
    }

    @Test
    void includesDuplicateAndEmptyKeysButNotEmptyRows() {
        KeyIndex index = rows(List.of("1", "10.00"), List.of("1", "5.00"), List.of("", "2.50"),
                List.of("", ""), List.of("2", ""));

        Totals totals = compare(index, index).totals();

        assertEquals(4, totals.leftCount());
        assertEquals(new BigDecimal("17.50"), totals.sums().orElseThrow().left());
    }

    @Test
    void reportsInvalidAmountInTotalColumnEvenIfItIsNotCompared() {
        KeyIndex index = rows(List.of("1", "10.00"), List.of("2", "ABC"));

        ComparisonResult result = compare(index, index);

        assertEquals(new BigDecimal("10.00"), result.totals().sums().orElseThrow().left());
        assertEquals(2, result.totals().leftCount());
        assertEquals(List.of(new InvalidAmount(new RecordKey(List.of("2")), 3, "MONTO", "ABC")),
                result.invalidAmountsLeft());
        assertFalse(result.matches());
    }

    @Test
    void failsWhenTotalColumnDoesNotExist() {
        KeyIndex index = rows(List.of("1", "10.00"));

        String message = assertThrows(ComparatorException.class, () -> comparator.compare(
                index, index, List.of(), Optional.of(new TotalColumns("MONTO", "CUOTA")))).getMessage();

        assertTrue(message.contains("La columna 'CUOTA' no existe"), message);
    }

    private ComparisonResult compare(KeyIndex left, KeyIndex right, ColumnRule... rules) {
        return comparator.compare(left, right, List.of(rules), Optional.of(MONTO));
    }

    private static ColumnRule amount(String tolerance) {
        return ColumnRule.amount("MONTO", "MONTO", new BigDecimal(tolerance));
    }

    private KeyIndex file(String name) {
        return indexer.index(new CsvReader().read(CsvSource.withDefaults(RESOURCES.resolve(name))), List.of("DNI"));
    }

    @SafeVarargs
    private KeyIndex rows(List<String>... rows) {
        List<DataRow> csvRows = new ArrayList<>();
        for (List<String> values : rows) {
            csvRows.add(new DataRow(csvRows.size() + 2, values));
        }
        return indexer.index(new DataTable("el archivo test.csv", List.of("DNI", "MONTO"), csvRows), List.of("DNI"));
    }
}
