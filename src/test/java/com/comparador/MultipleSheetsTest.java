package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.excel.ExcelSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Compares an Excel report whose records are in several sheets. */
class MultipleSheetsTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-05T14:07:09Z"), ZoneOffset.UTC);
    private static final String REPORT_NAME = "Hojas_20260305_140709";
    private static final String CSV = "DNI,MONTO\n01,10.00\n02,20.00\n03,30.00\n";
    private static final String BOTH = "sheets: [Enero, Febrero]";

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 94: sheets with the same columns in another order are read as a single table")
    void joinsSheets() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00", "02|20.00");
        sheet("Febrero", "MONTO|DNI", "30.00|03");
        sheet("Notas", "Otra cosa");

        assertEquals(0, compare("sheets: [enero, FEBRERO]", CSV), text(err));

        assertTrue(summary().matches("(?s).*Registros +3 +3\\R  Hoja Enero +2 *\\R  Hoja Febrero +1 *\\R"
                + "Suma de montos +60\\.00 +60\\.00\\R.*"), summary());
        assertTrue(summary().contains("left.xlsx (hojas enero, FEBRERO)"), summary());
    }

    @Test
    void appliesTheOptionsToEachSheet() throws IOException {
        sheet("Enero", "Reporte de enero", "", "DNI|MONTO", "01|10.00", "SUBTOTAL|10.00", "02|20.00", "TOTAL|30.00");
        sheet("Febrero", "Reporte de febrero", "", "DNI|MONTO", "SUBTOTAL|0", "03|30.00", "TOTAL|30.00");

        assertEquals(0, compare(BOTH + "\n  firstRow: 3\n  skipRows: [SUBTOTAL]\n  totalLabel: TOTAL", CSV), text(err));

        assertTrue(summary().matches("(?s).*Filas ignoradas +2 +0\\R.*"), summary());
    }

    @Test
    @DisplayName("SPEC 95: a sheet with a missing or an extra column is an error that names both")
    void failsWhenColumnsAreDifferent() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00");
        sheet("Febrero", "DNI|IMPORTE", "02|20.00");
        sheet("Marzo", "DNI|MONTO|OBS", "03|30.00|x");

        assertEquals(2, compare(BOTH, CSV));
        assertTrue(text(err).contains("La hoja 'Febrero' del archivo") && text(err).contains(
                "que la hoja 'Enero'. Le falta: MONTO. Le sobra: IMPORTE."), text(err));

        err.reset();
        assertEquals(2, compare("sheets: [Enero, Marzo]", CSV));
        assertTrue(text(err).contains("La hoja 'Marzo'") && text(err).contains("Le sobra: OBS."), text(err));

        err.reset();
        assertEquals(2, compare("sheets: [Enero, Marzo]\n  header: false", CSV));
        assertTrue(text(err).contains("La hoja 'Marzo'") && text(err).contains("Le sobra: 3."), text(err));
    }

    @Test
    @DisplayName("SPEC 96: every problem shows the sheet and the row, also a key repeated in two sheets")
    void showsSheetAndRow() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00", "02|20.00", "|5.00", "09|90.00");
        sheet("Febrero", "DNI|MONTO", "03|ABC", "02|20.00");

        assertEquals(1, compare(BOTH, CSV), text(err));

        assertEquals(List.of("Solo en izquierda,09,Enero!5,,,",
                "Clave duplicada en izquierda,02,\"Enero!3, Febrero!3\",,,",
                "Clave vacía en izquierda,,Enero!4,,,",
                "Monto inválido en izquierda,03,Febrero!2,MONTO,ABC,"), detail());

        List<List<String>> records = new ExcelSource(tempDir.resolve("reports/" + REPORT_NAME + ".xlsx"),
                Optional.of("Registros"), 1, true, Optional.empty()).read().rows().stream()
                .map(row -> row.values().subList(0, 4)).toList();
        assertTrue(records.contains(List.of("Valor inválido", "03", "Febrero!2", "4")), records.toString());
        assertTrue(records.contains(List.of("Clave duplicada", "02", "Febrero!3", "")), records.toString());
    }

    @Test
    @DisplayName("SPEC 97: all the sheets means also the hidden ones, but not the ones with only a chart")
    void readsAllSheets() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00", "02|20.00");
        workbook.createSheet("Grafico");
        sheet("Oculta", "DNI|MONTO", "03|30.00");
        workbook.setSheetHidden(2, true);
        save();
        // POI cannot create a chart sheet, so the second sheet is marked as one inside the file.
        try (FileSystem zip = FileSystems.newFileSystem(tempDir.resolve("left.xlsx"))) {
            Path types = zip.getPath("[Content_Types].xml");
            String content = Files.readString(types);
            String marked = content.replaceAll(
                    "worksheet\\+xml(\" PartName=\"/xl/worksheets/sheet2.xml\")", "chartsheet+xml$1");
            assertFalse(marked.equals(content), content);
            Files.writeString(types, marked);
        }

        assertEquals(0, compareSaved("sheets: \"*\"", CSV), text(err));

        assertTrue(summary().contains("  Hoja Oculta ") && !summary().contains("Grafico"), summary());
        assertTrue(summary().contains("left.xlsx (todas las hojas)"), summary());
    }

    @Test
    void errorsInsideASheetNameIt() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00");
        sheet("Febrero", "", "DNI|MONTO", "02|20.00");

        assertEquals(2, compare(BOTH, CSV));

        assertTrue(text(err).contains("Hoja 'Febrero': La fila 1 del archivo"), text(err));
    }

    @Test
    @DisplayName("SPEC 98: invalid sheets are an error")
    void rejectsInvalidSheets() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00");
        sheet("Febrero", "DNI|MONTO", "02|20.00");
        save();

        for (List<String> invalid : List.of(
                List.of(BOTH + "\n  sheet: Enero", "'left.sheets' no se puede usar junto con 'sheet'"),
                List.of("sheets: [Enero, Marzo]", "no tiene una hoja llamada 'Marzo'. Hojas: Enero, Febrero"),
                List.of("sheets: [Enero, ENERO]", "'left.sheets' tiene una hoja repetida"),
                List.of("sheets: [Enero, \"*\"]", "'left.sheets' debe ser \"*\""))) {
            err.reset();
            assertEquals(2, compareSaved(invalid.get(0), CSV));
            assertTrue(text(err).contains(invalid.get(1)), text(err));
        }
    }

    /** Each row is a text with its cells separated by "|". */
    private void sheet(String name, String... rows) {
        Sheet sheet = workbook.createSheet(name);
        for (int i = 0; i < rows.length; i++) {
            Row row = sheet.createRow(i);
            String[] cells = rows[i].split("\\|");
            for (int column = 0; column < cells.length; column++) {
                row.createCell(column).setCellValue(cells[column]);
            }
        }
    }

    private void save() throws IOException {
        try (OutputStream file = Files.newOutputStream(tempDir.resolve("left.xlsx"))) {
            workbook.write(file);
        }
    }

    private int compare(String options, String right) throws IOException {
        save();
        return compareSaved(options, right);
    }

    private int compareSaved(String options, String right) throws IOException {
        Files.writeString(tempDir.resolve("right.csv"), right);
        Path config = Files.writeString(tempDir.resolve("config.yml"), """
                name: Hojas
                left:
                  type: excel
                  path: "%1$s/left.xlsx"
                  %2$s
                right:
                  path: "%1$s/right.csv"
                key: {left: [DNI], right: [DNI]}
                compare:
                  - {left: MONTO, right: MONTO, type: amount}
                totals: {left: MONTO, right: MONTO}
                report:
                  path: "%1$s/reports"
                  excel: true
                """.formatted(tempDir.toString().replace('\\', '/'), options));
        return Main.run(new String[] {config.toString()}, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
    }

    /** Problems found, without the header. */
    private List<String> detail() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".csv")).lines().skip(1).toList();
    }

    private String summary() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
    }

    private static String text(ByteArrayOutputStream stream) {
        return stream.toString(StandardCharsets.UTF_8);
    }
}
