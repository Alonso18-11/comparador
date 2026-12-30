package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Compares an Excel report from the YAML configuration to the reports. */
class ExcelComparisonTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-05T14:07:09Z"), ZoneOffset.UTC);
    private static final String REPORT_NAME = "Reporte_de_Excel_20260305_140709";
    private static final String DETAIL_HEADER = "tipo,clave,fila,columna,valor_izquierdo,valor_derecho";
    private static final String CSV = """
            DNI,MONTO,FECHA
            04172893,1200.35,05/03/2026
            31860427,974.27,06/03/2026
            00718294,120,07/03/2026
            """;
    private static final Object[] HEADER = {"DNI", "MONTO", "FECHA"};

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 40, 47 and 49: a report with title, totals, amounts and dates as text matches a CSV")
    void sameDataMatches() throws IOException {
        excel("left.xlsx",
                new Object[] {"Reporte inventado"},
                new Object[] {},
                HEADER,
                new Object[] {"00718294", 120, LocalDate.of(2026, 3, 7)},
                new Object[] {"04172893", "1,200.35", "05/03/2026"},
                new Object[] {"31860427", "974.27", "2026-03-06"},
                new Object[] {"TOTAL", 2294.62});

        assertEquals(0, compare("firstRow: 3\n  totalLabel: TOTAL\n  thousandsSeparator: \",\"", csv(CSV)), text(err));

        // 1200.35 + 974.27 + 120 = 2294.62
        assertTrue(summary().matches("(?s).*Registros +3 +3\\R.*"), summary());
        assertTrue(summary().matches("(?s).*Suma de montos +2294\\.62 +2294\\.62\\R.*"), summary());
        assertEquals(List.of(DETAIL_HEADER), detail());
        assertEquals("", text(err));
    }

    @Test
    @DisplayName("SPEC 47, 48, 50 and 51: every problem is reported with the row number of Excel")
    void everyKindOfProblemIsReported() throws IOException {
        excel("left.xlsx",
                new Object[] {"Reporte inventado"},
                HEADER,
                new Object[] {"04172893", "1,200.35", LocalDate.of(2026, 3, 5)},
                new Object[] {"31860427", 974.27, LocalDate.of(2026, 3, 9)},
                new Object[] {"00718294", 120, "31/02/2026"},
                new Object[] {"41936027", "S/ 10.00", LocalDate.of(2026, 3, 5)});

        assertEquals(1, compare("firstRow: 2", csv(CSV)), text(err));

        assertEquals(List.of(
                DETAIL_HEADER,
                "Solo en izquierda,41936027,6,,,",
                "Diferencia,31860427,,FECHA,2026-03-09,06/03/2026",
                "Monto inválido en izquierda,04172893,3,MONTO,\"1,200.35\",",
                "Monto inválido en izquierda,41936027,6,MONTO,S/ 10.00,",
                "Fecha inválida en izquierda,00718294,5,FECHA,31/02/2026,"), detail());
    }

    /** Totals above the data, subtotals between records and a note below. */
    private void irregularExcel() throws IOException {
        excel("left.xlsx",
                HEADER,
                new Object[] {"Total general", 2294.62},
                new Object[] {"04172893", 1200.35, LocalDate.of(2026, 3, 5)},
                new Object[] {null, "SUBTOTAL", 1200.35},
                new Object[] {"31860427", 974.27, LocalDate.of(2026, 3, 9)},
                new Object[] {"00718294", 120, LocalDate.of(2026, 3, 7)},
                new Object[] {"Subtotal", 1094.27},
                new Object[] {},
                new Object[] {"Generado el 10/03/2026", null, null, "Página 1"});
    }

    @Test
    @DisplayName("SPEC 59 and 61: rows in skipRows are left out wherever they are, and counted in the summary")
    void skipsRowsThatAreNotRecords() throws IOException {
        irregularExcel();

        assertEquals(1, compare("skipRows: [TOTAL, subtotal, Generado el]", csv(CSV)), text(err));

        assertEquals(List.of(DETAIL_HEADER, "Diferencia,31860427,,FECHA,2026-03-09,06/03/2026"), detail());
        assertTrue(summary().matches("(?s).*Registros +3 +3\\R.*"), summary());
        assertTrue(summary().matches("(?s).*Filas ignoradas +5 +0\\R.*"), summary());
        assertTrue(summary().matches("(?s).*Suma de montos +2294\\.62 +2294\\.62\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 60: a row that is not in skipRows is reported, never lost")
    void reportsRowsThatAreNotInSkipRows() throws IOException {
        irregularExcel();

        assertEquals(1, compare("skipRows: [SUBTOTAL, Generado]", csv(CSV)), text(err));

        assertTrue(detail().contains("Solo en izquierda,Total general,2,,,"), detail().toString());
        assertTrue(summary().matches("(?s).*Filas ignoradas +4 +0\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 75: empty rows next to a skipped row are skipped too")
    void skipsEmptyRowsNextToSkippedRows() throws IOException {
        excel("left.xlsx", HEADER,
                new Object[] {"04172893", 1200.35, "05/03/2026"},
                new Object[] {},
                new Object[] {"SUBTOTAL", 1200.35},
                new Object[] {},
                new Object[] {},
                new Object[] {"31860427", 974.27, "06/03/2026"},
                new Object[] {"00718294", 120, "07/03/2026"});

        assertEquals(0, compare("skipRows: [SUBTOTAL]", csv(CSV)), text(err));

        assertTrue(summary().matches("(?s).*Filas ignoradas +4 +0\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 75: an empty row between two records is still reported")
    void reportsEmptyRowBetweenRecords() throws IOException {
        excel("left.xlsx", HEADER,
                new Object[] {"04172893", 1200.35, "05/03/2026"},
                new Object[] {"SUBTOTAL", 1200.35},
                new Object[] {"31860427", 974.27, "06/03/2026"},
                new Object[] {},
                new Object[] {"00718294", 120, "07/03/2026"});

        assertEquals(1, compare("skipRows: [SUBTOTAL]", csv(CSV)), text(err));

        assertEquals(List.of(DETAIL_HEADER, "Clave vacía en izquierda,,5,,,"), detail());
        assertTrue(summary().matches("(?s).*Filas ignoradas +1 +0\\R.*"), summary());
    }

    @Test
    void summaryDoesNotMentionSkippedRowsIfNotConfigured() throws IOException {
        excel("left.xlsx", HEADER, new Object[] {"04172893", 1200.35, "05/03/2026"});

        assertEquals(1, compare("firstRow: 1", csv(CSV)), text(err));

        assertFalse(summary().contains("Filas ignoradas"), summary());
    }

    @Test
    @DisplayName("SPEC 62: a note after totalLabel can be skipped, but a record after it is still an error")
    void combinesSkipRowsWithTotalLabel() throws IOException {
        Object[] record = {"04172893", 1200.35, "05/03/2026"};
        Object[] total = {"TOTAL", 1200.35};
        Object[] note = {"Generado el 10/03/2026"};
        String options = "totalLabel: TOTAL\n  skipRows: [Generado el]";
        String oneRecord = "DNI,MONTO,FECHA\n04172893,1200.35,05/03/2026\n";

        excel("left.xlsx", HEADER, record, total, note, new Object[] {"31860427", 1, "05/03/2026"});
        assertEquals(2, compare(options, csv(oneRecord)));
        assertTrue(text(err).contains("La fila 5 del archivo"), text(err));

        excel("left.xlsx", HEADER, record, total, note);
        assertEquals(0, compare(options, csv(oneRecord)), text(err));
    }

    @Test
    void comparesAnExcelWithAQuery() throws IOException {
        excel("left.xlsx", HEADER, new Object[] {"04172893", 1200.35, LocalDate.of(2026, 3, 5)});
        String sql = "SELECT '04172893' AS DNI, 1200.35 AS MONTO, DATE '2026-03-05' AS FECHA";

        assertEquals(0, compare("firstRow: 1", query(sql)), text(err));
    }

    @Test
    void comparesTwoExcelFiles() throws IOException {
        excel("left.xlsx", HEADER, new Object[] {"04172893", 1200.35, "05/03/2026"});
        excel("right.xlsx", HEADER, new Object[] {"04172893", "1200.35", LocalDate.of(2026, 3, 5)});

        assertEquals(0, compare("firstRow: 1", "type: excel\n  path: \"" + folder() + "/right.xlsx\""), text(err));
    }

    @Test
    @DisplayName("SPEC 56: an Excel without records does not match a CSV with records")
    void emptyExcelDoesNotMatchCsvWithRecords() throws IOException {
        excel("left.xlsx", HEADER, new Object[] {"TOTAL", 0});

        assertEquals(1, compare("totalLabel: TOTAL", csv(CSV)), text(err));

        assertTrue(summary().matches("(?s).*Registros +0 +3\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 56: an Excel and a CSV without records are an error")
    void emptyExcelAndEmptyCsvAreAnError() throws IOException {
        excel("left.xlsx", HEADER);

        assertEquals(2, compare("firstRow: 1", csv("DNI,MONTO,FECHA\n")));

        assertTrue(text(err).startsWith("ERROR: No hay registros para comparar"), text(err));
        assertFalse(Files.exists(tempDir.resolve("reports")));
    }

    @Test
    @DisplayName("SPEC 42, 44, 55 and 57: a report that cannot be compared exits with 2 and writes no reports")
    void unreadableReportsExitWithTwo() throws IOException {
        excel("left.xlsx", HEADER, new Object[] {"TOTAL", 5}, new Object[] {"04172893", 5, null, "suelto"});
        assertEquals(2, compare("sheet: Pagos", csv(CSV)));
        assertEquals(2, compare("totalLabel: TOTAL", csv(CSV)));
        assertEquals(2, compare("header: true", csv(CSV)));
        Files.writeString(tempDir.resolve("left.xlsx"), "no es un Excel");
        assertEquals(2, compare("firstRow: 1", csv(CSV)));

        List<String> errors = text(err).lines().toList();
        assertEquals(4, errors.size(), errors.toString());
        assertTrue(errors.get(0).contains("no tiene una hoja llamada 'Pagos'"), errors.get(0));
        assertTrue(errors.get(1).contains("tiene datos después de la fila de totales"), errors.get(1));
        assertTrue(errors.get(2).contains("tiene un dato en la columna D"), errors.get(2));
        assertTrue(errors.get(3).contains("no es un Excel .xlsx"), errors.get(3));
        assertFalse(Files.exists(tempDir.resolve("reports")));
    }

    @Test
    @DisplayName("SPEC 58: finds the only difference among 100 000 rows")
    void comparesLargeReports() throws IOException {
        int records = 100_000;
        StringBuilder csv = new StringBuilder("DNI,MONTO,FECHA\n");
        try (SXSSFWorkbook workbook = new SXSSFWorkbook()) {
            Sheet sheet = workbook.createSheet();
            write(sheet.createRow(0), null, HEADER);
            for (int i = 1; i <= records; i++) {
                String dni = String.format("%08d", i);
                write(sheet.createRow(i), null, dni, i + 0.25, "05/03/2026");
                csv.append(dni).append(',').append(i).append(i == 77_777 ? ".52" : ".25").append(",2026-03-05\n");
            }
            save(workbook, "left.xlsx");
        }

        assertEquals(1, compare("firstRow: 1", csv(csv.toString())), text(err));

        assertEquals(List.of(DETAIL_HEADER, "Diferencia,00077777,,MONTO,77777.25,77777.52"), detail());
        // 1 + 2 + ... + 100000 = 5000050000, plus 0.25 for each record; the CSV has 0.27 more
        assertTrue(summary().matches("(?s).*Suma de montos +5000075000\\.00 +5000075000\\.27\\R.*"), summary());
    }

    private void excel(String name, Object[]... rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            CellStyle date = workbook.createCellStyle();
            date.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
            Sheet sheet = workbook.createSheet("Cuotas");
            for (int i = 0; i < rows.length; i++) {
                write(sheet.createRow(i), date, rows[i]);
            }
            save(workbook, name);
        }
    }

    private void write(Row row, CellStyle dateStyle, Object... values) {
        for (int column = 0; column < values.length; column++) {
            Object value = values[column];
            if (value instanceof Number number) {
                row.createCell(column).setCellValue(number.doubleValue());
            } else if (value instanceof LocalDate date) {
                Cell cell = row.createCell(column);
                cell.setCellValue(date);
                cell.setCellStyle(dateStyle);
            } else if (value != null) {
                row.createCell(column).setCellValue(value.toString());
            }
        }
    }

    private void save(Workbook workbook, String name) throws IOException {
        try (OutputStream file = Files.newOutputStream(tempDir.resolve(name))) {
            workbook.write(file);
        }
    }

    private String csv(String content) throws IOException {
        Files.writeString(tempDir.resolve("right.csv"), content);
        return "path: \"" + folder() + "/right.csv\"";
    }

    private String query(String sql) throws IOException {
        Files.writeString(tempDir.resolve("query.sql"), sql);
        return "type: query\n  url: \"jdbc:h2:mem:\"\n  queryFile: \"" + folder() + "/query.sql\"";
    }

    private int compare(String excelOptions, String right) throws IOException {
        Path config = Files.writeString(tempDir.resolve("config.yml"), """
                name: "Reporte de Excel"
                left:
                  type: excel
                  path: "%1$s/left.xlsx"
                  %2$s
                right:
                  %3$s
                key:
                  left: ["DNI"]
                  right: ["DNI"]
                compare:
                  - {left: MONTO, right: MONTO, type: amount}
                  - {left: FECHA, right: FECHA, type: date}
                totals:
                  left: "MONTO"
                  right: "MONTO"
                report:
                  path: "%1$s/reports"
                """.formatted(folder(), excelOptions, right));
        return Main.run(new String[] {config.toString()}, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
    }

    private String folder() {
        return tempDir.toString().replace('\\', '/');
    }

    private List<String> detail() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".csv")).substring(1).lines().toList();
    }

    private String summary() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
    }

    private static String text(ByteArrayOutputStream stream) {
        return stream.toString(StandardCharsets.UTF_8);
    }
}
