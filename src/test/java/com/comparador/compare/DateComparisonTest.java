package com.comparador.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.data.ValueFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DateComparisonTest {

    private static final ColumnRule DATE = ColumnRule.date("FECHA", "FECHA");
    private static final String DEFAULT = ValueFormat.DEFAULT_DATE_FORMAT;

    @ParameterizedTest
    @DisplayName("SPEC 49: the same day matches however it is written")
    @CsvSource({
        "05/03/2026, dd/MM/yyyy, 2026-03-05",
        "05/03/2026, dd/MM/yyyy, 05/03/2026",
        "03/05/2026, MM/dd/yyyy, 05/03/2026",
        "5/3/2026,   d/M/yyyy,   05/03/2026",
        "05/03/2026, d/M/yyyy,   05/03/2026",
        "05-03-2026, dd-MM-yyyy, 2026-03-05",
        "20260305,   yyyyMMdd,   2026-03-05",
        "29/02/2028, dd/MM/yyyy, 2028-02-29"})
    void matchesSameDay(String left, String leftFormat, String right) {
        assertTrue(compare(left, leftFormat, right, DEFAULT).matches());
    }

    @ParameterizedTest
    @DisplayName("SPEC 9.5: the time is ignored")
    @ValueSource(strings = {"2026-03-05 14:30:00", "2026-03-05T14:30", "2026-03-05 00:00:00.0", "05/03/2026 9:05"})
    void ignoresTime(String value) {
        assertTrue(compare(value, DEFAULT, "05/03/2026", DEFAULT).matches());
    }

    @Test
    @DisplayName("SPEC 50: different dates are reported with both values as written")
    void reportsDifferentDates() {
        ComparisonResult result = compare("05/03/2026", DEFAULT, "2026-03-06", DEFAULT);

        assertFalse(result.matches());
        assertEquals(List.of(new ValueDifference(key(), DATE, "05/03/2026", "2026-03-06")), result.differences());
    }

    @Test
    void sameTextIsADifferentDayIfTheFormatsDiffer() {
        assertEquals(1, compare("05/03/2026", "dd/MM/yyyy", "05/03/2026", "MM/dd/yyyy").differences().size());
    }

    @ParameterizedTest
    @DisplayName("SPEC 51: a date that does not exist or cannot be read is invalid, even if both sides are equal")
    @ValueSource(strings = {"31/02/2026", "29/02/2026", "2026-02-31", "13/13/2026", "5/3/2026", "05/03/26",
        "05-03-2026", "05/03/2026 25:00", "46086", "pendiente", "05/03/2026 aprox"})
    void reportsInvalidDate(String value) {
        ComparisonResult result = compare(value, DEFAULT, value, DEFAULT);

        assertFalse(result.matches());
        assertEquals(List.of(new InvalidValue(key(), 2, "FECHA", value)), result.invalidDatesLeft());
        assertEquals(List.of(new InvalidValue(key(), 2, "FECHA", value)), result.invalidDatesRight());
        assertEquals(List.of(), result.differences());
        assertEquals(List.of(), result.invalidAmountsLeft());
    }

    @Test
    void comparesEmptyDates() {
        assertTrue(compare("", DEFAULT, "", DEFAULT).matches());
        assertEquals(1, compare("", DEFAULT, "05/03/2026", DEFAULT).differences().size());
        assertEquals(1, compare("05/03/2026", DEFAULT, "", DEFAULT).differences().size());
    }

    private ComparisonResult compare(String left, String leftFormat, String right, String rightFormat) {
        return new RecordComparator().compare(index(left, leftFormat), index(right, rightFormat), List.of(DATE));
    }

    private KeyIndex index(String date, String format) {
        DataTable table = new DataTable("el archivo test.csv", List.of("DNI", "FECHA"),
                List.of(new DataRow(2, List.of("04172893", date))), new ValueFormat(false, format));
        return new KeyIndexer().index(table, List.of("DNI"));
    }

    private static RecordKey key() {
        return new RecordKey(List.of("04172893"));
    }
}
