package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.compare.ComparisonResult;
import com.comparador.config.ConfigReader;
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
    @DisplayName("SPEC 84: without a reliable key it says so, and the draft works once the key is completed")
    void draftWithoutKeyMustBeCompleted() throws IOException {
        String other = "DNI,NOMBRE,MONTO\n00718294,Persona Tres,120.00\n41936027,Persona Cuatro,736.20\n";
        String draft = init(write("left.csv", BASE), write("right.csv", other));
        assertTrue(draft.contains("key:\n  left: []\n  right: []\n"), draft);
        assertTrue(text(out).contains("No se encontró una clave confiable"), text(out));
        String config = write("listo.yml", draft.replace("[]", "[\"DNI\"]")
                .replace("\"reports/\"", "\"" + file("reports").replace('\\', '/') + "\""));

        assertEquals(1, run(config), text(err));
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

    @Test
    @DisplayName("SPEC 82 and 83: proposes the column that identifies the records, not the one that numbers them")
    void proposesKeyOfOneColumn() throws IOException {
        String left = write("left.csv", "No,DNI,NOMBRE\n1,01,Ana\n2,02,Luis\n3,03,Eva\n4,04,Juan\n");
        String right = write("right.csv", "No,Documento,NOMBRE\n1,02,Luis\n2,03,Eva\n3,04,Juan\n4,05,Rosa\n");

        String draft = init(left, right);

        assertTrue(draft.contains("key:\n  left: [\"DNI\"]\n  right: [\"Documento\"]\n"), draft);
        assertTrue(draft.contains("# Solo numeran las filas, no se comparan. Izquierda: [\"No\"]. Derecha: [\"No\"]."),
                draft);
        assertFalse(draft.contains("- left: \"No\""), draft);
        assertFalse(draft.contains("Claves repetidas"), draft);
    }

    @Test
    @DisplayName("SPEC 82: a key repeated in a single side can be the error to find, so it is kept with a warning")
    void keepsKeyWithDuplicateInOneSide() throws IOException {
        String left = write("left.csv", "DNI,ESTADO\n01,A\n02,B\n03,A\n03,B\n");
        String right = write("right.csv", "DNI,ESTADO\n01,A\n02,B\n03,A\n");

        String draft = init(left, right);

        assertTrue(draft.contains("# Claves repetidas: 1 en la izquierda y 0 en la derecha.\n"), draft);
        assertTrue(draft.contains("  left: [\"DNI\"]\n"), draft);
    }

    @Test
    @DisplayName("SPEC 82 and 101: a key repeated in both sides needs another column")
    void addsColumnsToTheKey() throws IOException {
        String draft = init("examples/report-agencies.xlsx", "examples/installments.csv");

        assertTrue(draft.contains("key:\n  left: [\"DNI\", \"CUOTA\"]\n  right: [\"DOCUMENTO\", \"NRO_CUOTA\"]\n"),
                draft);
        assertFalse(draft.contains("Claves repetidas"), draft);
    }

    @Test
    @DisplayName("SPEC 85, 86 and 87: matches the columns by name or by values and proposes their type")
    void matchesColumns() throws IOException {
        String left = write("left.csv", """
                DNI,Fecha Vto.,MONTO,CUOTAS,OFICINA,OBS
                04172893,05/03/2026,493.25,12,007,uno
                31860427,06/03/2026,974.27,24,012,dos
                00718294,25/03/2026,120,36,007,tres
                """);
        String right = write("right.csv", """
                DNI,IMPORTE,FECHA_VTO,CUOTAS,COD,CANAL
                31860427,974.270,2026-03-06,24,012,X
                00718294,120.00,2026-03-25,36,007,Y
                04172893,493.25,2026-03-05,12,007,Z
                """);

        String draft = init(left, right);

        String byValues = "  # Se llaman distinto: se emparejaron por sus valores.\n";
        assertTrue(draft.contains("""
                # Sin pareja, no se comparan. Izquierda: ["OBS"]. Derecha: ["CANAL"].
                compare:
                  - left: "Fecha Vto."
                    right: "FECHA_VTO"
                    type: date
                """ + byValues + """
                  - left: "MONTO"
                    right: "IMPORTE"
                    type: amount
                    tolerance: 0.01
                  - left: "CUOTAS"
                    right: "CUOTAS"
                    type: text
                """ + byValues + """
                  - left: "OFICINA"
                    right: "COD"
                    type: text
                totals:
                  - left: "MONTO"
                    right: "IMPORTE"
                report:
                """), draft);
    }

    @Test
    void codesWithAndWithoutZerosAreNotTheSameColumn() throws IOException {
        String draft = init(write("left.csv", "DNI,OFICINA\n01,007\n02,012\n"),
                write("right.csv", "DNI,COD\n01,7\n02,12\n"));

        assertTrue(draft.contains("Izquierda: [\"OFICINA\"]. Derecha: [\"COD\"]."), draft);
    }

    @Test
    @DisplayName("SPEC 84: a column with less than half of its values in common is not a reliable key")
    void rejectsKeyWithFewMatches() throws IOException {
        String left = write("left.csv", "DNI,TIPO\n01,A\n02,B\n03,A\n04,B\n05,A\n");

        assertTrue(init(left, write("few.csv", "DNI,TIPO\n01,A\n02,B\n13,A\n14,B\n15,A\n")).contains("  left: []"));

        Files.delete(Path.of(file("draft.yml")));
        assertTrue(init(left, write("half.csv", "DNI,TIPO\n01,A\n02,B\n03,A\n14,B\n15,A\n"))
                .contains("  left: [\"DNI\"]"));
    }

    @Test
    @DisplayName("SPEC 99: proposes the thousands separator only in the side that uses it")
    void detectsThousandsSeparator() throws IOException {
        String draft = init(write("left.csv", "DNI;MONTO\n01;1,301.90\n02;75.50\n"),
                write("right.csv", "DNI,MONTO\n01,1301.90\n02,75.50\n"));

        assertTrue(side(draft, "left").contains("  thousandsSeparator: \",\"\n"), draft);
        assertFalse(side(draft, "right").contains("thousandsSeparator"), draft);
        assertTrue(draft.contains("    type: amount\n"), draft);
    }

    @Test
    @DisplayName("SPEC 100: proposes the date format of each side and warns if it is ambiguous")
    void detectsDateFormat() throws IOException {
        String iso = write("iso.csv", "DNI,FECHA\n01,2026-03-05\n02,2026-03-25\n");
        String warning = "Sus fechas también se podrían leer como mes/día";

        String days = side(init(write("days.csv", "DNI,FECHA\n01,5/3/2026\n02,25/3/2026\n"), iso), "left");
        assertTrue(days.contains("  dateFormat: \"d/M/yyyy\"\n") && !days.contains(warning), days);

        Files.delete(Path.of(file("draft.yml")));
        String months = init(write("months.csv", "DNI,FECHA\n01,03/05/2026\n02,03/25/2026\n"), iso);
        assertTrue(side(months, "left").contains("  dateFormat: \"MM/dd/yyyy\"\n"), months);
        assertFalse(side(months, "right").contains("dateFormat"), months);
        assertTrue(months.contains("    type: date\n"), months);

        Files.delete(Path.of(file("draft.yml")));
        String doubt = side(init(write("doubt.csv", "DNI,FECHA\n01,05/03/2026\n02,06/03/2026\n"), iso), "left");
        assertTrue(doubt.contains(warning) && doubt.contains("  dateFormat: \"dd/MM/yyyy\"\n"), doubt);
    }

    @Test
    @DisplayName("SPEC 89: the draft finds the same as the configuration written by hand")
    void draftFindsTheSameAsTheExamples() throws IOException {
        ComparisonResult csv = compare(init("examples/left.csv", "examples/right.csv"));
        assertSameResult("example.yml", csv);

        Files.delete(Path.of(file("draft.yml")));
        ComparisonResult agencies = compare(init("examples/report-agencies.xlsx", "examples/installments.csv")
                .replace("\"SUBTOTAL\"]", "\"SUBTOTAL\", \"AGENCIA\", \"Generado\"]"));
        assertSameResult("example-agencies.yml", agencies);
    }

    private ComparisonResult compare(String draft) throws IOException {
        return new FileComparison().run(new ConfigReader().read(Path.of(write("config.yml", draft))));
    }

    private void assertSameResult(String example, ComparisonResult actual) {
        ComparisonResult expected = new FileComparison().run(new ConfigReader().read(Path.of("examples", example)));
        assertEquals(expected.onlyInLeft(), actual.onlyInLeft());
        assertEquals(expected.onlyInRight(), actual.onlyInRight());
        assertEquals(expected.differences(), actual.differences());
        assertEquals(expected.totals(), actual.totals());
        assertEquals(1, actual.differences().size());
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
