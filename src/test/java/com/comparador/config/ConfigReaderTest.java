package com.comparador.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.csv.CsvSource;
import com.comparador.data.FormattedSource;
import com.comparador.data.ValueFormat;
import com.comparador.excel.ExcelSource;
import com.comparador.query.QuerySource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ConfigReaderTest {

    private static final Path FULL = Path.of("src", "test", "resources", "config", "full.yml");
    private static final String MINIMAL = """
            name: Prueba
            left:
              path: left.csv
            right:
              path: right.csv
            key:
              left: [DNI]
              right: [DNI]
            report:
              path: reports/
            """;

    private static final String QUERY = MINIMAL.replace("  path: right.csv", """
              type: query
              url: "jdbc:h2:mem:practica;MODE=DB2"
              user: qa
              passwordEnv: DB_PASSWORD
              queryFile: cuotas.sql""".indent(2).stripTrailing());

    private final ConfigReader reader = new ConfigReader(Map.of("DB_PASSWORD", "clave-inventada")::get);

    @TempDir
    Path tempDir;

    @Test
    void readsEveryOption() {
        ComparisonConfig config = reader.read(FULL);

        assertEquals("Base contra otros nombres", config.name());
        assertEquals(new CsvSource(Path.of("src/test/resources/csv/base.csv"), ',', StandardCharsets.UTF_8, true),
                config.left());
        assertEquals(List.of("DNI"), config.leftKey());
        assertEquals(List.of("DOCUMENTO"), config.rightKey());
        assertEquals(List.of(ColumnRule.amount("MONTO", "CUOTA", new BigDecimal("0.05"))), config.rules());
        assertEquals(List.of(new TotalColumns("MONTO", "CUOTA")), config.totals());
        assertEquals(Path.of("reports"), config.reportDirectory());
    }

    @Test
    void usesDefaultsForOptionalValues() throws IOException {
        ComparisonConfig config = reader.read(write(MINIMAL + """
                compare:
                  - {left: MONTO, right: MONTO, type: amount}
                """));

        assertEquals(CsvSource.withDefaults(Path.of("left.csv")), config.left());
        assertEquals(List.of(ColumnRule.amount("MONTO", "MONTO", new BigDecimal("0.01"))), config.rules());
        assertEquals(List.of(), config.totals());
        assertEquals(List.of(), reader.read(write(MINIMAL)).rules());
    }

    @Test
    void readsCustomFileFormat() throws IOException {
        ComparisonConfig config = reader.read(write(MINIMAL.replace("  path: left.csv",
                "  path: left.csv\n  delimiter: \"\\t\"\n  encoding: windows-1252\n  header: false")));

        assertEquals(new CsvSource(Path.of("left.csv"), '\t', Charset.forName("windows-1252"), false),
                config.left());
    }

    @Test
    void keepsColumnNamesAsText() throws IOException {
        assertEquals(List.of("01", "2"), reader.read(write(MINIMAL
                .replace("left: [DNI]", "left: [01, 2]")
                .replace("right: [DNI]", "right: [1, 2]"))).leftKey());
    }

    @Test
    void runsTheConfiguredComparison() {
        assertTrue(new FileComparison().run(reader.read(FULL)).matches());
    }

    @ParameterizedTest
    @DisplayName("SPEC 11: a configured column that does not exist is an error that names file and column")
    @MethodSource("missingColumns")
    void failsWhenConfiguredColumnDoesNotExist(String original, String changed) throws IOException {
        ComparisonConfig config = reader.read(write(Files.readString(FULL)
                .replace("\r\n", "\n").replace(original, changed)));

        String message = assertThrows(ComparatorException.class, () -> new FileComparison().run(config))
                .getMessage();

        assertTrue(message.startsWith("La columna 'NO_EXISTE' no existe en el archivo"), message);
    }

    static List<Arguments> missingColumns() {
        return List.of(
                Arguments.of("left: [\"DNI\"]", "left: [NO_EXISTE]"),
                Arguments.of("right: \"CUOTA\"\n    type", "right: NO_EXISTE\n    type"),
                Arguments.of("totals:\n  left: \"MONTO\"", "totals:\n  left: NO_EXISTE"));
    }

    @ParameterizedTest
    @DisplayName("SPEC 23: an unknown option or an invalid value is an error that names it")
    @MethodSource("invalidConfigs")
    void explainsInvalidConfig(String original, String changed, String expected) throws IOException {
        assertTrue(MINIMAL.contains(original), original);
        Path file = write(MINIMAL.replace(original, changed));

        String message = errorFor(file);

        assertTrue(message.contains(expected), message);
    }

    static List<Arguments> invalidConfigs() {
        String report = "report:\n";
        return List.of(
                Arguments.of("name: Prueba\n", "", "'name' es obligatorio"),
                Arguments.of("  path: left.csv", "  header: true", "'left.path' es obligatorio"),
                Arguments.of("right:\n  path: right.csv\n", "", "'right' es obligatorio"),
                Arguments.of("  left: [DNI]\n", "", "'key.left' es obligatorio"),
                Arguments.of("left: [DNI]", "left: DNI", "'key.left' debe ser una lista"),
                Arguments.of("left: [DNI]", "left: [DNI, No]", "'key' debe tener la misma cantidad"),
                Arguments.of("report:\n  path: reports/\n", "", "'report' es obligatorio"),
                Arguments.of("path: left.csv", "path: left.csv\n  separador: x", "'left.separador' no es una opción"),
                Arguments.of("path: left.csv", "path: left.csv\n  delimiter: \"||\"", "'left.delimiter' debe ser"),
                Arguments.of("path: left.csv", "path: left.csv\n  encoding: UTF-99", "'left.encoding' no es"),
                Arguments.of("path: left.csv", "path: left.csv\n  header: si", "'left.header' debe ser true o false"),
                Arguments.of("path: left.csv", "path: \"C:\\datos\\left.csv\"", "no es un YAML válido (línea 3)"),
                Arguments.of("name: Prueba", "name: Prueba\nname: Otra", "no es un YAML válido (línea 2)"),
                Arguments.of(report, "compare:\n  - {left: M, right: M}\n" + report,
                        "'compare[1].type' es obligatorio"),
                Arguments.of(report, "compare:\n  - {left: M, right: M, type: number}\n" + report,
                        "'compare[1].type' debe ser amount o text"),
                Arguments.of(report, "compare:\n  - {left: M, right: M, type: amount, tolerance: -1}\n" + report,
                        "'compare[1].tolerance' debe ser un número"),
                Arguments.of(report, "compare:\n  - {left: M, right: M, type: text, tolerance: 1}\n" + report,
                        "'compare[1].tolerance' solo se puede usar"),
                Arguments.of(report, "totals:\n  left: M\n" + report, "'totals.right' es obligatorio"));
    }

    @Test
    void readsQuerySourceWithPasswordFromEnvironment() throws IOException {
        assertEquals(new QuerySource("jdbc:h2:mem:practica;MODE=DB2", "qa", "clave-inventada", Path.of("cuotas.sql")),
                reader.read(write(QUERY)).right());
    }

    @Test
    void userAndPasswordAreOptionalInQuery() throws IOException {
        Path file = write(QUERY.replace("  user: qa\n", "").replace("  passwordEnv: DB_PASSWORD\n", ""));

        assertEquals(new QuerySource("jdbc:h2:mem:practica;MODE=DB2", null, null, Path.of("cuotas.sql")),
                reader.read(file).right());
    }

    @Test
    void acceptsExplicitCsvType() throws IOException {
        assertEquals(CsvSource.withDefaults(Path.of("left.csv")),
                reader.read(write(MINIMAL.replace("path: left.csv", "type: csv\n  path: left.csv"))).left());
    }

    @Test
    void readsThousandsSeparatorOfAnySource() throws IOException {
        ComparisonConfig config = reader.read(write(QUERY
                .replace("path: left.csv", "path: left.csv\n  thousandsSeparator: \",\"")
                .replace("user: qa", "user: qa\n  thousandsSeparator: \",\"")));

        assertEquals(new FormattedSource(CsvSource.withDefaults(Path.of("left.csv")), new ValueFormat(true)),
                config.left());
        assertEquals(new FormattedSource(new QuerySource("jdbc:h2:mem:practica;MODE=DB2", "qa", "clave-inventada",
                Path.of("cuotas.sql")), new ValueFormat(true)), config.right());
    }

    @Test
    void readsExcelReportOption() throws IOException {
        assertFalse(reader.read(write(MINIMAL)).excelReport());
        assertFalse(reader.read(write(withExcel("false"))).excelReport());
        assertTrue(reader.read(write(withExcel("true"))).excelReport());
        assertTrue(errorFor(write(withExcel("si"))).contains("'report.excel' debe ser true o false"));
    }

    private static String withExcel(String value) {
        return MINIMAL.replaceFirst("(?m)^( +)path: (.*)\\R?\\z", "$1path: $2\n$1excel: " + value + "\n");
    }

    @Test
    @DisplayName("SPEC 79: the rows of a query are chosen in its SQL, not in the configuration")
    void rejectsRowOptionsInQuery() throws IOException {
        for (String option : List.of("firstRow: 3", "skipRows: [\"SUBTOTAL\"]", "totalLabel: \"TOTAL\"")) {
            String message = errorFor(write(QUERY.replaceFirst("( +)type: query", "$1type: query\n$1" + option)));

            assertTrue(message.contains(option.substring(0, option.indexOf(':')) + "' no es una opción válida"),
                    message);
        }
    }

    @Test
    void readsEquivalents() throws IOException {
        ColumnRule rule = reader.read(write(MINIMAL + """
                compare:
                  - left: ESTADO
                    right: EST
                    type: text
                    equivalents:
                      - [VIGENTE, " VIG "]
                      - [CANCELADO, 01, C]
                """)).rules().get(0);

        assertEquals(List.of(List.of("VIGENTE", "VIG"), List.of("CANCELADO", "01", "C")), rule.equivalents());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource(delimiter = '|', value = {
        "text   | [[A, B], [C, A]] | tiene un valor repetido: A",
        "text   | [[A, A]]         | tiene un valor repetido: A",
        "text   | [[A, B], [C]]    | tiene un grupo con menos de dos valores",
        "text   | [A, B]           | debe ser una lista de grupos",
        "text   | [[A, '']]        | contiene un texto vacío",
        "amount | [[A, B]]         | solo se puede usar con type: text",
        "date   | [[A, B]]         | solo se puede usar con type: text"})
    @DisplayName("SPEC 93: invalid equivalents are an error")
    void rejectsInvalidEquivalents(String type, String groups, String problem) throws IOException {
        String message = errorFor(write(MINIMAL + "compare:\n  - {left: E, right: E, type: " + type
                + ", equivalents: " + groups + "}\n"));

        assertTrue(message.contains("'compare[1].equivalents' " + problem), message);
    }

    @Test
    void readsSeveralTotals() throws IOException {
        assertEquals(List.of(new TotalColumns("CAPITAL", "CAP"), new TotalColumns("INTERES", "INTERES")),
                reader.read(write(MINIMAL + """
                        totals:
                          - {left: CAPITAL, right: CAP}
                          - {left: INTERES, right: INTERES}
                        """)).totals());
    }

    @Test
    @DisplayName("SPEC 66: a repeated or incomplete pair of totals is an error")
    void rejectsRepeatedOrIncompleteTotals() throws IOException {
        assertTrue(errorFor(write(MINIMAL + "totals:\n  - {left: A, right: A}\n  - {left: A, right: A}\n"))
                .contains("'totals' tiene columnas repetidas"));
        assertTrue(errorFor(write(MINIMAL + "totals:\n  - {left: A, right: A}\n  - {left: B}\n"))
                .contains("'totals[2].right' es obligatorio"));
    }

    @Test
    void readsExcelSource() throws IOException {
        ComparisonConfig config = reader.read(write(MINIMAL
                .replace("path: left.csv", "type: excel\n  path: left.xlsx")
                .replace("path: right.csv", """
                        type: excel
                          path: right.xlsx
                          sheet: Cuotas 2026
                          firstRow: 3
                          header: false
                          totalLabel: TOTAL
                          skipRows: [SUBTOTAL, "Generado el"]
                          thousandsSeparator: ","\
                        """)));

        assertEquals(ExcelSource.withDefaults(Path.of("left.xlsx")), config.left());
        assertEquals(new FormattedSource(new ExcelSource(Path.of("right.xlsx"), Optional.of("Cuotas 2026"), 3, false,
                Optional.of("TOTAL"), List.of("SUBTOTAL", "Generado el")), new ValueFormat(true)), config.right());
        assertEquals("right.xlsx (hoja Cuotas 2026)", config.right().label());
    }

    @ParameterizedTest
    @ValueSource(strings = {"firstRow: 0", "firstRow: -1", "firstRow: 1.5", "firstRow: A3", "header: tal vez",
        "delimiter: x", "skipRows: TOTAL", "skipRows: [TOTAL, \"\"]"})
    void explainsInvalidExcelSource(String option) throws IOException {
        assertTrue(errorFor(write(MINIMAL.replace("path: left.csv", "type: excel\n  path: left.xlsx\n  " + option)))
                .contains("'left." + option.substring(0, option.indexOf(':')) + "' "));
    }

    @Test
    void readsDateColumnAndFormat() throws IOException {
        ComparisonConfig config = reader.read(write(
                MINIMAL.replace("path: left.csv", "path: left.csv\n  dateFormat: MM/dd/yyyy")
                        + "compare:\n  - {left: FECHA, right: FECHA_PAGO, type: date}\n"));

        assertEquals(List.of(ColumnRule.date("FECHA", "FECHA_PAGO")), config.rules());
        assertEquals(new FormattedSource(CsvSource.withDefaults(Path.of("left.csv")),
                new ValueFormat(false, "MM/dd/yyyy")), config.left());
    }

    @ParameterizedTest
    @ValueSource(strings = {"dd/mm/yyyy", "DD/MM/YYYY", "dd/MM/yy", "dd/MM", "yyyy-dd-MM", "fecha", "dMyyyy"})
    void rejectsInvalidDateFormat(String format) throws IOException {
        assertTrue(errorFor(write(MINIMAL.replace("path: left.csv", "path: left.csv\n  dateFormat: " + format)))
                .contains("'left.dateFormat' no es un formato de fecha válido: " + format));
    }

    @Test
    void rejectsToleranceInDates() throws IOException {
        assertTrue(errorFor(write(MINIMAL + "compare:\n  - {left: F, right: F, type: date, tolerance: 1}\n"))
                .contains("solo se puede usar con type: amount"));
    }

    @Test
    void rejectsOtherThousandsSeparators() throws IOException {
        assertTrue(errorFor(write(MINIMAL.replace("path: left.csv", "path: left.csv\n  thousandsSeparator: \".\"")))
                .contains("'left.thousandsSeparator' solo admite la coma"));
    }

    @Test
    @DisplayName("SPEC 33: a missing environment variable is an error that names it")
    void failsWhenPasswordVariableDoesNotExist() throws IOException {
        String message = errorFor(write(QUERY.replace("DB_PASSWORD", "NO_EXISTE")));

        assertTrue(message.contains("'right.passwordEnv' indica la variable de entorno NO_EXISTE"), message);
    }

    @ParameterizedTest
    @DisplayName("SPEC 34: a password written in the YAML is rejected and never shown")
    @MethodSource("configsWithPassword")
    void rejectsPasswordInConfig(String original, String changed, String expected) throws IOException {
        assertTrue(QUERY.contains(original), original);

        String message = errorFor(write(QUERY.replace(original, changed)));

        assertTrue(message.contains(expected), message);
        assertFalse(message.contains("secreto"), message);
    }

    static List<Arguments> configsWithPassword() {
        return List.of(
                Arguments.of("passwordEnv: DB_PASSWORD", "password: secreto-1", "'right.password' no está permitido"),
                Arguments.of("passwordEnv: DB_PASSWORD", "clave: secreto-1", "'right.clave' no es una opción"),
                Arguments.of("passwordEnv: DB_PASSWORD", "passwordEnv: secreto-1", "'right.passwordEnv' debe ser"),
                Arguments.of("MODE=DB2", "Password=secreto", "'right.url' no debe contener la contraseña"),
                Arguments.of("jdbc:h2:mem:practica", "jdbc:otra://qa:secreto@equipo/base",
                        "'right.url' no debe contener la contraseña"));
    }

    @Test
    void explainsInvalidQuerySource() throws IOException {
        assertTrue(errorFor(write(QUERY.replace("type: query", "type: pdf")))
                .contains("'right.type' debe ser csv, query o excel"));
        assertTrue(errorFor(write(QUERY.replace("  queryFile: cuotas.sql\n", "")))
                .contains("'right.queryFile' es obligatorio"));
        assertTrue(errorFor(write(QUERY.replace("user: qa", "delimiter: x")))
                .contains("'right.delimiter' no es una opción válida"));
        assertTrue(errorFor(write(MINIMAL.replace("path: left.csv", "path: left.csv\n  url: x")))
                .contains("'left.url' no es una opción válida"));
    }

    @Test
    void failsWhenConfigFileIsMissingOrEmpty() throws IOException {
        Path missing = tempDir.resolve("no-existe.yml");

        assertEquals("No se encontró el archivo de configuración: " + missing, errorFor(missing));
        assertTrue(errorFor(write("")).contains("el archivo debe contener opciones"));
    }

    private Path write(String content) throws IOException {
        return Files.writeString(tempDir.resolve("config.yml"), content);
    }

    private String errorFor(Path file) {
        return assertThrows(ComparatorException.class, () -> reader.read(file)).getMessage();
    }
}
