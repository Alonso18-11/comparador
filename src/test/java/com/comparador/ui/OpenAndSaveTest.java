package com.comparador.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ColumnRule.Type;
import com.comparador.compare.TotalColumns;
import com.comparador.config.ComparisonConfig;
import com.comparador.config.ConfigReader;
import com.comparador.csv.CsvSource;
import com.comparador.data.TableSource;
import com.comparador.draft.ComparisonProposal;
import com.comparador.draft.SourceFile;
import com.comparador.report.SummaryReport;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpenAndSaveTest {

    private static final LocalDateTime DATE = LocalDateTime.of(2026, 1, 5, 9, 8, 7);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 126: the console reads the saved configuration and gives the same result")
    void savesTheConfiguration() {
        ResultView view = example();
        assertEquals("collections-report_contra_collections_20260105_090807.local.yml",
                SavedFile.CONFIG.proposedName(view, DATE));

        Path file = SavedFile.CONFIG.save(tempDir.resolve("pagos.local.yml"), view, DATE);

        ComparisonConfig config = new ConfigReader().read(file);
        assertEquals(summary(view.config().withSources(config.left(), config.right())), summary(config));
        assertTrue(summary(config).contains("4291.30"), summary(config));
    }

    @Test
    void theSavedConfigurationTellsWhatWasNotConfirmed() throws IOException {
        List<String> rows = List.of("DNI,FECHA", "107,05/03/2026", "112,06/04/2026");
        ReviewStep review = proposal(csv("left.csv", rows), csv("right.csv", rows));

        Path file = SavedFile.CONFIG.save(tempDir.resolve("a.yml"), compare(review), DATE);

        assertEquals("# Las fechas de la izquierda se leyeron como día/mes, sin confirmar.",
                Files.readAllLines(file).get(0));
    }

    @Test
    @DisplayName("SPEC 140: the saved configuration tells that the amounts were compared as text")
    void theSavedConfigurationTellsAboutAmounts() throws IOException {
        Path right = csv("right.csv", List.of("DNI,MONTO", "107,1234.50", "112,30.50", "125,40.50"));
        Path left = csv("left.csv", List.of("DNI,MONTO", "107,\"1,234.50\"", "112,abc", "125,40.50"));
        ReviewStep review = proposal(left, right);
        Path file = SavedFile.CONFIG.save(tempDir.resolve("a.yml"), compare(review), DATE);
        assertEquals("# MONTO se comparó como Texto, sin tolerancia ni suma, sin confirmar.",
                Files.readAllLines(file).get(0));

        // As an amount, the console also needs the separator.
        review.answer(review.notices().get(0).id(), Notice.Answer.USE_AMOUNT);
        file = SavedFile.CONFIG.save(tempDir.resolve("b.yml"), compare(review), DATE);
        ComparisonConfig saved = new ConfigReader().read(file);
        assertEquals(1, new FileComparison().run(saved).invalidAmountsLeft().size());
        assertEquals("name:", Files.readAllLines(file).get(0).substring(0, 5));
    }

    @Test
    void savesTheExcel() throws IOException {
        ResultView view = example();
        assertEquals("collections-report_contra_collections_20260105_090807.xlsx",
                SavedFile.EXCEL.proposedName(view, DATE));

        // The extension is added if the user deleted it.
        Path file = SavedFile.EXCEL.save(tempDir.resolve("resultado"), view, DATE);

        assertEquals("resultado.xlsx", file.getFileName().toString());
        try (InputStream in = Files.newInputStream(file); Workbook workbook = WorkbookFactory.create(in)) {
            // The 7 records of the left, the one that is only in the right, and the header.
            assertEquals(9, workbook.getSheet("Registros").getPhysicalNumberOfRows());
        }
        assertTrue(SavedFile.EXCEL.saved(file).contains("todos los registros"));
    }

    @Test
    @DisplayName("SPEC 136: an existing file is not replaced, and the message explains it")
    void neverReplaces() throws IOException {
        ResultView view = example();
        for (SavedFile kind : SavedFile.values()) {
            Path file = Files.writeString(tempDir.resolve("mío" + kind.extension), "importante");
            // Without the extension it is the same file.
            for (Path chosen : List.of(file, tempDir.resolve("mío"))) {
                ComparatorException error =
                        assertThrows(ComparatorException.class, () -> kind.save(chosen, view, DATE));
                assertTrue(error.getMessage().contains("aunque Windows haya preguntado"), error.getMessage());
            }
            assertEquals("importante", Files.readString(file));
        }
    }

    @Test
    void explainsAFolderThatDoesNotExist() {
        ResultView view = example();
        for (SavedFile kind : SavedFile.values()) {
            ComparatorException error = assertThrows(ComparatorException.class,
                    () -> kind.save(tempDir.resolve("no-existe").resolve("a" + kind.extension), view, DATE));
            assertTrue(error.getMessage().contains("Revisa que la carpeta exista"), error.getMessage());
        }
    }

    @Test
    @DisplayName("SPEC 134: a configuration with a query is explained, even without its password")
    void explainsQueries() throws IOException {
        for (String side : List.of("left", "right")) {
            String other = side.equals("left") ? "right" : "left";
            Path file = config(side + ": {type: query, url: \"jdbc:x\", passwordEnv: NO_EXISTE_9, queryFile: q.sql}",
                    other + ": {path: a.csv}");

            ComparatorException error = assertThrows(ComparatorException.class, () -> OpenedConfig.read(file));

            assertTrue(error.getMessage().contains(side.equals("left")
                    ? "usa una query en la izquierda" : "usa una query en la derecha"), error.getMessage());
            assertTrue(error.getMessage().contains("línea de comandos"), error.getMessage());
        }
    }

    @Test
    @DisplayName("SPEC 134: another file can be chosen instead of a missing one, with the same options")
    void replacesAMissingFile() throws IOException {
        Path right = csv("right.csv", List.of("DNI,MONTO", "107,10.00"));
        Path file = config("left: {path: \"" + slashes(tempDir.resolve("borrado.csv"))
                + "\", delimiter: \";\", firstRow: 2}", "right: {path: \"" + slashes(right) + "\"}");
        FilesStep files = new FilesStep();
        files.open(OpenedConfig.read(file));
        read(files.left, null);
        read(files.right, null);

        assertEquals(FileSide.State.FAILED, files.left.state());
        assertTrue(files.left.error().contains("borrado.csv"), files.left.error());
        assertEquals(FileSide.State.READY, files.right.state());
        assertFalse(files.canContinue());

        read(files.left, csv("nuevo.csv", List.of("Título", "DNI;MONTO", "107;10.00")));

        assertTrue(files.canContinue());
        assertEquals(1, files.left.selection().orElseThrow().records());
        assertEquals(2, files.left.selection().orElseThrow().firstRow());
        assertTrue(compare(files.openedReview().orElseThrow()).matches());
    }

    @Test
    void doesNotReadAnExcelAsCsv() {
        CsvSource options = CsvSource.withDefaults(Path.of("a.csv"));
        ComparatorException error = assertThrows(ComparatorException.class,
                () -> ConfiguredFile.read(options, Path.of("examples", "report.xlsx")));
        assertTrue(error.getMessage().contains("espera un CSV"), error.getMessage());
    }

    @Test
    @DisplayName("SPEC 135: opening and saving keeps the options that the window does not show")
    void keepsOptions() {
        for (String example : List.of("example-months.yml", "example-agencies.yml", "example-collections.yml")) {
            FilesStep files = open(Path.of("examples", example));
            ReviewStep review = files.openedReview().orElseThrow();
            assertEquals(Optional.empty(), review.problem());

            Path saved = SavedFile.CONFIG.save(tempDir.resolve(example), compare(review), DATE);

            ComparisonConfig before = new ConfigReader().read(Path.of("examples", example));
            ComparisonConfig after = new ConfigReader().read(saved);
            assertEquals(new ComparisonConfig(before.name(), absolute(before.left()), absolute(before.right()),
                    before.leftKey(), before.rightKey(), before.keyTypes(), before.rules(), before.totals(),
                    before.reportDirectory().toAbsolutePath(), before.excelReport()), after);
        }
    }

    @Test
    void showsTheSheetsOfTheConfiguration() {
        FilesStep files = open(Path.of("examples", "example-months.yml"));
        assertTrue(files.left.path().isAbsolute() && files.right.path().isAbsolute());
        assertEquals(List.of("Enero", "Febrero"), files.left.configured().orElseThrow().sheets());
        assertEquals(List.of(), files.right.configured().orElseThrow().sheets());
    }

    @Test
    void otherTotalsAreKeptUntilTheAmountsChange() throws IOException {
        Path left = csv("left.csv", List.of("DNI,A,B,C", "107,1.00,2.00,x"));
        Path file = config("left: {path: \"" + slashes(left) + "\"}", "right: {path: \"" + slashes(left) + "\"}",
                "compare: [{left: A, right: A, type: amount, tolerance: 0.5}, {left: C, right: C, type: text,"
                        + " equivalents: [[x, y, z]]}]", "totals: {left: B, right: B}");
        ReviewStep review = open(file).openedReview().orElseThrow();

        assertEquals(List.of(ColumnRule.amount("A", "A", new BigDecimal("0.5")),
                ColumnRule.text("C", "C", List.of(List.of("x", "y", "z")))), review.config().rules());
        assertEquals(List.of(new TotalColumns("B", "B")), review.config().totals());
        assertEquals(List.of("B (izquierda) no se va a comparar.", "B (derecha) no se va a comparar."),
                review.notices().stream().map(Notice::text).toList());

        review.compared.get(0).tolerance = "0.7";
        assertEquals(List.of(new TotalColumns("B", "B")), review.config().totals());

        review.compared.add(new ReviewStep.ColumnsRow("B", "B", Type.AMOUNT));
        assertEquals(List.of(new TotalColumns("A", "A"), new TotalColumns("B", "B")), review.config().totals());
    }

    @Test
    void withoutTheConfigurationFilesAreLookedAtAgain() {
        FilesStep files = open(Path.of("examples", "example-collections.yml"));
        assertTrue(files.opened().isPresent());

        files.closeConfig();

        assertTrue(files.opened().isEmpty());
        assertTrue(files.left.options().isEmpty() && files.right.options().isEmpty());
        assertTrue(files.openedReview().isEmpty());
    }

    @Test
    void ignoresTheConfiguredFileOfAnEarlierChoice() {
        FileSide side = new FileSide();
        CsvSource source = CsvSource.withDefaults(Path.of("examples", "left.csv"));
        int first = side.startReading(source.path());
        side.startReading(Path.of("otro.csv"));

        side.loaded(first, ConfiguredFile.read(source, source.path()));

        assertEquals(FileSide.State.READING, side.state());
    }

    /** What the window does, without the background. */
    private void read(FileSide side, Path other) {
        Path path = other == null ? ConfiguredFile.pathOf(side.options().orElseThrow()) : other;
        int attempt = side.startReading(path);
        try {
            side.loaded(attempt, ConfiguredFile.read(side.options().orElseThrow(), path));
        } catch (ComparatorException e) {
            side.failed(attempt, e);
        }
    }

    private FilesStep open(Path config) {
        FilesStep files = new FilesStep();
        files.open(OpenedConfig.read(config));
        read(files.left, null);
        read(files.right, null);
        assertTrue(files.canContinue(), files.status());
        return files;
    }

    private TableSource absolute(TableSource source) {
        return ConfiguredFile.read(source, ConfiguredFile.pathOf(source).toAbsolutePath()).source();
    }

    private String summary(ComparisonConfig config) {
        return new SummaryReport().create(config, new FileComparison().run(config), DATE);
    }

    private ResultView example() {
        return compare(proposal(Path.of("examples", "collections-report.csv"), Path.of("examples", "collections.csv")));
    }

    private ReviewStep proposal(Path left, Path right) {
        return new ReviewStep(ComparisonProposal.create(
                SourceFile.read(left), List.of(), SourceFile.read(right), List.of()));
    }

    private ResultView compare(ReviewStep review) {
        ComparisonConfig config = review.config();
        return new ResultView(config, new FileComparison().run(config), review.unconfirmed(), List.of());
    }

    private Path config(String... lines) throws IOException {
        return Files.writeString(tempDir.resolve("config-" + System.nanoTime() + ".yml"), "name: Prueba\n"
                + "key: {left: [DNI], right: [DNI]}\nreport: {path: reports}\n" + String.join("\n", lines) + "\n");
    }

    private static String slashes(Path path) {
        return path.toString().replace('\\', '/');
    }

    private Path csv(String name, List<String> lines) throws IOException {
        return Files.write(tempDir.resolve(name), lines);
    }
}
