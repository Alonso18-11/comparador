package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.comparador.compare.ComparisonResult;
import com.comparador.compare.RecordKey;
import com.comparador.config.ConfigReader;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Keeps the example documented in the README working. */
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
}
