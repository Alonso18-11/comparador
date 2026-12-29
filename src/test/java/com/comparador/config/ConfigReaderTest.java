package com.comparador.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.csv.CsvSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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

    private final ConfigReader reader = new ConfigReader();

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
        assertEquals(Optional.of(new TotalColumns("MONTO", "CUOTA")), config.totals());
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
        assertEquals(Optional.empty(), config.totals());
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
