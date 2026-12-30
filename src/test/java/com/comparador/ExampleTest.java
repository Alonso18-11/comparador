package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.compare.ComparisonResult;
import com.comparador.compare.RecordKey;
import com.comparador.config.ComparisonConfig;
import com.comparador.config.ConfigReader;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

/** Keeps the examples documented in the README working. */
class ExampleTest {

    @Test
    void exampleHasOneProblemOfEachKind() {
        ComparisonResult result =
                new FileComparison().run(new ConfigReader().read(Path.of("examples", "example.yml")));

        assertFalse(result.matches());
        assertEquals(List.of(new RecordKey(List.of("33218840"))), result.onlyInLeft());
        assertEquals(List.of(new RecordKey(List.of("02468135"))), result.onlyInRight());
        assertEquals(1, result.differences().size());
        assertEquals(new RecordKey(List.of("31860427")), result.differences().get(0).key());
    }

    @Test
    void queryExampleHasOneProblemOfEachKind() {
        ComparisonResult result =
                new FileComparison().run(new ConfigReader().read(Path.of("examples", "example-query.yml")));

        assertFalse(result.matches());
        assertEquals(List.of(new RecordKey(List.of("45900817"))), result.onlyInLeft());
        assertEquals(List.of(new RecordKey(List.of("06677889"))), result.onlyInRight());
        assertEquals(1, result.differences().size());
        assertEquals(new RecordKey(List.of("07773312")), result.differences().get(0).key());
    }

    @Test
    void excelExampleHasOneProblemOfEachKind() {
        ComparisonResult result =
                new FileComparison().run(new ConfigReader().read(Path.of("examples", "example-excel.yml")));

        assertFalse(result.matches());
        assertEquals(List.of(new RecordKey(List.of("52011873"))), result.onlyInLeft());
        assertEquals(List.of(new RecordKey(List.of("48127706"))), result.onlyInRight());
        assertEquals(List.of(new RecordKey(List.of("41936027")), new RecordKey(List.of("09120045"))),
                result.differences().stream().map(difference -> difference.key()).toList());
        assertEquals(List.of(), result.invalidAmountsLeft());
        assertEquals(List.of(), result.invalidDatesLeft());
    }

    @Test
    void agenciesExampleSkipsSubtotalsAndAddsUpEachColumn() {
        ComparisonConfig config = new ConfigReader().read(Path.of("examples", "example-agencies.yml"));
        ComparisonResult result = new FileComparison().run(config);

        assertTrue(config.excelReport());
        assertFalse(result.matches());
        assertEquals(OptionalInt.of(12), result.left().table().skippedRows());
        assertEquals(List.of(new RecordKey(List.of("05544781", "8"))), result.onlyInLeft());
        assertEquals(List.of(new RecordKey(List.of("02468135", "1"))), result.onlyInRight());
        assertEquals(List.of(new RecordKey(List.of("70011223", "9"))),
                result.differences().stream().map(difference -> difference.key()).toList());
        assertEquals(List.of(false, false, true),
                result.totals().sums().stream().map(sums -> sums.match()).toList());
    }

    @Test
    void monthsExampleJoinsSheetsAndAcceptsEquivalents() {
        ComparisonResult result =
                new FileComparison().run(new ConfigReader().read(Path.of("examples", "example-months.yml")));

        assertFalse(result.matches());
        assertEquals(2, result.left().table().sheets().size());
        assertEquals(List.of(new RecordKey(List.of("09120045", "1"))), result.onlyInLeft());
        assertEquals(List.of(new RecordKey(List.of("70011223", "1"))), result.onlyInRight());
        assertEquals(List.of(new RecordKey(List.of("07773312", "1")), new RecordKey(List.of("31860427", "2"))),
                result.differences().stream().map(difference -> difference.key()).toList());
        assertEquals(8, result.equivalents());
    }

    @Test
    void collectionsExampleHasLostZerosAndDatesInTheKey() {
        ComparisonResult result =
                new FileComparison().run(new ConfigReader().read(Path.of("examples", "example-collections.yml")));

        assertFalse(result.matches());
        assertEquals(List.of(new RecordKey(List.of("33218840", "2026-02-20"))), result.onlyInLeft());
        assertEquals(List.of(new RecordKey(List.of("52011873", "2026-02-22"))), result.onlyInRight());
        assertEquals(3, result.lostZeros().size());
        assertEquals(3, result.inBoth().size());
        assertEquals(List.of(new RecordKey(List.of("06051236", "2026-02-05"))),
                result.differences().stream().map(difference -> difference.key()).toList());
    }
}
