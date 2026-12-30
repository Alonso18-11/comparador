package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InitTest {

    private static final String BASE = "DNI,NOMBRE,MONTO\n04172893,Persona Uno,493.25\n31860427,Persona Dos,974.27\n";

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 80: detects the delimiter and the encoding of each CSV")
    void detectsCsvFormat() throws IOException {
        String left = write("left.csv", BASE);
        String right = file("right.csv");
        Files.writeString(Path.of(right), "DNI;AÑO;MONTO\n04172893;2026;493,25\n31860427;2026;974,27\n",
                Charset.forName("windows-1252"));

        String draft = init(left, right);

        assertTrue(side(draft, "left").contains("  delimiter: \",\"\n  encoding: \"UTF-8\"\n"), draft);
        assertTrue(side(draft, "right").contains("  delimiter: \";\"\n  encoding: \"windows-1252\"\n"), draft);
        assertTrue(side(draft, "right").contains("  firstRow: 1\n  header: true\n"), draft);
    }

    @Test
    void detectsOtherDelimiters() throws IOException {
        String draft = init(write("left.txt", BASE.replace(',', '\t')), write("right.txt", BASE.replace(',', '|')));

        assertTrue(side(draft, "left").contains("delimiter: \"\\t\""), draft);
        assertTrue(side(draft, "right").contains("delimiter: \"|\""), draft);
    }

    @Test
    void semicolonWinsOverDecimalCommas() throws IOException {
        String amounts = "1,50;2,50\n3,50;4,50\n";

        assertTrue(init(write("left.csv", amounts), write("right.csv", amounts)).contains("delimiter: \";\""));
    }

    @Test
    void readsFileWithSingleColumn() throws IOException {
        String draft = init(write("left.csv", "DNI\n04172893\n"), write("right.csv", "04172893\n31860427\n"));

        assertTrue(side(draft, "left").contains("delimiter: \",\""), draft);
        assertTrue(side(draft, "left").contains("firstRow: 1\n  header: true"), draft);
        assertTrue(side(draft, "right").contains("firstRow: 1\n  header: false"), draft);
    }

    @Test
    @DisplayName("SPEC 81: finds the table, the totals and other doubtful rows of an Excel file")
    void describesExcelReport() throws IOException {
        String draft = init("examples/report-agencies.xlsx", "examples/installments.csv");

        assertTrue(side(draft, "left").startsWith("""
                left:
                  type: excel
                  path: "examples/report-agencies.xlsx"
                  firstRow: 3   # lo que está más arriba no se compara
                  header: true
                  # Empiezan con TOTAL: fila 4.
                  # Empiezan con SUBTOTAL: filas 12, 19, 25.
                  skipRows: ["TOTAL", "SUBTOTAL"]
                  # No parecen registros: filas 6, 14, 21, 27.
                """), draft);
    }

    @Test
    void describesIrregularCsvWithoutHeader() throws IOException {
        String left = write("left.csv", """
                Reporte de cuotas,,
                ,,
                04172893,Persona Uno,493.25
                31860427,Persona Dos,974.27
                Nota: revisar, por favor, antes del viernes, gracias
                """);

        String side = side(init(left, write("right.csv", BASE)), "left");

        assertTrue(side.contains("firstRow: 3   # lo que está más arriba no se compara\n  header: false"), side);
        assertTrue(side.contains("No parecen registros: fila 5."), side);
        assertFalse(side.contains("skipRows: ["), side);
    }

    @Test
    void draftWorksOnceTheKeyIsCompleted() throws IOException {
        String title = "Reporte,,\n" + BASE + "TOTAL,,1467.52\n";
        String draft = init(write("left.csv", title), write("right.csv", BASE));
        String config = write("listo.yml", draft.replace("[]", "[\"DNI\"]")
                .replace("\"reports/\"", "\"" + file("reports").replace('\\', '/') + "\""));

        assertEquals(0, run(config), text(err));
        assertEquals(2, run(file("draft.yml")));
        assertTrue(text(err).contains("'key.left' es obligatorio"), text(err));
    }

    @Test
    @DisplayName("SPEC 88: the draft does not have values of the records or the text of the doubtful rows")
    void draftHasNoRecordValues() throws IOException {
        String left = write("left.csv", BASE + "Cliente Reservado,,\nTOTAL Reservado,,1467.52\n");

        String draft = init(left, write("right.csv", BASE));

        for (String value : new String[] {"04172893", "31860427", "Persona", "493.25", "1467.52", "Reservado"}) {
            assertFalse(draft.contains(value), draft);
            assertFalse(text(out).contains(value), text(out));
        }
    }

    @Test
    @DisplayName("SPEC 90: an existing file is never overwritten")
    void neverOverwritesDraft() throws IOException {
        String left = write("left.csv", BASE);
        String existing = write("draft.yml", "configuración anterior");

        assertEquals(2, run("init", left, left, existing));

        assertTrue(text(err).contains("ya existe"), text(err));
        assertEquals("configuración anterior", Files.readString(Path.of(existing)));
    }

    @Test
    @DisplayName("SPEC 90: a sheet must be chosen if there are several")
    void asksForTheSheet() throws IOException {
        String excel = file("report.xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream stream = Files.newOutputStream(Path.of(excel))) {
            workbook.createSheet("Portada").createRow(0).createCell(0).setCellValue("Reporte");
            var sheet = workbook.createSheet("Cuotas");
            sheet.createRow(4).createCell(0).setCellValue("DNI");
            sheet.createRow(5).createCell(0).setCellValue("04172893");
            workbook.write(stream);
        }
        String csv = write("right.csv", BASE);

        assertEquals(2, run("init", excel, csv, file("draft.yml")));
        assertTrue(text(err).contains("Hojas: Portada, Cuotas") && text(err).contains("reporte.xlsx#Hoja"), text(err));
        assertFalse(Files.exists(Path.of(file("draft.yml"))));

        String draft = init(excel + "#Cuotas", csv);
        assertTrue(side(draft, "left").contains("  sheet: \"Cuotas\"\n  firstRow: 5"), draft);
    }

    @Test
    void explainsFilesThatCannotBeUsed() throws IOException {
        String csv = write("right.csv", BASE);
        String draft = file("draft.yml");

        assertEquals(2, run("init", write("report.pdf", "%PDF-1.7 contenido"), csv, draft));
        assertEquals(2, run("init", write("empty.csv", ""), csv, draft));
        assertEquals(2, run("init", file("missing.csv"), csv, draft));
        assertEquals(2, run("init", csv + "#Cuotas", csv, draft));
        assertEquals(2, run("init", csv, csv));

        String errors = text(err);
        for (String expected : new String[] {"no es un CSV ni un Excel", "El archivo está vacío",
            "No se encontró el archivo", "no es un Excel: no se le puede indicar una hoja", "init <izquierda>"}) {
            assertTrue(errors.contains(expected), errors);
        }
        assertFalse(errors.contains("inesperado"), errors);
        assertFalse(Files.exists(Path.of(draft)));
    }

    private String init(String left, String right) throws IOException {
        assertEquals(0, run("init", left, right, file("draft.yml")), text(err));
        return Files.readString(Path.of(file("draft.yml")));
    }

    /** Lines of the draft that belong to one side. */
    private static String side(String draft, String side) {
        String rest = draft.substring(draft.indexOf(side + ":\n"));
        return rest.substring(0, rest.indexOf(side.equals("left") ? "right:\n" : "key:"));
    }

    private int run(String... args) {
        return Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), Clock.systemUTC());
    }

    private String file(String name) {
        return tempDir.resolve(name).toString();
    }

    private String write(String name, String content) throws IOException {
        return Files.writeString(tempDir.resolve(name), content).toString();
    }

    private static String text(ByteArrayOutputStream stream) {
        return stream.toString(StandardCharsets.UTF_8);
    }
}
