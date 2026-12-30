package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.excel.ExcelSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Identifiers that lost their leading zeros in one side. */
class LostZeroTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-05T14:07:09Z"), ZoneOffset.UTC);
    private static final String REPORT_NAME = "Ceros_20260305_140709";
    private static final String HEADER = "DNI,MONTO\n";

    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 102: a lost zero does not match, and is reported once with the key of each side")
    void reportsLostZeroOnce() throws IOException {
        assertEquals(1, compare(HEADER + "06051236,10.00\n31860427,5.00\n", HEADER + "6051236,10.00\n31860427,5.00\n"));
        assertEquals(List.of("Cero inicial perdido,06051236,,,06051236,6051236"), detail());

        assertEquals(1, compare(HEADER + "51236,10.00\n", HEADER + "00051236,10.00\n"));
        assertEquals(List.of("Cero inicial perdido,51236,,,51236,00051236"), detail());
    }

    @Test
    @DisplayName("SPEC 103: the other columns of the record are compared too")
    void comparesTheOtherColumns() throws IOException {
        assertEquals(1, compare(HEADER + "06051236,10.00\n", HEADER + "6051236,19.00\n"));

        assertEquals(List.of("Cero inicial perdido,06051236,,,06051236,6051236",
                "Diferencia,06051236,,MONTO,10.00,19.00"), detail());
    }

    @Test
    @DisplayName("SPEC 104: with more than one candidate, no key is paired")
    void doesNotGuess() throws IOException {
        // Both in the same side.
        compare(HEADER + "06051236,1\n6051236,2\n", HEADER + "006051236,1\n");
        assertEquals(List.of("Solo en izquierda,06051236,2,,,", "Solo en izquierda,6051236,3,,,",
                "Solo en derecha,006051236,2,,,"), detail());

        // One of the candidates already matched.
        compare(HEADER + "06051236,1\n6051236,2\n", HEADER + "6051236,2\n");
        assertEquals(List.of("Solo en izquierda,06051236,2,,,"), detail());
        compare(HEADER + "06051236,1\n006051236,2\n", HEADER + "006051236,2\n6051236,1\n");
        assertEquals(List.of("Solo en izquierda,06051236,2,,,", "Solo en derecha,6051236,3,,,"), detail());

        // The candidate is duplicated.
        compare(HEADER + "06051236,1\n", HEADER + "6051236,1\n6051236,1\n");
        assertEquals(List.of("Solo en izquierda,06051236,2,,,", "Clave duplicada en derecha,6051236,\"2, 3\",,,"),
                detail());
    }

    @Test
    @DisplayName("SPEC 105: codes with letters are not paired")
    void ignoresCodesWithLetters() throws IOException {
        compare(HEADER + "A012,1\n0B7,2\n", HEADER + "A12,1\nB7,2\n");

        assertEquals(4, detail().size());
        assertTrue(detail().stream().allMatch(line -> line.startsWith("Solo en ")), detail().toString());
    }

    @Test
    @DisplayName("SPEC 106: in a key of several columns, the others must be equal")
    void comparesTheOtherKeyColumns() throws IOException {
        String header = "DNI,CUOTA,MONTO\n";

        compare(header + "06051236,1,10\n07773312,1,20\n", header + "6051236,1,10\n7773312,2,20\n",
                "[DNI, CUOTA]");

        assertEquals(List.of("Solo en izquierda,07773312 | 1,3,,,", "Solo en derecha,7773312 | 2,3,,,",
                "Cero inicial perdido,06051236 | 1,,,06051236 | 1,6051236 | 1"), detail());
    }

    @Test
    @DisplayName("SPEC 107: the summary shows how many, and the Excel result has one row with both sides")
    void showsLostZerosInSummaryAndExcel() throws IOException {
        compare(HEADER + "31860427,5.00\n06051236,10.00\n00718294,7.00\n04172893,X\n",
                HEADER + "31860427,5.00\n6051236,19.00\n718294,7.00\n4172893,8.00\n");

        String summary = summary();
        assertTrue(summary.matches("(?s).*Solo en este lado +0 +0\\R.*"), summary);
        assertTrue(summary.matches("(?s).*Claves comparadas +1\\RCeros iniciales perdidos +3\\R.*"), summary);
        assertEquals(1, summary.lines().filter(line -> line.matches("(Claves comparadas|Ceros|Diferencias).* {5}\\d"))
                .map(String::length).distinct().count(), summary);
        assertEquals(List.of(
                List.of("Cero inicial perdido", "06051236 / 6051236", "3", "3", "10", "19"),
                List.of("Cero inicial perdido", "00718294 / 718294", "4", "4", "7", "7"),
                List.of("Valor inválido", "04172893 / 4172893", "5", "5", "X", "8"),
                List.of("Igual", "31860427", "2", "2", "5", "5")), records());

        compare(HEADER + "31860427,5.00\n", HEADER + "31860427,6.00\n");
        assertFalse(summary().contains("Ceros iniciales"), summary());
    }

    private int compare(String left, String right) throws IOException {
        return compare(left, right, "[DNI]");
    }

    /** Each comparison writes its report in a new folder. */
    private int compare(String left, String right, String key) throws IOException {
        tempDir = Files.createTempDirectory(tempDir, "run");
        Files.writeString(tempDir.resolve("left.csv"), left);
        Files.writeString(tempDir.resolve("right.csv"), right);
        Path config = Files.writeString(tempDir.resolve("config.yml"), """
                name: Ceros
                left: {path: "%1$s/left.csv"}
                right: {path: "%1$s/right.csv"}
                key: {left: %2$s, right: %2$s}
                compare:
                  - {left: MONTO, right: MONTO, type: amount}
                report: {path: "%1$s/reports", excel: true}
                """.formatted(tempDir.toString().replace('\\', '/'), key));
        int code = Main.run(new String[] {config.toString()}, new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
        assertEquals("", err.toString(StandardCharsets.UTF_8));
        return code;
    }

    /** Problems found, without the header. */
    private List<String> detail() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".csv")).lines().skip(1).toList();
    }

    private String summary() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
    }

    private List<List<String>> records() {
        return new ExcelSource(tempDir.resolve("reports/" + REPORT_NAME + ".xlsx"), Optional.of("Registros"), 1, true,
                Optional.empty()).read().rows().stream().map(row -> row.values()).toList();
    }
}
