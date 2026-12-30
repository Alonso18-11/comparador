package com.comparador.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ColumnRule.Type;
import com.comparador.compare.TotalColumns;
import com.comparador.csv.CsvSource;
import com.comparador.data.FormattedSource;
import com.comparador.data.TableSource;
import com.comparador.data.ValueFormat;
import com.comparador.excel.ExcelSource;
import com.comparador.query.QuerySource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigWriterTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 135: every option is read again as it was")
    void keepsEveryOption() {
        ComparisonConfig config = new ComparisonConfig(
                "Pagos: \"enero\" #1",
                new FormattedSource(new CsvSource(tempDir.resolve("año 1.csv"), '\t', Charset.forName("windows-1252"),
                        false, 3, Optional.of("TOTAL"), List.of("SUBTOTAL", "Nota: 'x'")),
                        new ValueFormat(true, "M/d/yyyy")),
                new ExcelSource(tempDir.resolve("b.xlsx"), Optional.of("Hoja #1"), 2, false, Optional.of("SUMA"),
                        List.of("Página")),
                List.of("1", "2"), List.of("DNI", "FECHA\nPAGO"), List.of(Type.TEXT, Type.DATE),
                List.of(ColumnRule.amount("3", "MONTO", new BigDecimal("0.050")),
                        ColumnRule.text("4", "C:\\EST", List.of(List.of("PAGADO", "PAG", "P"), List.of("01", "1"))),
                        ColumnRule.date("5", "\u0007\uFEFFVENC")),
                List.of(new TotalColumns("3", "MONTO"), new TotalColumns("6", "OTRO")),
                tempDir.resolve("salida"), true);

        assertEquals(config, writeAndRead(config));
    }

    @Test
    void keepsSeveralSheetsAndMissingParts() {
        for (List<String> sheets : List.of(List.of("Enero", "Febrero"), List.of("*"))) {
            ComparisonConfig config = config(new ExcelSource(tempDir.resolve("a.xlsx"), Optional.empty(), 1, true,
                    Optional.empty(), List.of(), sheets), tempDir);
            assertEquals(config, writeAndRead(config));
        }
    }

    @Test
    void writesCompletePaths() {
        ComparisonConfig read = writeAndRead(config(CsvSource.withDefaults(Path.of("a.csv")), Path.of("reports")));

        assertEquals(Path.of("a.csv").toAbsolutePath(), ((CsvSource) read.left()).path());
        // Next to the configuration, not in the folder where the program was opened.
        assertEquals(tempDir.resolve("reports").toAbsolutePath(), read.reportDirectory());
    }

    @Test
    void writesCommentsInOneLine() throws IOException {
        Path file = tempDir.resolve("c.yml");
        ComparisonConfig config = config(CsvSource.withDefaults(tempDir.resolve("a.csv")), tempDir);
        new ConfigWriter().write(file, config, List.of("Las fechas\nname: otra"));

        assertEquals("# Las fechas name: otra", Files.readAllLines(file).get(0));
        assertEquals(config, new ConfigReader().read(file));
    }

    @Test
    @DisplayName("SPEC 136: an existing file is not replaced")
    void neverReplaces() throws IOException {
        Path file = Files.writeString(tempDir.resolve("c.yml"), "mío");
        ComparatorException error = assertThrows(ComparatorException.class, () -> new ConfigWriter()
                .write(file, config(CsvSource.withDefaults(Path.of("a.csv")), tempDir), List.of()));

        assertTrue(error.getMessage().contains("ya existe"), error.getMessage());
        assertEquals("mío", Files.readString(file));
    }

    @Test
    void doesNotWriteQueries() {
        Path file = tempDir.resolve("c.yml");
        assertThrows(IllegalArgumentException.class, () -> new ConfigWriter().write(file,
                config(new QuerySource("jdbc:h2:mem:x", null, "clave", Path.of("q.sql")), tempDir), List.of()));
        assertTrue(Files.notExists(file));
    }

    private ComparisonConfig config(TableSource left, Path reports) {
        return new ComparisonConfig("Prueba", left, CsvSource.withDefaults(tempDir.resolve("b.csv")),
                List.of("DNI"), List.of("DNI"), List.of(), List.of(), reports);
    }

    private ComparisonConfig writeAndRead(ComparisonConfig config) {
        Path file = tempDir.resolve("config-" + System.nanoTime() + ".yml");
        new ConfigWriter().write(file, config, List.of());
        return new ConfigReader().read(file);
    }
}
