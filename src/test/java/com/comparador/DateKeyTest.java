package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

/** Records identified by a client and a date. */
class DateKeyTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-05T14:07:09Z"), ZoneOffset.UTC);
    private static final String REPORT_NAME = "Pagos_20260305_140709";
    private static final String HEADER = "DNI,FECHA,MONTO\n";
    private static final String TYPES = ", types: [text, date]";
    private static final String LEFT = HEADER + "04172893,05/03/2026,10\n04172893,05/04/2026,20\n";
    private static final String RIGHT = HEADER + "04172893,2026-04-05 10:30:00,20\n04172893,2026-03-05,19\n";

    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 109: the same date is the same key however it is written, only with types")
    void comparesDatesInTheKey() throws IOException {
        assertEquals(1, compare(LEFT, RIGHT, TYPES), errors());
        assertEquals(List.of("Diferencia,04172893 | 2026-03-05,,MONTO,10,19"), detail());

        assertEquals(1, compare(LEFT, RIGHT, ""), errors());
        assertEquals(4, detail().size());
        assertTrue(detail().stream().allMatch(line -> line.startsWith("Solo en ")), detail().toString());
    }

    @Test
    void eachSideHasItsFormat() throws IOException {
        assertEquals(0, compare(HEADER + "04172893,03-05-2026,10\n", HEADER + "04172893,05/03/2026,10\n", TYPES,
                ", dateFormat: MM-dd-yyyy"), errors());
    }

    @Test
    void theSameDateTwiceIsADuplicate() throws IOException {
        assertEquals(1, compare(HEADER + "04172893,05/03/2026,10\n04172893,2026-03-05,10\n",
                HEADER + "04172893,05/03/2026,10\n", TYPES), errors());

        assertEquals(List.of("Clave duplicada en izquierda,04172893 | 2026-03-05,\"2, 3\",,,"), detail());
    }

    @Test
    void pairsALostZeroWithADateInTheKey() throws IOException {
        assertEquals(1, compare(HEADER + "04172893,05/03/2026,10\n", HEADER + "4172893,2026-03-05,10\n", TYPES));

        assertEquals(List.of(
                "Cero inicial perdido,04172893 | 2026-03-05,,,04172893 | 2026-03-05,4172893 | 2026-03-05"), detail());
    }

    @Test
    @DisplayName("SPEC 110: an invalid date in the key is reported with its row, and the record is not paired")
    void reportsInvalidDateInTheKey() throws IOException {
        String records = HEADER + "04172893,31/02/2026,10\n31860427,,5\n";

        assertEquals(1, compare(records, records, TYPES), errors());

        assertEquals(List.of("Fecha inválida en izquierda,04172893 | 31/02/2026,2,FECHA,31/02/2026,",
                "Fecha inválida en derecha,04172893 | 31/02/2026,2,FECHA,,31/02/2026"), detail());
        assertTrue(Files.readString(report("txt")).matches("(?s).*Fechas inválidas +1 +1\\R.*"));
        assertEquals(List.of("Valor inválido", "Valor inválido", "Igual"),
                new ExcelSource(report("xlsx"), Optional.of("Registros"), 1, true, Optional.empty())
                        .read().rows().stream().map(row -> row.values().get(0)).toList());
    }

    @Test
    @DisplayName("SPEC 111: types must be text or date, one for each column of the key")
    void rejectsInvalidTypes() throws IOException {
        for (List<String> invalid : List.of(
                List.of("[text]", "'key.types' debe tener un tipo por cada columna de la clave: 2."),
                List.of("[]", "'key.types' debe tener un tipo por cada columna de la clave: 2."),
                List.of("[text, date, text]", "'key.types' debe tener un tipo por cada columna de la clave: 2."),
                List.of("[text, amount]", "'key.types' solo admite text y date."),
                List.of("date", "'key.types' debe ser una lista"))) {
            err.reset();
            assertEquals(2, compare(LEFT, RIGHT, ", types: " + invalid.get(0)));
            assertTrue(errors().contains(invalid.get(1)), errors());
        }
    }

    @Test
    @DisplayName("SPEC 113: spaces around the separators of a date are ignored")
    void ignoresSpacesInDates() throws IOException {
        String expected = HEADER + "01,2026-03-05,10\n02,2026-03-05,10\n03,2026-03-05,10\n";

        assertEquals(0, compare(HEADER + "01,2026 - 03 - 05,10\n02,05 / 03 / 2026,10\n03,2026 -03- 05 10:30,10\n",
                expected, TYPES), errors());
        // A space is not a separator.
        assertEquals(1, compare(HEADER + "01,2026 03 05,10\n", HEADER + "01,2026-03-05,10\n", TYPES), errors());
    }

    private int compare(String left, String right, String types) throws IOException {
        return compare(left, right, types, "");
    }

    /** Each comparison writes its report in a new folder. */
    private int compare(String left, String right, String types, String leftOption) throws IOException {
        tempDir = Files.createTempDirectory(tempDir, "run");
        Files.writeString(tempDir.resolve("left.csv"), left);
        Files.writeString(tempDir.resolve("right.csv"), right);
        Path config = Files.writeString(tempDir.resolve("config.yml"), """
                name: Pagos
                left: {path: "%1$s/left.csv"%3$s}
                right: {path: "%1$s/right.csv"}
                key: {left: [DNI, FECHA], right: [DNI, FECHA]%2$s}
                compare:
                  - {left: MONTO, right: MONTO, type: amount}
                report: {path: "%1$s/reports", excel: true}
                """.formatted(tempDir.toString().replace('\\', '/'), types, leftOption));
        return Main.run(new String[] {config.toString()}, new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
    }

    private Path report(String extension) {
        return tempDir.resolve("reports/" + REPORT_NAME + "." + extension);
    }

    /** Problems found, without the header. */
    private List<String> detail() throws IOException {
        return Files.readString(report("csv")).lines().skip(1).toList();
    }

    private String errors() {
        return err.toString(StandardCharsets.UTF_8);
    }
}
