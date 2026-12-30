package com.comparador.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.draft.SourceFile;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FilesStepTest {

    private static final Path LEFT = Path.of("examples", "collections-report.csv");
    private static final Path RIGHT = Path.of("examples", "collections.csv");

    private final FilesStep step = new FilesStep();
    private final XSSFWorkbook workbook = new XSSFWorkbook();

    @TempDir
    Path tempDir;

    @Test
    void continuesWithBothFiles() {
        assertEquals("Elige los dos archivos para continuar.", step.status());
        assertFalse(step.canContinue());

        read(step.left, LEFT);
        assertEquals("Elige el archivo derecho para continuar.", step.status());
        assertFalse(step.canContinue());

        read(step.right, RIGHT);
        assertEquals("", step.status());
        assertTrue(step.canContinue());
        assertEquals(new SourceFile.Selection(7, 4), step.left.selection().orElseThrow());
        assertEquals(new SourceFile.Selection(7, 1), step.right.selection().orElseThrow());
        assertEquals(List.of(), step.left.file().sheets());
    }

    @Test
    @DisplayName("SPEC 124: a file that cannot be opened is explained, and the other side is kept")
    void explainsErrorsOfOneSide() throws IOException {
        read(step.left, LEFT);
        Path damaged = Files.write(tempDir.resolve("damaged.xlsx"), new byte[] {'P', 'K', 3, 4, 9, 9, 9, 9, 9, 9});
        Path empty = Files.createFile(tempDir.resolve("empty.csv"));
        Path missing = tempDir.resolve("missing.csv");
        Path text = Files.writeString(tempDir.resolve("text.XLSX"), "DNI,MONTO\n01,10.00\n");
        Path emptyExcel = Files.createFile(tempDir.resolve("empty.xlsx"));

        for (List<?> invalid : List.<List<?>>of(
                List.of(damaged, "Puede estar dañado"), List.of(locked(), "tiene contraseña"),
                List.of(oldExcel(), "formato antiguo de Excel (.xls)"), List.of(empty, "está vacío"),
                List.of(text, "no es un Excel .xlsx"), List.of(emptyExcel, "no es un Excel .xlsx"),
                List.of(missing, "No se encontró el archivo"), List.of(tempDir, "No se encontró el archivo"))) {
            read(step.right, (Path) invalid.get(0));

            assertEquals(FileSide.State.FAILED, step.right.state());
            assertTrue(step.right.error().contains((String) invalid.get(1)), step.right.error());
            assertEquals("Corrige el archivo derecho para continuar.", step.status());
            assertFalse(step.canContinue());
            assertEquals(7, step.left.selection().orElseThrow().records());
        }

        // Loaded again after correcting it.
        read(step.right, Files.copy(RIGHT, missing));
        assertTrue(step.canContinue());
    }

    @Test
    void neverShowsTechnicalErrors() {
        int attempt = step.left.startReading(LEFT);
        step.left.failed(attempt, new IllegalStateException("Index 5 out of bounds"));
        assertEquals("Ocurrió un error inesperado y no se pudo terminar.", step.left.error());

        attempt = step.left.startReading(LEFT);
        step.left.failed(attempt, new OutOfMemoryError("Java heap space"));
        assertTrue(step.left.error().startsWith("No alcanza la memoria"), step.left.error());
    }

    @Test
    void ignoresTheResultOfAFileThatIsNoLongerChosen() {
        int first = step.left.startReading(LEFT);
        assertEquals("Leyendo el archivo izquierdo…", step.status());
        int second = step.left.startReading(RIGHT);

        step.left.loaded(first, SourceFile.read(LEFT));
        assertEquals(FileSide.State.READING, step.left.state());
        step.left.failed(first, new IllegalStateException());
        assertEquals(FileSide.State.READING, step.left.state());

        step.left.loaded(second, SourceFile.read(RIGHT));
        assertEquals(RIGHT, step.left.file().path());

        // While the next one is being read, the previous one cannot be used.
        step.left.startReading(LEFT);
        assertTrue(step.left.selection().isEmpty());
    }

    @Test
    @DisplayName("SPEC 125: with several sheets, the user chooses one or more")
    void choosesSheets() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00", "02|20.00");
        sheet("Febrero", "MONTO|DNI", "30.00|03");
        sheet("Vacia");
        read(step.left, save());
        read(step.right, RIGHT);

        assertEquals(List.of("Enero 2", "Febrero 1", "Vacia 0"), step.left.file().sheets().stream()
                .map(sheet -> sheet.name() + " " + sheet.records()).toList());
        assertEquals(List.of(true, true, false),
                step.left.file().sheets().stream().map(SourceFile.Sheet::canBeUsed).toList());
        assertEquals(List.of(), step.left.chosenSheets());
        assertFalse(step.canContinue());
        assertEquals("Elige al menos una hoja del archivo izquierdo.", step.status());

        step.left.chooseSheet("Febrero", true);
        assertTrue(step.canContinue());
        assertEquals(1, step.left.selection().orElseThrow().records());

        step.left.chooseSheet("Enero", true);
        assertEquals(3, step.left.selection().orElseThrow().records());
        assertEquals(List.of("Enero", "Febrero"), step.left.chosenSheets());

        step.left.chooseSheet("Enero", false);
        step.left.chooseSheet("Febrero", false);
        assertFalse(step.canContinue());
    }

    @Test
    @DisplayName("SPEC 125: the only sheet with records is already chosen")
    void choosesTheOnlySheetWithRecords() throws IOException {
        sheet("Vacia");
        sheet("Pagos", "DNI|MONTO", "01|10.00");

        read(step.left, save());

        assertEquals(List.of("Pagos"), step.left.chosenSheets());
        assertEquals(1, step.left.selection().orElseThrow().records());
    }

    @Test
    @DisplayName("SPEC 125: sheets with different tables cannot be used together")
    void rejectsSheetsThatAreNotAlike() throws IOException {
        sheet("Enero", "DNI|MONTO", "01|10.00");
        sheet("Febrero", "Reporte", "DNI|MONTO", "02|20.00");
        sheet("Marzo", "DNI|IMPORTE", "03|30.00");
        read(step.left, save());
        read(step.right, RIGHT);
        step.left.chooseSheet("Enero", true);

        step.left.chooseSheet("Febrero", true);
        assertEquals("Las hojas 'Enero' y 'Febrero' no se pueden usar juntas: la tabla empieza en la fila 1 de una"
                + " y en la fila 2 de la otra.", step.left.sheetError().orElseThrow());
        assertFalse(step.canContinue());
        assertEquals("Revisa las hojas del archivo izquierdo.", step.status());

        step.left.chooseSheet("Febrero", false);
        assertTrue(step.canContinue());
        step.left.chooseSheet("Marzo", true);
        assertTrue(step.left.sheetError().orElseThrow().contains("no tienen las mismas columnas"));
    }

    private void read(FileSide side, Path path) {
        int attempt = side.startReading(path);
        try {
            side.loaded(attempt, SourceFile.read(path));
        } catch (RuntimeException e) {
            side.failed(attempt, e);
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

    private Path save() throws IOException {
        Path file = tempDir.resolve("report.xlsx");
        try (OutputStream out = Files.newOutputStream(file)) {
            workbook.write(out);
        }
        return file;
    }

    private Path oldExcel() throws IOException {
        Path file = tempDir.resolve("old.xls");
        try (Workbook xls = new HSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            xls.createSheet("Hoja1").createRow(0).createCell(0).setCellValue("DNI");
            xls.write(out);
        }
        return file;
    }

    private Path locked() throws IOException {
        Path file = tempDir.resolve("locked.xlsx");
        try (POIFSFileSystem container = new POIFSFileSystem(); OutputStream out = Files.newOutputStream(file)) {
            var encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("inventada");
            try (OutputStream content = encryptor.getDataStream(container)) {
                content.write(1);
            } catch (java.security.GeneralSecurityException e) {
                throw new IOException(e);
            }
            container.writeFilesystem(out);
        }
        return file;
    }
}
