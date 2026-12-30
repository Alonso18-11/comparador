package com.comparador.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ColumnRule.Type;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.TotalColumns;
import com.comparador.config.ComparisonConfig;
import com.comparador.csv.CsvSource;
import com.comparador.draft.ComparisonProposal;
import com.comparador.draft.SourceFile;
import com.comparador.ui.Problem.Group;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResultViewTest {

    private static final Optional<Group> ALL = Optional.empty();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 117: the collections example, from the files to the table")
    void showsTheExample() {
        ResultView view = example();

        assertEquals("NO CUADRA", view.verdict());
        assertEquals("6 problemas encontrados", view.explanation());
        assertEquals(List.of("Registros 7 7 = Igual", "Suma de montos 4651.30 4291.30 ≠ Distinta"), summary(view));
        assertEquals(List.of(
                "Solo en izquierda | 33218840, 2026-02-20 | 11 | — | — | —",
                "Solo en derecha | 52011873, 2026-02-22 | 8 | — | — | —",
                "Cero inicial perdido | 06051236, 2026-01-05 | 5 | DNI/RUC con DOCUMENTO | 06051236 | 6051236",
                "Cero inicial perdido | 06051236, 2026-02-05 | 6 | DNI/RUC con DOCUMENTO | 06051236 | 6051236",
                "Cero inicial perdido | 00718294, 2026-01-15 | 10 | DNI/RUC con DOCUMENTO | 00718294 | 718294",
                "Diferencia | 06051236, 2026-02-05 | 6 | MONTO con IMPORTE | 150.00 | 105.00"), table(view, ALL, ""));
        assertEquals("{ONLY_IN_LEFT=1, ONLY_IN_RIGHT=1, LOST_ZEROS=3, DIFFERENCES=1}", view.groups().toString());
        assertEquals(3, view.problems(ALL, "6051236").size());
        assertEquals(List.of(), view.notes());
    }

    @Test
    void showsBothRecordsOfAProblem() {
        ResultView view = example();

        assertEquals(List.of("DNI/RUC con DOCUMENTO | 06051236 | 6051236 | ≠ Perdió el cero inicial",
                        "FECHA PAGO con FEC_PAGO | 05/02/2026 | 2026 - 02 - 05 | Igual",
                        "MONTO con IMPORTE | 150.00 | 105.00 | ≠ Distinto"),
                detail(view, view.problems(Optional.of(Group.DIFFERENCES), "").get(0)));
        assertEquals(List.of("DNI/RUC con DOCUMENTO | 33218840 | — | No está en la derecha",
                        "FECHA PAGO con FEC_PAGO | 20/02/2026 | — | No está en la derecha",
                        "MONTO con IMPORTE | 410.00 | — | No está en la derecha"),
                detail(view, view.problems(Optional.of(Group.ONLY_IN_LEFT), "").get(0)));
    }

    @Test
    @DisplayName("SPEC 118: equal files")
    void showsEqualFiles() throws IOException {
        List<String> rows = List.of("DNI,MONTO", "107,10.00", "112,20.00");
        ResultView view = compare(rows, rows, List.of(amount("0.01")), true);

        assertEquals("CUADRA", view.verdict());
        assertEquals("Los 2 registros coinciden.", view.explanation());
        assertEquals(0, view.problemCount());
        assertEquals("No hay problemas que listar.", view.emptyMessage(""));
        assertEquals("No hay problemas que listar.", view.emptyMessage("107"));
        assertEquals(List.of("Registros 2 2 = Igual", "Suma de montos 30.00 30.00 = Igual"), summary(view));
    }

    @Test
    @DisplayName("SPEC 119: a lost zero with another amount are two problems")
    void listsEveryProblemOfARecord() throws IOException {
        ResultView view = compare(List.of("DNI,MONTO", "0107,10.00"), List.of("DNI,MONTO", "107,15.00"),
                List.of(amount("0.01")), false);

        assertEquals(List.of("Cero inicial perdido | 0107 | 2 | DNI | 0107 | 107",
                "Diferencia | 0107 | 2 | MONTO | 10.00 | 15.00"), table(view, ALL, ""));
    }

    @Test
    @DisplayName("SPEC 120: duplicate and empty keys and invalid values have their own group")
    void listsDataErrors() throws IOException {
        ResultView view = compare(
                List.of("DNI,MONTO,FECHA", "107,abc,05/03/2026", "112,20.00,05/03/2026", "112,21.00,05/03/2026",
                        ",30.00,05/03/2026"),
                List.of("DNI,MONTO,FECHA", "107,10.00,99/99/2026", "112,20.00,05/03/2026"),
                List.of(amount("0.01"), ColumnRule.date("FECHA", "FECHA")), false);

        assertEquals("{ONLY_IN_LEFT=0, ONLY_IN_RIGHT=0, LOST_ZEROS=0, DIFFERENCES=0, DUPLICATE_KEYS=1, EMPTY_KEYS=1,"
                + " INVALID_VALUES=2}", view.groups().toString());
        assertEquals(List.of("Clave duplicada en izquierda | 112 | 3, 4 | — | — | —",
                "Clave vacía en izquierda |  | 5 | — | — | —",
                "Monto inválido en izquierda | 107 | 2 | MONTO | abc | —",
                "Fecha inválida en derecha | 107 | 2 | FECHA | — | 99/99/2026"), table(view, ALL, ""));

        // There are several records, so none of them is shown as if it were the right one.
        assertEquals(List.of(), view.detail(view.problems(Optional.of(Group.DUPLICATE_KEYS), "").get(0)));
        assertEquals(List.of("DNI |  | — | No se pudo comparar", "MONTO | 30.00 | — | No se pudo comparar",
                        "FECHA | 05/03/2026 | — | No se pudo comparar"),
                detail(view, view.problems(Optional.of(Group.EMPTY_KEYS), "").get(0)));
        List<String> invalid = List.of("DNI | 107 | 107 | Igual", "MONTO | abc | 10.00 | ≠ Monto inválido",
                "FECHA | 05/03/2026 | 99/99/2026 | ≠ Fecha inválida");
        assertEquals(invalid, detail(view, view.problems(Optional.of(Group.INVALID_VALUES), "").get(0)));
        assertEquals(invalid, detail(view, view.problems(Optional.of(Group.INVALID_VALUES), "").get(1)));
    }

    @Test
    @DisplayName("SPEC 121: when only the totals differ, the note of the console explains it")
    void explainsTotals() throws IOException {
        ResultView view = compare(List.of("DNI,MONTO", "107,10.00", "112,20.00"),
                List.of("DNI,MONTO", "107,10.01", "112,20.01"), List.of(amount("0.01")), true);

        assertEquals("NO CUADRA", view.verdict());
        assertEquals("Los registros coinciden, pero las sumas no.", view.explanation());
        assertEquals(0, view.problemCount());
        assertTrue(view.emptyMessage("").contains("las diferencias pequeñas se acumulan"), view.emptyMessage(""));
        assertEquals(1, view.notes().size());
    }

    @Test
    @DisplayName("SPEC 122: the group and the search are combined")
    void filtersAndSearches() {
        ResultView view = example();

        assertEquals(2, view.problems(Optional.of(Group.LOST_ZEROS), " 06051236 ").size());
        assertEquals(1, view.problems(Optional.of(Group.DIFFERENCES), "6051236").size());
        assertEquals(0, view.problems(Optional.of(Group.ONLY_IN_LEFT), "6051236").size());
        assertEquals("Ningún problema coincide con la búsqueda.", view.emptyMessage("6051236"));
    }

    @Test
    void theSearchFindsTheKeyOfTheRightSide() throws IOException {
        // Here the left side lost the zero.
        ResultView view = compare(List.of("DNI,MONTO", "107,10.00"), List.of("DNI,MONTO", "0107,15.00"),
                List.of(amount("0.01")), false);

        assertEquals(2, view.problems(ALL, "0107").size());
    }

    @Test
    void tellsAcceptedDifferencesApart() throws IOException {
        ResultView view = compare(
                List.of("DNI,MONTO,ESTADO,SEDE,NOTA", "107,10.00,PAGADO,LIMA,x", "112,20.00,PAGADO,LIMA,x"),
                List.of("DNI,MONTO,EST,ZONA", "107,10.01,PAG,NORTE", "112,99.00,PAG,NORTE"),
                List.of(amount("0.01"), ColumnRule.text("ESTADO", "EST", List.of(List.of("PAGADO", "PAG")))), true,
                List.of(new ComparisonProposal.Columns("SEDE", "ZONA", Type.TEXT)));

        assertEquals(List.of("DNI | 112 | 112 | Igual", "MONTO | 20.00 | 99.00 | ≠ Distinto",
                        "ESTADO con EST | PAGADO | PAG | Equivalente", "SEDE con ZONA | LIMA | NORTE | No se compara",
                        "NOTA | x | — | No se compara"),
                detail(view, view.problems(ALL, "").get(0)));
    }

    @Test
    void showsAcceptedTolerances() throws IOException {
        ResultView view = compare(List.of("DNI,MONTO,ESTADO", "107,10.00,A"), List.of("DNI,MONTO,ESTADO", "107,10.01,B"),
                List.of(amount("0.01"), ColumnRule.text("ESTADO", "ESTADO")), true);

        assertEquals("MONTO | 10.00 | 10.01 | Dentro de la tolerancia",
                detail(view, view.problems(ALL, "").get(0)).get(1));
        assertEquals("Suma de montos 10.00 10.01 = Dentro de la tolerancia", summary(view).get(1));
    }

    @Test
    @DisplayName("SPEC 131: tells which dates were read without confirmation")
    void showsWhatWasNotConfirmed() throws IOException {
        List<String> rows = List.of("DNI,FECHA", "107,05/03/2026", "112,06/04/2026");
        ReviewStep review = review(csv("left.csv", rows), csv("right.csv", rows));
        assertEquals(List.of("Las fechas de la izquierda se leyeron como día/mes, sin confirmar.",
                "Las fechas de la derecha se leyeron como día/mes, sin confirmar."), view(review).notes());

        review.answer(review.notices().get(0).id(), Notice.Answer.DAY_FIRST);
        assertEquals(List.of("Las fechas de la derecha se leyeron como día/mes, sin confirmar."), view(review).notes());

        review.answer("right-dates", Notice.Answer.DAY_FIRST);
        assertEquals(List.of(), view(review).notes());
    }

    @Test
    void showsIgnoredRows() throws IOException {
        ResultView view = view(review(
                csv("left.csv", List.of("DNI,MONTO", "107,10.00", "112,20.00", "TOTAL,30.00")),
                csv("right.csv", List.of("DNI,MONTO", "107,10.00", "112,20.00"))));

        assertEquals("Filas ignoradas 1 0 ", summary(view).get(1));
    }

    @Test
    @DisplayName("SPEC 123: a change after comparing discards the result")
    void discardsTheResultAfterAChange() {
        ComparisonStep step = new ComparisonStep();
        assertTrue(step.finished(step.start(), example()));
        assertTrue(step.result().isPresent());

        step.discard();

        assertTrue(step.result().isEmpty());
    }

    @Test
    @DisplayName("SPEC 127: a cancelled comparison stops, and its late result is discarded")
    void cancels() {
        ComparisonStep step = new ComparisonStep();
        ComparisonStep.Run run = step.start();
        assertTrue(step.isRunning());
        List<FileComparison.Stage> stages = new ArrayList<>();

        assertThrows(CancellationException.class, () -> new FileComparison().run(exampleReview().config(), stage -> {
            run.checkpoint(stage);
            stages.add(stage);
            step.discard();
        }));

        assertEquals(List.of(FileComparison.Stage.READ_LEFT), stages);
        assertFalse(step.isRunning());
        assertFalse(step.finished(run, example()));
        assertFalse(step.failed(run));
        assertTrue(step.result().isEmpty());

        // An old one does not replace the one that is running.
        ComparisonStep.Run second = step.start();
        assertFalse(step.finished(run, example()));
        assertTrue(step.finished(second, example()));
    }

    @Test
    void reportsEveryStageInOrder() {
        List<FileComparison.Stage> stages = new ArrayList<>();
        new FileComparison().run(exampleReview().config(), stages::add);
        assertEquals(List.of(FileComparison.Stage.values()), stages);
    }

    private List<String> summary(ResultView view) {
        return view.summary().stream().map(line ->
                String.join(" ", line.label(), line.left(), line.right(), line.outcome())).toList();
    }

    private List<String> table(ResultView view, Optional<Group> group, String search) {
        return view.problems(group, search).stream().map(problem -> String.join(" | ", problem.description(),
                problem.key(), problem.rows(), problem.column(), problem.left(), problem.right())).toList();
    }

    private List<String> detail(ResultView view, Problem problem) {
        return view.detail(problem).stream().map(line -> {
            assertEquals(line.outcome().startsWith("≠"), line.different());
            return String.join(" | ", line.column(), line.left(), line.right(), line.outcome());
        }).toList();
    }

    private static ColumnRule amount(String tolerance) {
        return ColumnRule.amount("MONTO", "MONTO", new BigDecimal(tolerance));
    }

    private ResultView compare(List<String> left, List<String> right, List<ColumnRule> rules, boolean totals)
            throws IOException {
        return compare(left, right, rules, totals, List.of());
    }

    private ResultView compare(List<String> left, List<String> right, List<ColumnRule> rules, boolean totals,
            List<ComparisonProposal.Columns> notCompared) throws IOException {
        ComparisonConfig config = new ComparisonConfig("Prueba", CsvSource.withDefaults(csv("left.csv", left)),
                CsvSource.withDefaults(csv("right.csv", right)), List.of("DNI"), List.of("DNI"), rules,
                totals ? List.of(new TotalColumns("MONTO", "MONTO")) : List.of(), tempDir);
        return new ResultView(config, new FileComparison().run(config), List.of(), notCompared);
    }

    private ResultView example() {
        return view(exampleReview());
    }

    private ReviewStep exampleReview() {
        return review(Path.of("examples", "collections-report.csv"), Path.of("examples", "collections.csv"));
    }

    private ReviewStep review(Path left, Path right) {
        return new ReviewStep(ComparisonProposal.create(
                SourceFile.read(left), List.of(), SourceFile.read(right), List.of()));
    }

    private ResultView view(ReviewStep review) {
        ComparisonResult result = new FileComparison().run(review.config());
        return new ResultView(review.config(), result, review.unconfirmed(), review.notComparedPairs());
    }

    private Path csv(String name, List<String> lines) throws IOException {
        return Files.write(tempDir.resolve(name), lines);
    }
}
