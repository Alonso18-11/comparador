package com.comparador.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.csv.CsvReader;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.data.ValueFormat;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ValueComparisonTest {

    private static final Path RESOURCES = Path.of("src", "test", "resources", "csv");
    private static final ColumnRule AMOUNT = ColumnRule.amount("MONTO", "MONTO", ColumnRule.DEFAULT_TOLERANCE);
    private static final ColumnRule TEXT = ColumnRule.text("MONTO", "MONTO");

    private static final ValueFormat THOUSANDS = new ValueFormat(true);

    private final KeyIndexer indexer = new KeyIndexer();
    private final RecordComparator comparator = new RecordComparator();

    @Test
    @DisplayName("SPEC 4: same key with a different amount is reported with both values")
    void reportsDifferentAmount() {
        ComparisonResult result = comparator.compare(
                file("base.csv", "DNI"), file("amount-changed.csv", "DNI"), List.of(AMOUNT));

        assertFalse(result.matches());
        assertEquals(List.of(new ValueDifference(key("31860427"), AMOUNT, "974.27", "947.27")),
                result.differences());
    }

    @Test
    @DisplayName("SPEC 5: 736.2 and 736.20 are the same amount")
    void ignoresTrailingZeros() {
        assertTrue(compareValues("736.2", "736.20", AMOUNT).matches());
        assertTrue(compareValues("736", "736.00", AMOUNT).matches());
    }

    @Test
    @DisplayName("-50.0 and -50.00 are the same amount")
    void ignoresTrailingZerosForNegativeValues() {
        assertTrue(compareValues("-50.0", "-50.00", AMOUNT).matches());
    }

    @Test
    @DisplayName("-50.0 and 50.00 are not the same amount")
    void reportsDifferentNegativeAndPositiveValues() {
        assertFalse(compareValues("-50.0", "50.00", AMOUNT).matches());
    }

    @Test
    @DisplayName("SPEC 6: a difference below the tolerance is accepted")
    void acceptsDifferenceBelowTolerance() {
        assertTrue(compareValues("493.25", "493.254", AMOUNT).matches());
    }

    @Test
    @DisplayName("SPEC 17: a difference equal to the tolerance is accepted, a larger one is not")
    void acceptsDifferenceEqualToToleranceButNotAbove() {
        assertTrue(compareValues("100.00", "100.01", AMOUNT).matches());
        assertTrue(compareValues("100.01", "100.00", AMOUNT).matches());
        assertFalse(compareValues("100.00", "100.011", AMOUNT).matches());
        assertFalse(compareValues("-100.00", "100.00", AMOUNT).matches());
    }

    @Test
    @DisplayName("SPEC 7: as text, 04172893 and 4172893 are different")
    void keepsLeadingZerosInText() {
        assertEquals(List.of(new ValueDifference(key("1"), TEXT, "04172893", "4172893")),
                compareValues("04172893", "4172893", TEXT).differences());
        assertFalse(compareValues("736.2", "736.20", TEXT).matches());
    }

    @Test
    @DisplayName("SPEC 10: a non-numeric amount is a data error with its key and row")
    void reportsInvalidAmount() {
        ComparisonResult result = comparator.compare(
                file("base.csv", "DNI"), file("invalid-amount.csv", "DNI"), List.of(AMOUNT));

        assertFalse(result.matches());
        assertEquals(List.of(new InvalidAmount(key("31860427"), 3, "MONTO", "ABC")),
                result.invalidAmountsRight());
        assertEquals(List.of(), result.invalidAmountsLeft());
        assertEquals(List.of(), result.differences());
    }

    @ParameterizedTest
    @DisplayName("SPEC 22: amounts with comma or another format are invalid, even if both sides are equal")
    @ValueSource(strings = {"1,234.50", "736,20", "7.36E+02", "S/ 10.00", "1 000", ".", "-"})
    void rejectsAmbiguousAmountsEvenIfBothSidesAreEqual(String value) {
        ComparisonResult result = compareValues(value, value, AMOUNT);

        assertFalse(result.matches());
        assertEquals(1, result.invalidAmountsLeft().size());
        assertEquals(1, result.invalidAmountsRight().size());
    }

    @ParameterizedTest
    @DisplayName("SPEC 47: with thousandsSeparator, an amount with commas equals the same amount without them")
    @CsvSource(delimiter = '|', textBlock = """
            1,200.35      | 1200.35
            1200.35       | 1200.35
            -1,200.35     | -1200.35
            12,345,678.90 | 12345678.9
            1,200         | 1200
            """)
    void acceptsThousandsSeparatorWhenConfigured(String left, String right) {
        ComparisonResult result = comparator.compare(
                index("1", left, THOUSANDS), index("1", right, ValueFormat.DEFAULT), List.of(AMOUNT));

        assertTrue(result.matches());
    }

    @Test
    void stillFindsDifferencesWithThousandsSeparator() {
        ComparisonResult result = comparator.compare(
                index("1", "1,200.35", THOUSANDS), index("1", "1,200.53", THOUSANDS), List.of(AMOUNT));

        assertEquals(List.of(new ValueDifference(key("1"), AMOUNT, "1,200.35", "1,200.53")), result.differences());
    }

    @Test
    @DisplayName("SPEC 47: the separator is accepted only in the side that configures it")
    void rejectsThousandsSeparatorInTheOtherSide() {
        ComparisonResult result = comparator.compare(
                index("1", "1,200.35", THOUSANDS), index("1", "1,200.35", ValueFormat.DEFAULT), List.of(AMOUNT));

        assertEquals(List.of(), result.invalidAmountsLeft());
        assertEquals(List.of(new InvalidAmount(key("1"), 2, "MONTO", "1,200.35")), result.invalidAmountsRight());
        assertFalse(result.matches());
    }

    @ParameterizedTest
    @DisplayName("SPEC 48: badly grouped amounts or with other text are invalid even with thousandsSeparator")
    @ValueSource(strings = {"12,00.35", "736,20", "S/ 1200.35", "S/ 1,200.35", "1234,567.00", "1,200,35",
        ",200.35", "0,123", "1.200,35", "1,200.35-"})
    void rejectsWrongGroupsEvenWithThousandsSeparator(String value) {
        ComparisonResult result = comparator.compare(
                index("1", value, THOUSANDS), index("1", value, THOUSANDS), List.of(AMOUNT));

        assertEquals(List.of(new InvalidAmount(key("1"), 2, "MONTO", value)), result.invalidAmountsLeft());
        assertFalse(result.matches());
    }

    @Test
    void thousandsSeparatorDoesNotChangeTextColumns() {
        assertFalse(comparator.compare(
                index("1", "1,200.35", THOUSANDS), index("1", "1200.35", THOUSANDS), List.of(TEXT)).matches());
    }

    @Test
    void reportsInvalidAmountOfRecordInOnlyOneFile() {
        ComparisonResult result = comparator.compare(
                index("1", "10.00"), index("2", "ABC"), List.of(AMOUNT));

        assertEquals(List.of(new InvalidAmount(key("2"), 2, "MONTO", "ABC")), result.invalidAmountsRight());
    }

    @Test
    void comparesEmptyValues() {
        for (ColumnRule rule : List.of(AMOUNT, TEXT)) {
            assertTrue(compareValues("", "", rule).matches());
            assertEquals(1, compareValues("", "0.00", rule).differences().size());
            assertEquals(1, compareValues("0.00", "", rule).differences().size());
        }
    }

    @Test
    @DisplayName("SPEC 13: columns with different names are paired by the rule")
    void pairsColumnsWithDifferentNames() {
        ColumnRule rule = ColumnRule.amount("MONTO", "CUOTA", ColumnRule.DEFAULT_TOLERANCE);

        ComparisonResult result = comparator.compare(
                file("base.csv", "DNI"), file("other-names.csv", "DOCUMENTO"), List.of(rule));

        assertTrue(result.matches());
        assertEquals(3, result.inBoth().size());
    }

    @Test
    void failsWhenComparedColumnDoesNotExist() {
        ColumnRule rule = ColumnRule.text("MONTO", "CUOTA");

        String message = assertThrows(ComparatorException.class,
                () -> comparator.compare(index("1", "1"), index("2", "1"), List.of(rule))).getMessage();

        assertTrue(message.contains("La columna 'CUOTA' no existe"), message);
    }

    private ComparisonResult compareValues(String left, String right, ColumnRule rule) {
        return comparator.compare(index("1", left), index("1", right), List.of(rule));
    }

    private KeyIndex index(String dni, String amount) {
        return index(dni, amount, ValueFormat.DEFAULT);
    }

    private KeyIndex index(String dni, String amount, ValueFormat format) {
        DataTable table = new DataTable("el archivo test.csv", List.of("DNI", "MONTO"),
                List.of(new DataRow(2, List.of(dni, amount))), format);
        return indexer.index(table, List.of("DNI"));
    }

    private KeyIndex file(String name, String keyColumn) {
        return indexer.index(
                new CsvReader().read(com.comparador.csv.CsvSource.withDefaults(RESOURCES.resolve(name))), List.of(keyColumn));
    }

    private static RecordKey key(String value) {
        return new RecordKey(List.of(value));
    }
}
