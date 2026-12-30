package com.comparador.report;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.TotalColumns;
import com.comparador.config.ComparisonConfig;
import com.comparador.csv.CsvSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExcelReportTest {

    private static final ColumnRule AMOUNT = ColumnRule.amount("MONTO", "IMPORTE", ColumnRule.DEFAULT_TOLERANCE);
    private static final ColumnRule DATE = ColumnRule.date("FECHA", "FECHA");
    private static final ColumnRule NOTE = ColumnRule.text("NOTA", "NOTA");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 68: every record of both sides has its status and rows, with the problems first")
    void listsEveryRecordWithItsStatus() throws IOException {
        List<List<String>> rows = records("""
                DNI,MONTO,FECHA
                01,10.00,05/03/2026
                02,20.00,05/03/2026
                03,30.00,05/03/2026
                04,40.00,05/03/2026
                04,41.00,05/03/2026
                ,50.00,05/03/2026
                06,ABC,05/03/2026
                07,70.00,31/02/2026
                08,80.00,05/03/2026
                """, """
                DNI,IMPORTE,FECHA
                08,80.00,2026-03-05
                02,20.50,05/03/2026
                01,10.00,05/03/2026
                04,40.00,05/03/2026
                06,60.00,06/03/2026
                07,70.00,05/03/2026
                09,90.00,05/03/2026
                """, List.of(), AMOUNT, DATE);

        assertEquals(List.of(
                List.of("Estado", "DNI", "Fila izquierda", "Fila derecha",
                        "MONTO (izquierda)", "IMPORTE (derecha)", "FECHA (izquierda)", "FECHA (derecha)"),
                List.of("Diferencia", "02", "3", "3", "20", "20.5", "05/03/2026", "05/03/2026"),
                List.of("Solo en izquierda", "03", "4", "", "30", "", "05/03/2026", ""),
                List.of("Clave duplicada", "04", "5", "", "40", "", "05/03/2026", ""),
                List.of("Clave duplicada", "04", "6", "", "41", "", "05/03/2026", ""),
                List.of("Clave vacía", "", "7", "", "50", "", "05/03/2026", ""),
                List.of("Valor inválido", "06", "8", "6", "ABC", "60", "05/03/2026", "06/03/2026"),
                List.of("Valor inválido", "07", "9", "7", "70", "70", "31/02/2026", "05/03/2026"),
                List.of("Clave duplicada", "04", "", "5", "", "40", "", "05/03/2026"),
                List.of("Solo en derecha", "09", "", "8", "", "90", "", "05/03/2026"),
                List.of("Igual", "01", "2", "4", "10", "10", "05/03/2026", "05/03/2026"),
                List.of("Igual", "08", "10", "2", "80", "80", "05/03/2026", "2026-03-05")), rows);
    }

    @Test
    @DisplayName("SPEC 69: only the cells that differ or are invalid are highlighted")
    void highlightsOnlyCellsWithProblems() throws IOException {
        try (XSSFWorkbook workbook = write("""
                DNI,MONTO,FECHA
                1,10.00,05/03/2026
                2,20.00,05/03/2026
                3,ABC,05/03/2026
                4,40.00,31/02/2026
                5,,05/03/2026
                """, """
                DNI,IMPORTE,FECHA
                1,10.00,05/03/2026
                2,20.50,05/03/2026
                3,30.00,06/03/2026
                5,50.00,05/03/2026
                """, List.of(), AMOUNT, DATE)) {
            List<String> highlighted = new ArrayList<>();
            for (Row row : workbook.getSheet("Registros")) {
                for (Cell cell : row) {
                    if (cell.getCellStyle().getFillPattern() == FillPatternType.SOLID_FOREGROUND) {
                        highlighted.add(row.getCell(1) + ":" + cell.getColumnIndex());
                    }
                }
            }

            // Columns: 4 and 5 are the amounts, 6 and 7 the dates. Record 4 is only in the left side.
            assertEquals(List.of("2:4", "2:5", "3:4", "3:6", "3:7", "4:6", "5:4", "5:5"), highlighted);
        }
    }

    @Test
    @DisplayName("SPEC 70: identifiers are written as text and amounts as numbers")
    void keepsTypes() throws IOException {
        try (XSSFWorkbook workbook = write("DNI,MONTO\n04172893,1200.35\n1,12345678901234567.89\n2,\n",
                "DNI,IMPORTE\n04172893,1200.350\n1,12345678901234567.89\n2,\n", List.of(), AMOUNT)) {
            XSSFSheet sheet = workbook.getSheet("Registros");

            assertEquals("04172893", sheet.getRow(1).getCell(1).getStringCellValue());
            assertEquals(CellType.NUMERIC, sheet.getRow(1).getCell(4).getCellType());
            assertEquals(1200.35, sheet.getRow(1).getCell(4).getNumericCellValue());
            // It has more digits than Excel can keep in a number.
            assertEquals("12345678901234567.89", sheet.getRow(2).getCell(4).getStringCellValue());
            assertEquals(CellType.BLANK, sheet.getRow(3).getCell(4).getCellType());
        }
    }

    @Test
    @DisplayName("SPEC 71: columns that are not in key or compare are not copied, even if they are added up")
    void leavesOutOtherColumns() throws IOException {
        List<List<String>> rows = records("DNI,NOMBRE,MONTO,INTERES\n1,Persona Inventada,10,7777\n",
                "DNI,NOMBRE,IMPORTE,INTERES\n1,Persona Inventada,10,7777\n",
                List.of(new TotalColumns("INTERES", "INTERES")), AMOUNT);

        assertEquals(List.of("Estado", "DNI", "Fila izquierda", "Fila derecha", "MONTO (izquierda)",
                "IMPORTE (derecha)"), rows.get(0));
        assertFalse(rows.toString().contains("Persona Inventada") || rows.toString().contains("7777"),
                rows.toString());
    }

    @Test
    void invalidAmountInATotalColumnIsNotShownAsEqual() throws IOException {
        List<List<String>> rows = records("DNI,INTERES\n1,ABC\n", "DNI,INTERES\n1,5\n",
                List.of(new TotalColumns("INTERES", "INTERES")));

        assertEquals("Valor inválido", rows.get(1).get(0));
    }

    @Test
    @DisplayName("SPEC 72: a text that starts with = is not a formula")
    void neverWritesFormulas() throws IOException {
        try (XSSFWorkbook workbook = write("DNI,NOTA\n=1+1,=2+2\n", "DNI,NOTA\n=1+1,=2+2\n", List.of(), NOTE)) {
            Row row = workbook.getSheet("Registros").getRow(1);

            for (int column : new int[] {1, 4, 5}) {
                assertEquals(CellType.STRING, row.getCell(column).getCellType());
            }
            assertEquals("=2+2", row.getCell(4).getStringCellValue());
        }
    }

    @Test
    void supportsKeysWithSeveralColumns() throws IOException {
        Path left = Files.writeString(tempDir.resolve("left.csv"), "DNI,CUOTA\n1,2\n");
        Path right = Files.writeString(tempDir.resolve("right.csv"), "DOC,CUOTA\n1,2\n");
        ComparisonConfig config = new ComparisonConfig("Prueba", CsvSource.withDefaults(left),
                CsvSource.withDefaults(right), List.of("DNI", "CUOTA"), List.of("DOC", "CUOTA"), List.of(), List.of(),
                tempDir);

        try (XSSFWorkbook workbook = write(config)) {
            assertEquals(List.of(List.of("Estado", "DNI / DOC", "CUOTA", "Fila izquierda", "Fila derecha"),
                    List.of("Igual", "1", "2", "2", "2")), read(workbook.getSheet("Registros")));
        }
    }

    @Test
    void hasSummaryFilterAndFixedHeader() throws IOException {
        try (XSSFWorkbook workbook = write("DNI,MONTO\n1,10\n", "DNI,IMPORTE\n1,10\n", List.of(), AMOUNT)) {
            List<List<String>> summary = read(workbook.getSheet("Resumen"));
            assertTrue(summary.contains(List.of("Registros", "1", "1")), summary.toString());
            assertTrue(summary.contains(List.of("Resultado: CUADRA")), summary.toString());

            XSSFSheet sheet = workbook.getSheet("Registros");
            assertEquals("A1:F2", sheet.getCTWorksheet().getAutoFilter().getRef());
            assertEquals(1, sheet.getPaneInformation().getHorizontalSplitPosition());
        }
    }

    @Test
    void failsWhenRecordsDoNotFitInASheet() {
        assertDoesNotThrow(() -> ExcelReport.requireSpaceFor(1_048_575));

        assertTrue(assertThrows(ComparatorException.class, () -> ExcelReport.requireSpaceFor(1_048_576))
                .getMessage().contains("una hoja de Excel admite 1048575"));
    }

    private List<List<String>> records(String left, String right, List<TotalColumns> totals, ColumnRule... rules)
            throws IOException {
        try (XSSFWorkbook workbook = write(left, right, totals, rules)) {
            return read(workbook.getSheet("Registros"));
        }
    }

    private XSSFWorkbook write(String left, String right, List<TotalColumns> totals, ColumnRule... rules)
            throws IOException {
        return write(new ComparisonConfig("Prueba",
                CsvSource.withDefaults(Files.writeString(tempDir.resolve("left.csv"), left)),
                CsvSource.withDefaults(Files.writeString(tempDir.resolve("right.csv"), right)),
                List.of("DNI"), List.of("DNI"), List.of(rules), totals, tempDir));
    }

    private XSSFWorkbook write(ComparisonConfig config) throws IOException {
        ComparisonResult result = new FileComparison().run(config);
        Path file = tempDir.resolve("resultado.xlsx");
        String summary = new SummaryReport().create(config, result, LocalDateTime.of(2026, 3, 5, 14, 7));
        new ExcelReport().write(file, config, result, summary);
        return new XSSFWorkbook(Files.newInputStream(file));
    }

    private List<List<String>> read(XSSFSheet sheet) {
        DataFormatter formatter = new DataFormatter(java.util.Locale.US);
        List<List<String>> rows = new ArrayList<>();
        for (Row row : sheet) {
            List<String> values = new ArrayList<>();
            for (Cell cell : row) {
                values.add(formatter.formatCellValue(cell));
            }
            rows.add(values);
        }
        return rows;
    }
}
