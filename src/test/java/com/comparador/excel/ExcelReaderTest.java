package com.comparador.excel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.InvalidValue;
import com.comparador.compare.KeyPair;
import com.comparador.compare.RecordKey;
import com.comparador.config.ComparisonConfig;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.crypt.Encryptor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExcelReaderTest {

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final XSSFSheet sheet = workbook.createSheet("Cuotas");

    @TempDir
    Path tempDir;

    @AfterEach
    void closeWorkbook() throws IOException {
        workbook.close();
    }

    @Test
    @DisplayName("SPEC 41: header in row 1")
    void readsHeaderInFirstRow() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 493.25);
        row(3, "31860427", 1200);

        DataTable table = read(1, true);

        assertEquals(List.of("DNI", "MONTO"), table.columns());
        assertEquals(List.of(
                new DataRow(2, List.of("04172893", "493.25")),
                new DataRow(3, List.of("31860427", "1200"))), table.rows());
    }

    @Test
    @DisplayName("SPEC 41: a title above the header, keeping the row numbers of Excel")
    void ignoresTitleAboveTheTable() throws IOException {
        row(1, "Reporte de cuotas", null, null, "Página 1");
        row(3, "DNI", "MONTO");
        row(4, "04172893", 493.25);

        DataTable table = read(3, true);

        assertEquals(List.of("DNI", "MONTO"), table.columns());
        assertEquals(List.of(new DataRow(4, List.of("04172893", "493.25"))), table.rows());
    }

    @Test
    @DisplayName("SPEC 41: only data, without title or header")
    void readsSheetWithoutHeader() throws IOException {
        row(1, "04172893", 493.25);
        row(2, "31860427", 974.27, "nota");

        DataTable table = read(1, false);

        assertEquals(List.of("1", "2", "3"), table.columns());
        assertEquals(List.of(
                new DataRow(1, List.of("04172893", "493.25", "")),
                new DataRow(2, List.of("31860427", "974.27", "nota"))), table.rows());
    }

    @Test
    void readsTableThatDoesNotStartInColumnA() throws IOException {
        row(1, null, "DNI", null, "MONTO");
        row(2, null, "04172893", null, 493.25);

        DataTable table = read(1, true);

        assertEquals(List.of("DNI", "MONTO"), table.columns());
        assertEquals(List.of("04172893", "493.25"), table.rows().get(0).values());
    }

    @Test
    @DisplayName("SPEC 9.2: empty rows are ignored at the end and kept between records")
    void keepsEmptyRowsBetweenRecords() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 1);
        row(4, "31860427", 2);
        row(5, "  ", null);

        assertEquals(List.of(
                new DataRow(2, List.of("04172893", "1")),
                new DataRow(3, List.of("", "")),
                new DataRow(4, List.of("31860427", "2"))), read(1, true).rows());
    }

    @Test
    void failsWhenTheTableDoesNotStartWhereConfigured() throws IOException {
        assertTrue(errorFor(save()).contains("La fila 1 del archivo"));
        row(1, "DNI");
        row(3, "04172893");

        assertTrue(assertThrows(ComparatorException.class, () -> read(2, true)).getMessage()
                .contains("La fila 2 del archivo"));
    }

    @Test
    @DisplayName("SPEC 42: with several sheets, the name is required and the error lists them")
    void requiresSheetNameIfThereAreSeveral() throws IOException {
        row(1, "DNI");
        row(2, "04172893");
        workbook.createSheet("Resumen").createRow(0).createCell(0).setCellValue("DNI");

        String message = errorFor(save());
        assertTrue(message.contains("tiene varias hojas") && message.endsWith("Hojas: Cuotas, Resumen"), message);

        assertEquals(1, read("Cuotas", null).rows().size());
        assertEquals(1, read("CUOTAS", null).rows().size());
        assertEquals(0, read("Resumen", null).rows().size());
    }

    @Test
    @DisplayName("SPEC 42: a sheet that does not exist is an error, even if there is only one")
    void failsWhenSheetDoesNotExist() throws IOException {
        row(1, "DNI");

        String message = assertThrows(ComparatorException.class, () -> read("Pagos", null)).getMessage();

        assertTrue(message.contains("no tiene una hoja llamada 'Pagos'") && message.endsWith("Hojas: Cuotas"),
                message);
    }

    @Test
    void ignoresSheetsWithOnlyAChart() throws IOException {
        row(1, "DNI");
        row(2, "04172893");
        workbook.createSheet("Grafico");
        Path file = save();
        // POI cannot create a chart sheet, so the second sheet is marked as one inside the file.
        try (FileSystem zip = FileSystems.newFileSystem(file)) {
            Path types = zip.getPath("[Content_Types].xml");
            String content = Files.readString(types);
            String marked = content.replaceAll(
                    "worksheet\\+xml(\" PartName=\"/xl/worksheets/sheet2.xml\")", "chartsheet+xml$1");
            assertTrue(!marked.equals(content), content);
            Files.writeString(types, marked);
        }

        assertEquals(1, ExcelSource.withDefaults(file).read().rows().size());
    }

    @Test
    @DisplayName("SPEC 43: the totals row is not a record, and a report without it is read the same way")
    void leavesOutTotalsRow() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 493.25);
        row(3, "31860427", 974.27);
        List<DataRow> records = read(null, "TOTAL").rows();
        assertEquals(2, records.size());

        row(5, null, "Total general:", 1467.52);

        assertEquals(records, read(null, "TOTAL").rows());
    }

    @Test
    @DisplayName("SPEC 43: without totalLabel, the totals row is one more record")
    void keepsTotalsRowWhenNotConfigured() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 493.25);
        row(3, "TOTAL", 493.25);

        assertEquals(2, read(null, null).rows().size());
    }

    @Test
    void totalLabelIsOnlySearchedAtTheStartOfARecord() throws IOException {
        row(1, "TOTAL PAGADO", "NOTA");
        row(2, 493.25, "TOTAL");
        row(3, 974.27, "SUBTOTAL");

        assertEquals(2, read(null, "TOTAL").rows().size());
    }

    @Test
    @DisplayName("SPEC 44: data after the totals row is an error with its row")
    void failsWhenThereIsDataAfterTotals() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 493.25);
        row(3, "TOTAL", 493.25);
        row(6, "31860427", 974.27);

        String message = assertThrows(ComparatorException.class, () -> read(null, "TOTAL")).getMessage();

        assertTrue(message.startsWith("La fila 6 del archivo") && message.contains("fila de totales (fila 3)"),
                message);
    }

    @Test
    @DisplayName("SPEC 45: an identifier matches as text; as a number it lost its zero")
    void comparesIdentifiers() throws IOException {
        row(1, "TEXTO", "NUMERO");
        row(2, "04172893", 4172893);

        assertTrue(compare("DNI\n04172893\n", "TEXTO").matches());
        ComparisonResult result = compare("DNI\n04172893\n", "NUMERO");
        assertFalse(result.matches());
        assertEquals(List.of(new KeyPair(new RecordKey(List.of("04172893")), new RecordKey(List.of("4172893")))),
                result.lostZeros());
    }

    @Test
    @DisplayName("SPEC 46: an amount stored as a number or as text is the same")
    void comparesAmountsStoredAsNumberOrText() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "1", 1200.35);
        row(3, "2", "1200.35");

        assertTrue(compare("DNI,MONTO\n1,1200.35\n2,1200.35\n", "DNI", amount()).matches());
    }

    @Test
    @DisplayName("SPEC 9.3: the stored number is used, not the one shown, with the precision of Excel")
    void readsStoredNumbers() throws IOException {
        row(1, "A", "B", "C", "D", "E");
        row(2, 1200.349, 0.1 + 0.2, 123456789012.34, 12000000000000000000d, -0.00001);
        CellStyle twoDecimals = workbook.createCellStyle();
        twoDecimals.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00 \"dólares\""));
        sheet.getRow(1).getCell(0).setCellStyle(twoDecimals);

        assertEquals(List.of("1200.349", "0.3", "123456789012.34", "12000000000000000000", "-0.00001"),
                read(1, true).rows().get(0).values());
    }

    @Test
    @DisplayName("SPEC 49: a date cell equals the same date written as text")
    void readsDates() throws IOException {
        row(1, "DNI", "FECHA");
        row(2, "1", LocalDate.of(2026, 3, 5));
        row(3, "2", "05/03/2026");
        row(4, "3", LocalDateTime.of(2026, 3, 5, 14, 30));

        assertEquals(List.of("2026-03-05", "05/03/2026", "2026-03-05 14:30:00"),
                read(1, true).rows().stream().map(row -> row.values().get(1)).toList());
        assertTrue(compare("DNI,FECHA\n1,05/03/2026\n2,2026-03-05\n3,05/03/2026\n", "DNI",
                ColumnRule.date("FECHA", "FECHA")).matches());
    }

    @Test
    void readsDatesOfFilesThatCountFrom1904() throws IOException {
        workbook.getCTWorkbook().getWorkbookPr().setDate1904(true);
        row(1, "FECHA");
        row(2, LocalDate.of(2026, 3, 5));

        assertEquals(List.of("2026-03-05"), read(1, true).rows().get(0).values());
    }

    @Test
    @DisplayName("SPEC 52: normal and non-breaking spaces around a text are ignored")
    void trimsTexts() throws IOException {
        row(1, " DNI\u00A0", "NOMBRE");
        row(2, "\u00A0 04172893 \u00A0", "Ana\u00A0Paz");

        DataTable table = read(1, true);

        assertEquals(List.of("DNI", "NOMBRE"), table.columns());
        assertEquals(List.of("04172893", "Ana\u00A0Paz"), table.rows().get(0).values());
    }

    @Test
    @DisplayName("SPEC 53: the stored result of a formula is used, and #N/A is an invalid amount")
    void readsFormulaResults() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "1", null);
        row(3, "2", null);
        row(4, "3", null);
        formula(2, "1000+200.35");
        formula(3, "NA()");
        formula(4, "\"\"");
        workbook.getCreationHelper().createFormulaEvaluator().evaluateAll();

        ComparisonResult result = compare("DNI,MONTO\n1,1200.35\n2,5\n3,\n", "DNI", amount());

        assertEquals(List.of(new InvalidValue(new RecordKey(List.of("2")), 3, "MONTO", "#N/A")),
                result.invalidAmountsRight());
        assertEquals(List.of(), result.differences());
    }

    @Test
    @DisplayName("SPEC 53: a formula without a stored result is an error that names the cell")
    void failsWhenFormulaHasNoResult() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "1", null);
        formula(2, "1000+200.35");

        assertTrue(errorFor(save()).startsWith("La celda B2 del archivo"), errorFor(save()));
    }

    @Test
    @DisplayName("SPEC 54: hidden rows and columns are read")
    void readsHiddenRowsAndColumns() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 493.25);
        row(3, "31860427", 974.27);
        sheet.getRow(1).setZeroHeight(true);
        sheet.setColumnHidden(1, true);

        assertEquals(List.of(
                new DataRow(2, List.of("04172893", "493.25")),
                new DataRow(3, List.of("31860427", "974.27"))), read(1, true).rows());
    }

    @Test
    @DisplayName("SPEC 55: a value in a column without name is an error with its row")
    void failsWhenAColumnWithDataHasNoName() throws IOException {
        row(1, "DNI", "MONTO");
        row(2, "04172893", 493.25);
        row(3, "31860427", 974.27, "suelto");

        String message = errorFor(save());

        assertTrue(message.startsWith("La fila 3 del archivo") && message.contains("columna C"), message);
    }

    @Test
    @DisplayName("SPEC 57: files that cannot be read have a clear error")
    void explainsUnreadableFiles() throws Exception {
        row(1, "DNI");
        byte[] xlsx = Files.readAllBytes(save());

        assertTrue(errorFor(tempDir.resolve("no-existe.xlsx")).startsWith("No se encontró el archivo"));
        assertTrue(errorFor(Files.writeString(tempDir.resolve("texto.xlsx"), "DNI,MONTO\n1,2\n"))
                .contains("no es un Excel .xlsx"));
        assertTrue(errorFor(Files.write(tempDir.resolve("vacio.xlsx"), new byte[0]))
                .contains("no es un Excel .xlsx"));
        assertTrue(errorFor(Files.write(tempDir.resolve("roto.xlsx"), Arrays.copyOf(xlsx, xlsx.length / 2)))
                .startsWith("No se pudo leer el archivo"));

        Path old = tempDir.resolve("antiguo.xls");
        try (Workbook xls = new HSSFWorkbook(); OutputStream out = Files.newOutputStream(old)) {
            xls.createSheet();
            xls.write(out);
        }
        assertTrue(errorFor(old).contains("formato antiguo de Excel (.xls)"));

        Path locked = tempDir.resolve("clave.xlsx");
        try (POIFSFileSystem container = new POIFSFileSystem(); OutputStream out = Files.newOutputStream(locked)) {
            Encryptor encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("inventada");
            try (OutputStream content = encryptor.getDataStream(container)) {
                content.write(xlsx);
            }
            container.writeFilesystem(out);
        }
        assertTrue(errorFor(locked).contains("tiene contraseña"), errorFor(locked));
    }

    @Test
    void neverModifiesTheFile() throws IOException {
        row(1, "DNI");
        row(2, "04172893");
        Path file = save();
        byte[] before = Files.readAllBytes(file);

        ExcelSource.withDefaults(file).read();

        assertArrayEquals(before, Files.readAllBytes(file));
    }

    private ComparisonResult compare(String csv, String keyColumn, ColumnRule... rules) throws IOException {
        Path left = Files.writeString(tempDir.resolve("left.csv"), csv);
        return new FileComparison().run(new ComparisonConfig("Prueba", CsvSource.withDefaults(left),
                ExcelSource.withDefaults(save()), List.of("DNI"), List.of(keyColumn), List.of(rules),
                List.of(), tempDir));
    }

    private static ColumnRule amount() {
        return ColumnRule.amount("MONTO", "MONTO", ColumnRule.DEFAULT_TOLERANCE);
    }

    private DataTable read(int firstRow, boolean header) throws IOException {
        return new ExcelSource(save(), firstRow, header).read();
    }

    private DataTable read(String sheet, String totalLabel) throws IOException {
        return new ExcelSource(save(), Optional.ofNullable(sheet), 1, true, Optional.ofNullable(totalLabel)).read();
    }

    private String errorFor(Path file) {
        return assertThrows(ComparatorException.class, () -> ExcelSource.withDefaults(file).read()).getMessage();
    }

    /** Writes a row using the numbers Excel shows, starting at 1. A null leaves the cell out. */
    private void row(int number, Object... values) {
        Row row = sheet.createRow(number - 1);
        for (int column = 0; column < values.length; column++) {
            Object value = values[column];
            if (value == null) {
                continue;
            }
            Cell cell = row.createCell(column);
            if (value instanceof Number amount) {
                cell.setCellValue(amount.doubleValue());
            } else if (value instanceof LocalDate date) {
                cell.setCellValue(date);
                cell.setCellStyle(dateStyle("dd/mm/yyyy"));
            } else if (value instanceof LocalDateTime date) {
                cell.setCellValue(date);
                cell.setCellStyle(dateStyle("dd/mm/yyyy hh:mm"));
            } else {
                cell.setCellValue(value.toString());
            }
        }
    }

    private CellStyle dateStyle(String format) {
        CellStyle style = workbook.createCellStyle();
        style.setDataFormat(workbook.createDataFormat().getFormat(format));
        return style;
    }

    private void formula(int rowNumber, String formula) {
        sheet.getRow(rowNumber - 1).createCell(1).setCellFormula(formula);
    }

    private Path save() throws IOException {
        Path file = tempDir.resolve("reporte.xlsx");
        try (OutputStream out = Files.newOutputStream(file)) {
            workbook.write(out);
        }
        return file;
    }
}
