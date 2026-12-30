package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.data.DataRow;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MainTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-05T14:07:09Z"), ZoneOffset.UTC);
    private static final String REPORT_NAME = "Prueba_1_2_20260305_140709";
    private static final String BASE = """
            DNI,MONTO
            04172893,493.25
            31860427,974.27
            00718294,120.00
            """;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    @Test
    void matchingFilesExitWithZeroAndWriteBothReports() throws IOException {
        assertEquals(0, compare(BASE, BASE));

        assertTrue(text(out).contains("Resultado: CUADRA"), text(out));
        assertEquals("", text(err));
        assertEquals(List.of("tipo,clave,fila,columna,valor_izquierdo,valor_derecho"), detail());
        assertTrue(summary().contains("Resultado: CUADRA"));
    }

    @Test
    void everyProblemIsInTheDetail() throws IOException {
        int exitCode = compare("""
                DNI,MONTO
                04172893,493.25
                31860427,974.27
                00718294,120.00
                41936027,1.00
                41936027,2.00
                """, """
                DNI,MONTO
                04172893,493.52
                00718294,ABC
                07773312,10.00
                ,5.00
                """);

        assertEquals(1, exitCode);
        assertEquals(List.of(
                "tipo,clave,fila,columna,valor_izquierdo,valor_derecho",
                "Solo en izquierda,31860427,3,,,",
                "Solo en derecha,07773312,4,,,",
                "Diferencia,04172893,,MONTO,493.25,493.52",
                "Clave duplicada en izquierda,41936027,\"5, 6\",,,",
                "Clave vacía en derecha,,5,,,",
                "Monto inválido en derecha,00718294,3,MONTO,,ABC"), detail());
    }

    @Test
    @DisplayName("SPEC 16: the summary shows the count and sum calculated by hand")
    void summaryShowsTotalsWithoutKeys() throws IOException {
        // 493.25 + 974.27 + 120.00 = 1587.52; the right file adds 310.90 = 1898.42
        assertEquals(1, compare(BASE, BASE + "41936027,310.90\n"));

        String summary = summary();
        assertTrue(summary.matches("(?s).*Registros +3 +4\\R.*"), summary);
        assertTrue(summary.matches("(?s).*Suma de montos +1587\\.52 +1898\\.42\\R.*"), summary);
        assertTrue(summary.matches("(?s).*Solo en este lado +0 +1\\R.*"), summary);
        assertTrue(summary.contains("Resultado: NO CUADRA"), summary);
        assertTrue(text(out).contains(summary), text(out));
        assertFalse((text(out)).contains("41936027"), "the console must not show keys");
    }

    @Test
    @DisplayName("SPEC 18: the summary explains that only the totals differ")
    void explainsWhenOnlyAccumulatedDifferencesBreakTotals() throws IOException {
        assertEquals(1, compare(
                "DNI,MONTO\n1,10.000\n2,10.000\n3,10.000\n", "DNI,MONTO\n1,10.004\n2,10.004\n3,10.004\n"));

        assertTrue(summary().contains("las diferencias pequeñas se acumulan"), summary());
    }

    @Test
    @DisplayName("SPEC 63: several totals that match are shown one per line, with the numbers aligned")
    void showsOneLinePerTotal() throws IOException {
        assertEquals(0, compareLoans("1,100.00,5.00,1.00\n2,50.00,2.50,1.00\n"), text(err));

        assertTrue(summary().matches("(?s).*Suma de CAPITAL +150\\.00 +150\\.00\\R"
                + "Suma de INTERES +7\\.50 +7\\.50\\RSuma de SEGURO DE DESGRAVAMEN +2\\.00 +2\\.00\\R.*"), summary());
        assertFalse(summary().contains("Suma de montos"), summary());
        assertEquals(1, summary().lines().filter(line -> line.matches("(Registros|Suma de|Claves v).*"))
                .mapToInt(String::length).distinct().count(), summary());
    }

    @Test
    @DisplayName("SPEC 64: if a single total differs, the note names its column")
    void namesTheTotalThatDiffers() throws IOException {
        assertEquals(1, compareLoans("1,100.00,5.00,1.00\n2,50.00,2.75,1.00\n"), text(err));

        assertTrue(summary().contains("Nota sobre INTERES: los totales no coinciden"), summary());
        assertFalse(summary().contains("Nota sobre CAPITAL"), summary());
        assertFalse(summary().contains("Nota sobre SEGURO"), summary());
        assertTrue(summary().contains("Resultado: NO CUADRA"), summary());
    }

    private int compareLoans(String right) throws IOException {
        String header = "DNI,CAPITAL,INTERES,SEGURO DE DESGRAVAMEN\n";
        write("left.csv", header + "1,100.00,5.00,1.00\n2,50.00,2.50,1.00\n");
        write("right.csv", header + right);
        return run(write("config.yml", config().replaceAll("(?s)compare:.*?report:", """
                totals:
                  - {left: CAPITAL, right: CAPITAL}
                  - {left: INTERES, right: INTERES}
                  - {left: SEGURO DE DESGRAVAMEN, right: SEGURO DE DESGRAVAMEN}
                report:""")).toString());
    }

    @Test
    @DisplayName("SPEC 67: the Excel result is only written when it is asked for")
    void writesExcelOnlyWhenAsked() throws IOException {
        assertEquals(0, compareWithExcel("false"), text(err));
        assertFalse(Files.exists(excelReport()));
        assertFalse(text(out).contains("xlsx"), text(out));

        Files.delete(tempDir.resolve("reports/" + REPORT_NAME + ".csv"));
        Files.delete(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
        assertEquals(0, compareWithExcel("true"), text(err));
        assertTrue(Files.size(excelReport()) > 0);
        assertTrue(text(out).contains("Reporte: " + excelReport()), text(out));
        assertTrue(text(out).contains("Aviso: el archivo .xlsx contiene datos de todos los registros"), text(out));
    }

    @Test
    @DisplayName("SPEC 73: an existing Excel result is never overwritten")
    void neverOverwritesExcel() throws IOException {
        Files.createDirectories(tempDir.resolve("reports"));
        Files.writeString(excelReport(), "evidencia anterior");

        assertEquals(2, compareWithExcel("true"));

        assertTrue(text(err).contains("ya existe"), text(err));
        assertEquals("evidencia anterior", Files.readString(excelReport()));
    }

    @Test
    @DisplayName("SPEC 74: 100 000 records fit in the Excel result")
    void writesLargeExcel() throws IOException {
        StringBuilder rows = new StringBuilder("DNI,MONTO\n");
        for (int i = 0; i < 100_000; i++) {
            rows.append(String.format("%08d,%d.25%n", i, i));
        }
        write("left.csv", rows.toString());
        write("right.csv", rows.toString().replace("00099999,99999.25", "00099999,1.00"));

        assertEquals(1, run(write("config.yml", config() + "  excel: true\n").toString()), text(err));

        List<DataRow> records = new ExcelSource(excelReport(), Optional.of("Registros"), 1, true, Optional.empty())
                .read().rows();
        assertEquals(100_000, records.size());
        assertEquals(List.of("Diferencia", "00099999"), records.get(0).values().subList(0, 2));
        assertEquals(List.of("Igual", "00099998"), records.get(99_999).values().subList(0, 2));
    }

    private int compareWithExcel(String value) throws IOException {
        write("left.csv", BASE);
        write("right.csv", BASE);
        return run(write("config.yml", config() + "  excel: " + value + "\n").toString());
    }

    private Path excelReport() {
        return tempDir.resolve("reports").resolve(REPORT_NAME + ".xlsx");
    }

    private static final String IRREGULAR = """
            Reporte de cuotas

            DNI,MONTO
            TOTAL GENERAL,,3 registros,1587.52

            04172893,493.25
            Subtotal
            ,
            31860427,974.27
            00718294,120.00

            Nota: generado el 05/03/2026, con datos inventados, para QA
            TOTAL,1587.52
            """;
    private static final String IRREGULAR_OPTIONS =
            "  firstRow: 3\n  skipRows: [\"TOTAL GENERAL\", \"SUBTOTAL\", \"Nota\"]\n  totalLabel: \"TOTAL\"\n";

    @Test
    @DisplayName("SPEC 76: only the records of an irregular CSV are compared, with their real row")
    void comparesIrregularCsv() throws IOException {
        assertEquals(0, compareWithLeftOptions(IRREGULAR, IRREGULAR_OPTIONS), text(err));
        assertTrue(summary().matches("(?s).*Filas ignoradas +6 +0\\R.*"), summary());

        clearReports();
        assertEquals(1, compareWithLeftOptions(
                IRREGULAR.replace("00718294,120.00", "00718294,120.00\n45900817,1.00"), IRREGULAR_OPTIONS));
        assertEquals("Solo en izquierda,45900817,11,,,", detail().get(1));
    }

    @Test
    @DisplayName("SPEC 77: without those options an irregular CSV never matches")
    void neverMatchesIrregularCsvWithoutOptions() throws IOException {
        assertEquals(2, compareWithLeftOptions(IRREGULAR, ""));
        assertEquals(2, compareWithLeftOptions(IRREGULAR, "  firstRow: 3\n"));

        // Here the extra rows have the same number of values as a record.
        assertEquals(1, compareWithLeftOptions(BASE + "SUBTOTAL,1587.52\n", ""));
        assertEquals("Solo en izquierda,SUBTOTAL,5,,,", detail().get(1));
    }

    @Test
    @DisplayName("SPEC 78: a record with a missing value is still an error when other rows are skipped")
    void failsWhenRecordOfIrregularCsvIsIncomplete() throws IOException {
        assertEquals(2, compareWithLeftOptions(IRREGULAR.replace("31860427,974.27", "31860427"), IRREGULAR_OPTIONS));

        assertTrue(text(err).contains("La fila 9 del archivo") && text(err).contains("left.csv"), text(err));
    }

    @Test
    void failsWhenCsvTableStartsInAnEmptyRow() throws IOException {
        assertEquals(2, compareWithLeftOptions(IRREGULAR, "  firstRow: 2\n"));
        assertEquals(2, compareWithLeftOptions(IRREGULAR, "  firstRow: 90\n"));

        assertTrue(text(err).contains("La fila 2 del archivo") && text(err).contains("La fila 90 del archivo"),
                text(err));
    }

    private int compareWithLeftOptions(String left, String options) throws IOException {
        write("left.csv", left);
        write("right.csv", BASE);
        return run(write("config.yml", config().replace("right:\n  path", options + "right:\n  path")).toString());
    }

    private void clearReports() throws IOException {
        Files.delete(tempDir.resolve("reports/" + REPORT_NAME + ".csv"));
        Files.delete(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
    }

    @Test
    @DisplayName("SPEC 91: equivalent values are equal and counted; without the option they are a difference")
    void acceptsEquivalentValues() throws IOException {
        String left = "DNI,ESTADO\n1,VIGENTE\n2,CANCELADO\n3,VIG\n4,OTRO\n";
        String right = "DNI,ESTADO\n1,VIG\n2,C\n3,VIG\n4,OTRO\n";

        assertEquals(0, compareStatus(left, right, "    equivalents: [[VIGENTE, VIG], [CANCELADO, CAN, C]]\n"),
                text(err));
        assertTrue(summary().matches("(?s).*Valores equivalentes +2\\R.*Resultado: CUADRA\\R"), summary());

        clearReports();
        assertEquals(1, compareStatus(left, right, ""));
        assertFalse(summary().contains("Valores equivalentes"), summary());
        assertEquals(List.of("Diferencia,1,,ESTADO,VIGENTE,VIG", "Diferencia,2,,ESTADO,CANCELADO,C"),
                detail().subList(1, detail().size()));
    }

    @Test
    @DisplayName("SPEC 92: values of another group, out of the groups or in lower case are still a difference")
    void otherValuesAreStillDifferent() throws IOException {
        int exitCode = compareStatus("DNI,ESTADO\n1,VIGENTE\n2,VIGENTE\n3,Vig\n4,\n",
                "DNI,ESTADO\n1,C\n2,OTRO\n3,VIG\n4,VIG\n",
                "    equivalents: [[VIGENTE, VIG], [CANCELADO, C]]\n");

        assertEquals(1, exitCode);
        assertEquals(List.of("Diferencia,1,,ESTADO,VIGENTE,C", "Diferencia,2,,ESTADO,VIGENTE,OTRO",
                "Diferencia,3,,ESTADO,Vig,VIG", "Diferencia,4,,ESTADO,,VIG"), detail().subList(1, detail().size()));
        assertTrue(summary().matches("(?s).*Valores equivalentes +0\\R.*"), summary());
    }

    private int compareStatus(String left, String right, String equivalents) throws IOException {
        write("left.csv", left);
        write("right.csv", right);
        return run(write("config.yml", config().replaceAll("(?s)compare:.*?report:",
                "compare:\n  - left: ESTADO\n    right: ESTADO\n    type: text\n" + equivalents + "report:"))
                .toString());
    }

    @Test
    void explainsWhenTotalColumnIsNotCompared() throws IOException {
        String config = config().replaceAll("(?s)compare:.*?totals:", "totals:");
        write("left.csv", BASE);
        write("right.csv", BASE.replace("974.27", "947.27"));

        assertEquals(1, run(write("config.yml", config).toString()));

        assertTrue(summary().contains("no está en 'compare'"), summary());
    }

    @Test
    @DisplayName("SPEC 14: a semicolon delimiter set in the YAML is used for that file only")
    void usesSemicolonDelimiterFromConfig() throws IOException {
        write("left.csv", BASE.replace(',', ';'));
        write("right.csv", BASE);
        String config = config().replace("left.csv\"", "left.csv\"\n  delimiter: \";\"");

        int exitCode = run(write("config.yml", config).toString());

        assertEquals("", text(err));
        assertEquals(0, exitCode);
        assertTrue(summary().matches("(?s).*Registros +3 +3\\R.*"), summary());
        assertTrue(summary().matches("(?s).*Suma de montos +1587\\.52 +1587\\.52\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 47: thousandsSeparator set in the YAML is used to compare and to add up")
    void usesThousandsSeparatorFromConfig() throws IOException {
        write("left.csv", "DNI,MONTO\n04172893,\"1,200.35\"\n31860427,974.27\n");
        write("right.csv", "DNI,MONTO\n04172893,1200.35\n31860427,974.27\n");
        String config = config().replace("left.csv\"", "left.csv\"\n  thousandsSeparator: \",\"");

        assertEquals(0, run(write("config.yml", config).toString()), text(err));

        // 1200.35 + 974.27 = 2174.62
        assertTrue(summary().matches("(?s).*Suma de montos +2174\\.62 +2174\\.62\\R.*"), summary());
        assertTrue(summary().contains("left.csv"), summary());
    }

    @Test
    @DisplayName("SPEC 49 to 51: dates are compared with the format of each side and reported")
    void comparesDatesFromConfig() throws IOException {
        write("left.csv", "DNI,FECHA\n04172893,03/05/2026\n31860427,03/06/2026\n00718294,02/31/2026\n");
        write("right.csv", "DNI,FECHA\n04172893,2026-03-05\n31860427,07/03/2026\n00718294,28/02/2026\n");
        String config = config().replaceAll("(?s)compare:.*?report:",
                        "compare:\n  - {left: FECHA, right: FECHA, type: date}\nreport:")
                .replace("left.csv\"", "left.csv\"\n  dateFormat: \"MM/dd/yyyy\"");

        assertEquals(1, run(write("config.yml", config).toString()), text(err));

        assertEquals(List.of(
                "tipo,clave,fila,columna,valor_izquierdo,valor_derecho",
                "Diferencia,31860427,,FECHA,03/06/2026,07/03/2026",
                "Fecha inválida en izquierda,00718294,4,FECHA,02/31/2026,"), detail());
        assertTrue(summary().matches("(?s).*Fechas inválidas +1 +0\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 25: an AS/400 file matches the same data in a plain CSV")
    void as400FileMatchesPlainFile() throws IOException {
        String as400 = "DNI      , MONTO     ,\r\n"
                + "04172893,     493.25\r\n31860427,     974.27\r\n00718294,     120.00\r\n\032";

        assertEquals(0, compare(BASE, as400), text(err));
        assertTrue(summary().matches("(?s).*Registros +3 +3\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 11: a missing column exits with 2")
    void missingColumnExitsWithTwo() throws IOException {
        assertEquals(2, compare(BASE, BASE.replace("MONTO", "CUOTA")));

        assertTrue(text(err).startsWith("ERROR: La columna 'MONTO' no existe"), text(err));
        assertFalse(Files.exists(tempDir.resolve("reports")));
    }

    @Test
    @DisplayName("SPEC 12: a missing file exits with 2")
    void missingFileExitsWithTwo() throws IOException {
        write("left.csv", BASE);

        assertEquals(2, run(write("config.yml", config()).toString()));

        assertTrue(text(err).startsWith("ERROR: No se encontró el archivo:"), text(err));
    }

    @Test
    @DisplayName("SPEC 19: two files without records exit with 2 instead of matching")
    void filesWithoutRecordsExitWithTwo() throws IOException {
        assertEquals(2, compare("DNI,MONTO\n", "DNI,MONTO\n\n"));

        assertTrue(text(err).startsWith("ERROR: No hay registros para comparar"), text(err));
        assertFalse(text(out).contains("CUADRA"), text(out));
        assertFalse(Files.exists(tempDir.resolve("reports")));
    }

    @Test
    void onlyOneFileWithoutRecordsDoesNotMatch() throws IOException {
        assertEquals(1, compare(BASE, "DNI,MONTO\n"));

        assertTrue(summary().contains("Resultado: NO CUADRA"), summary());
    }

    @ParameterizedTest
    @DisplayName("SPEC 33 to 37 and 39: query errors exit with 2 and write no reports")
    @CsvSource(delimiter = '|', textBlock = """
            passwordEnv: COMPARADOR_NO_EXISTE | SELECT 1 AS DNI       | variable de entorno COMPARADOR_NO_EXISTE
            password: secreto                 | SELECT 1 AS DNI       | 'right.password' no está permitido
            user: qa                          | DELETE FROM CUOTAS    | no se ejecutó
            user: qa                          | SELECT * FROM NOTABLE | Error al ejecutar la query
            url: "jdbc:noexiste:base"         | SELECT 1 AS DNI       | No se pudo conectar
            queryFile: "no-existe.sql"        | SELECT 1 AS DNI       | No se encontró el archivo de la query
            """)
    void queryErrorsExitWithTwo(String option, String sql, String expected) throws IOException {
        write("left.csv", BASE);
        String folder = tempDir.toString().replace('\\', '/');
        String source = "right:\n  type: query\n";
        if (!option.startsWith("url")) {
            source += "  url: \"jdbc:h2:mem:\"\n";
        }
        if (!option.startsWith("queryFile")) {
            source += "  queryFile: \"" + write("query.sql", sql).toString().replace('\\', '/') + "\"\n";
        }
        String config = config().replace("right:\n  path: \"" + folder + "/right.csv\"\n",
                source + "  " + option + "\n");

        assertEquals(2, run(write("config.yml", config).toString()));

        assertTrue(text(err).startsWith("ERROR: ") && text(err).contains(expected), text(err));
        assertFalse(text(err).contains("secreto"), text(err));
        assertFalse(Files.exists(tempDir.resolve("reports")));
    }

    @Test
    void wrongArgumentsExitWithTwo() {
        assertEquals(2, run());
        assertEquals(2, run("a.yml", "b.yml"));
        assertTrue(text(err).contains("Uso: java -jar comparador.jar"), text(err));
    }

    @Test
    void doesNotOverwriteAnEarlierReport() throws IOException {
        assertEquals(0, compare(BASE, BASE));

        assertEquals(2, compare(BASE, BASE + "41936027,310.90\n"));

        assertTrue(text(err).contains("ya existe"), text(err));
        assertTrue(summary().contains("Resultado: CUADRA"));
    }

    private int compare(String left, String right) throws IOException {
        write("left.csv", left);
        write("right.csv", right);
        return run(write("config.yml", config()).toString());
    }

    private String config() {
        String folder = tempDir.toString().replace('\\', '/');
        return """
                name: "Prueba 1/2"
                left:
                  path: "%1$s/left.csv"
                right:
                  path: "%1$s/right.csv"
                key:
                  left: ["DNI"]
                  right: ["DNI"]
                compare:
                  - left: "MONTO"
                    right: "MONTO"
                    type: amount
                totals:
                  left: "MONTO"
                  right: "MONTO"
                report:
                  path: "%1$s/reports"
                """.formatted(folder);
    }

    private int run(String... args) {
        return Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
    }

    private List<String> detail() throws IOException {
        String content = Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".csv"));
        assertTrue(content.startsWith("\uFEFF"), "Excel needs the byte order mark");
        return content.substring(1).lines().toList();
    }

    private String summary() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(tempDir.resolve(name), content);
    }

    private static String text(ByteArrayOutputStream stream) {
        return stream.toString(StandardCharsets.UTF_8);
    }
}
