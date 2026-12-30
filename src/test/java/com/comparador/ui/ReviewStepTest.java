package com.comparador.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule.Type;
import com.comparador.compare.ComparisonResult;
import com.comparador.draft.ComparisonProposal;
import com.comparador.draft.SourceFile;
import com.comparador.ui.Notice.Answer;
import com.comparador.ui.ReviewStep.ColumnsRow;
import com.comparador.ui.ReviewStep.EquivalentRow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReviewStepTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("SPEC 117: the untouched proposal gives the same result as the console")
    void comparesTheExample() {
        ReviewStep review = review(
                Path.of("examples", "collections-report.csv"), Path.of("examples", "collections.csv"));

        assertEquals(List.of("3 registros perdieron los ceros iniciales. No van a cuadrar."), texts(review));
        assertEquals("Queda 1 punto por revisar. Puedes comparar igual.", review.status());
        assertEquals(List.of("Se llaman distinto y se emparejaron por sus valores: MONTO con IMPORTE."), review.notes());

        ComparisonResult result = compare(review);
        assertFalse(result.matches());
        assertEquals(List.of(1, 1, 3, 1), List.of(result.onlyInLeft().size(), result.onlyInRight().size(),
                result.lostZeros().size(), result.differences().size()));
        assertEquals("4651.30", result.totals().sums().get(0).left().toPlainString());
        assertEquals("4291.30", result.totals().sums().get(0).right().toPlainString());

        answer(review, "3 registros", Answer.UNDERSTOOD);
        assertEquals("", review.status());
        // They can still be looked at.
        assertEquals(List.of(Answer.SHOW), review.notices().get(0).answers());
    }

    @Test
    @DisplayName("SPEC 128: a suggested pair is compared only after accepting it")
    void asksAboutSuggestedPairs() throws IOException {
        ReviewStep review = states();
        assertEquals(List.of("ESTADO y EST no se están comparando. ¿Son la misma columna?"), texts(review));
        assertEquals(1, review.config().rules().size());

        answer(review, "ESTADO", Answer.COMPARE);
        assertEquals(List.of("ESTADO y EST se comparan."), texts(review));
        assertEquals(List.of("ESTADO PAGADO=PAG", "ESTADO PENDIENTE=PEN"),
                review.equivalents.stream().map(pair -> pair.column + " " + pair.left + "=" + pair.right).toList());
        assertTrue(compare(review).matches());

        review.takeBack(review.notices().get(0).id());
        assertEquals("Queda 1 punto por revisar. Puedes comparar igual.", review.status());
        assertEquals(1, review.compared.size());
        assertEquals(List.of(), review.equivalents);

        answer(review, "ESTADO", Answer.DO_NOT_COMPARE);
        assertEquals(List.of("ESTADO y EST no se comparan."), texts(review));
        assertEquals(1, review.config().rules().size());
    }

    @Test
    void forgetsASuggestionWhoseColumnIsUsedInAnotherRow() throws IOException {
        ReviewStep review = states();
        review.compared.add(new ColumnsRow("ESTADO", "MONTO", Type.TEXT));

        assertEquals(List.of("EST (derecha) no se va a comparar."), texts(review));
    }

    @Test
    void tellsWhichColumnsAreNotCompared() throws IOException {
        ReviewStep review = states();
        answer(review, "ESTADO", Answer.COMPARE);

        review.remove(review.compared.get(0));
        assertEquals(List.of("MONTO (izquierda) no se va a comparar.", "MONTO (derecha) no se va a comparar.",
                "ESTADO y EST se comparan."), texts(review));

        answer(review, "MONTO (izquierda)", Answer.UNDERSTOOD);
        assertEquals(1, review.pendingCount());
        // One more column is news.
        review.remove(review.key.get(0));
        assertTrue(texts(review).contains("DNI, MONTO (izquierda) no se van a comparar."), texts(review).toString());
        assertEquals(2, review.pendingCount());
    }

    @Test
    @DisplayName("SPEC 129: tells which rows would be ignored, how many and by which text")
    void asksAboutDoubtfulRows() throws IOException {
        ReviewStep review = review(
                List.of("COD,CLIENTE,MONTO", "A1,ANA,10.00", "Elaborado por QA,,", "A2,LUIS,20.00",
                        "Elaborado por QA,,", "A,,", "A3,EVA,30.00"),
                List.of("COD,CLIENTE,MONTO", "A1,ANA,10.00", "A2,LUIS,20.00", "A3,EVA,30.00"));

        assertEquals(List.of(
                "La fila 6 de la izquierda no parece un registro. No se puede ignorar porque hay registros que"
                        + " también empiezan con 'A'.",
                "Las filas 3, 5 de la izquierda no parecen registros. Se ignorarán 2 filas que empiezan con"
                        + " 'Elaborado por QA'. ¿Las ignoramos?"), texts(review));
        assertEquals(List.of(Answer.UNDERSTOOD), review.notices().get(0).answers());

        // Without an answer nothing is left out.
        assertEquals(6, review.config().left().read().rows().size());
        answer(review, "Las filas 3, 5", Answer.IGNORE);
        assertEquals(4, review.config().left().read().rows().size());
        assertTrue(texts(review).contains("Se ignorarán 2 filas de la izquierda que empiezan con 'Elaborado por QA'."));

        review.takeBack(review.notices().stream().filter(Notice::canChange).findFirst().orElseThrow().id());
        answer(review, "Las filas 3, 5", Answer.INCLUDE);
        assertEquals(6, review.config().left().read().rows().size());
        assertTrue(texts(review).contains("Se incluirán 2 filas de la izquierda que empiezan con 'Elaborado por QA'."));
    }

    @Test
    @DisplayName("SPEC 130: a row with another number of values is an error, and nothing done is lost")
    void keepsTheWorkAfterAnError() throws IOException {
        ReviewStep review = review(
                List.of("DNI,CLIENTE,MONTO", "107,ANA,10.00", "Nota", "112,LUIS,20.00", "125,EVA,30.00"),
                List.of("DNI,CLIENTE,MONTO", "107,ANA,10.00", "112,LUIS,20.00", "125,EVA,30.00"));
        review.compared.get(1).tolerance = "0.50";

        String error = assertThrows(ComparatorException.class, () -> compare(review)).getMessage();
        assertTrue(error.contains("La fila 3") && error.contains("cantidad de valores"), error);

        assertEquals("0.50", review.compared.get(1).tolerance);
        answer(review, "La fila 3", Answer.IGNORE_ONE);
        assertTrue(compare(review).matches());
    }

    @Test
    void asksOnlyAboutTheFirstDoubtfulRows() throws IOException {
        List<String> left = new ArrayList<>(List.of("DNI,CLIENTE,MONTO"));
        for (int i = 0; i < 12; i++) {
            left.addAll(List.of((100 + i * 7) + ",ANA" + i + ",10.00", (char) ('A' + i) + " nota,,",
                    (400 + i * 7) + ",EVA" + i + ",10.00"));
        }
        ReviewStep review = review(left, left);

        assertEquals(22, review.pendingCount());
        assertTrue(texts(review).contains("Hay 2 filas más de la izquierda que no parecen registros."
                + " Se leerán como registros: revisa el archivo."), texts(review).toString());
    }

    @Test
    @DisplayName("SPEC 131: asks how to read ambiguous dates, and uses day/month without an answer")
    void asksAboutDates() throws IOException {
        List<String> rows = List.of("DNI,FECHA", "107,05/03/2026", "112,06/04/2026");
        ReviewStep review = review(rows, rows);

        assertEquals(2, review.pendingCount());
        assertEquals("Las fechas de la izquierda se pueden leer de dos formas. Si no respondes, se leen como día/mes.",
                texts(review).get(0));
        assertTrue(compare(review).matches());

        answer(review, "Las fechas de la izquierda", Answer.MONTH_FIRST);
        assertEquals("MM/dd/yyyy", review.config().left().read().format().dateFormat());
        assertEquals("dd/MM/yyyy", review.config().right().read().format().dateFormat());
        assertEquals("Las fechas de la izquierda se leen como mes/día.", texts(review).get(1));
        assertEquals(2, compare(review).differences().size());
    }

    @Test
    @DisplayName("SPEC 132: equivalent values are only accepted in their column")
    void keepsEquivalentsInTheirColumn() throws IOException {
        ReviewStep review = review(
                List.of("DNI,ESTADO,TIPO", "107,ANULADO,ANULADO", "112,VIGENTE,NORMAL", "125,VIGENTE,NORMAL"),
                List.of("DNI,ESTADO,TIPO", "107,A,A", "112,VIGENTE,NORMAL", "125,VIGENTE,NORMAL"));
        assertEquals(List.of("ESTADO", "TIPO"), review.textColumns());

        review.equivalents.add(new EquivalentRow("ESTADO", " ANULADO ", "A"));

        ComparisonResult result = compare(review);
        assertFalse(result.matches());
        assertEquals(List.of("TIPO"),
                result.differences().stream().map(difference -> difference.rule().left()).toList());
    }

    @Test
    @DisplayName("SPEC 132: pairs with a value in common are a single group")
    void joinsPairsWithAValueInCommon() throws IOException {
        ReviewStep review = states();
        answer(review, "ESTADO", Answer.COMPARE);
        review.equivalents.add(new EquivalentRow("ESTADO", "PAGADO", "P"));
        review.equivalents.add(new EquivalentRow("ESTADO", "X", "Y"));
        review.equivalents.add(new EquivalentRow("ESTADO", "Y", "PEN"));

        assertEquals(List.of(List.of("PAGADO", "PAG", "P"), List.of("PENDIENTE", "PEN", "X", "Y")).stream()
                        .map(Set::copyOf).toList(),
                review.config().rules().get(1).equivalents().stream().map(Set::copyOf).toList());
    }

    @Test
    @DisplayName("SPEC 133: an incomplete proposal is not compared, and tells what to correct")
    void validates() throws IOException {
        ReviewStep review = states();
        assertTrue(review.problem().isEmpty());

        ColumnsRow row = new ColumnsRow(null, null, Type.TEXT);
        review.compared.add(row);
        assertProblem(review, "la fila 2 de 'Qué se compara': falta elegir la columna izquierda.");
        row.left = "ESTADO";
        assertProblem(review, "la fila 2 de 'Qué se compara': falta elegir la columna derecha.");
        row.right = "MONTO";
        assertProblem(review, "la columna derecha MONTO está repetida.");
        row.left = "MONTO";
        row.right = "EST";
        assertProblem(review, "la columna izquierda MONTO está repetida.");
        row.left = "ESTADO";
        assertTrue(review.problem().isEmpty());

        for (String tolerance : List.of("", "abc", "-1", "0,01")) {
            review.compared.get(0).tolerance = tolerance;
            assertProblem(review, "la fila 1 de 'Qué se compara': la tolerancia debe ser un número");
        }
        review.compared.get(0).tolerance = " 0 ";
        assertTrue(review.problem().isEmpty());

        EquivalentRow pair = new EquivalentRow(null, "", "");
        review.equivalents.add(pair);
        assertProblem(review, "la fila 1 de 'Valores equivalentes': falta elegir la columna.");
        pair.column = "MONTO";
        assertProblem(review, "MONTO no se compara como Texto.");
        pair.column = "ESTADO";
        assertProblem(review, "falta el valor izquierdo.");
        pair.left = "A";
        assertProblem(review, "falta el valor derecho.");
        pair.right = "A ";
        assertProblem(review, "los dos valores son iguales.");
        pair.right = "B";
        assertTrue(review.problem().isEmpty());

        review.key.clear();
        assertProblem(review, "Falta indicar qué identifica cada registro.");
    }

    @Test
    void theKeyCanBeCompletedByHand() throws IOException {
        ReviewStep review = review(
                List.of("DNI,CLIENTE", "107,ANA", "112,LUIS"), List.of("DOC,CLIENTE", "300,EVA", "400,RAUL"));
        assertEquals("No se encontró una clave confiable. Agrega las columnas que identifican cada registro.",
                texts(review).get(0));
        assertTrue(review.notices().get(0).answers().isEmpty());
        assertTrue(review.problem().isPresent());

        review.key.add(new ColumnsRow("DNI", "DOC", Type.TEXT));

        assertEquals(0, review.pendingCount(), texts(review).toString());
        assertEquals(2, compare(review).onlyInLeft().size());
    }

    @Test
    void theNoticesOfTheKeyDisappearWithAnotherKey() {
        ReviewStep review = review(
                Path.of("examples", "collections-report.csv"), Path.of("examples", "collections.csv"));

        ColumnsRow row = new ColumnsRow(null, null, Type.TEXT);
        review.key.add(row);
        assertTrue(texts(review).get(0).contains("ceros"));

        row.left = "MONTO";
        row.right = "IMPORTE";
        assertTrue(texts(review).stream().noneMatch(text -> text.contains("ceros")), texts(review).toString());

        review.remove(row);
        review.remove(review.key.get(1));
        assertTrue(texts(review).stream().noneMatch(text -> text.contains("ceros")), texts(review).toString());
    }

    @Test
    void tellsWhatWasDecidedWithoutAsking() throws IOException {
        ReviewStep review = review(
                List.of("N,DNI,FECHA", "1,107,05/03/2026", "SUBTOTAL,,", "2,112,06/04/2026", "3,125,07/04/2026"),
                List.of("DNI,FECHA", "107,2026-05-03", "112,2026-06-04", "125,2026-07-04"));

        assertEquals(List.of("Se ignora 1 fila de la izquierda que empieza con SUBTOTAL: fila 3.",
                "N (izquierda) solo numera las filas: no se compara.",
                "Las fechas de la izquierda se leen como mes/día, porque así coinciden con el otro archivo."),
                review.notes());
    }

    private ReviewStep states() throws IOException {
        return review(
                List.of("DNI,MONTO,ESTADO", "107,10.00,PAGADO", "112,20.00,PENDIENTE", "125,30.00,PAGADO",
                        "131,40.00,PENDIENTE"),
                List.of("DNI,MONTO,EST", "107,10.00,PAG", "112,20.00,PEN", "125,30.00,PAG", "131,40.00,PEN"));
    }

    private void assertProblem(ReviewStep review, String expected) {
        String problem = review.problem().orElseThrow();
        assertTrue(problem.contains(expected), problem);
    }

    private List<String> texts(ReviewStep review) {
        return review.notices().stream().map(Notice::text).toList();
    }

    /** Fails if that button is not offered. */
    private void answer(ReviewStep review, String start, Answer answer) {
        Notice notice = review.notices().stream()
                .filter(item -> item.text().startsWith(start)).findFirst().orElseThrow();
        assertTrue(notice.answers().contains(answer), notice.toString());
        review.answer(notice.id(), answer);
    }

    private ComparisonResult compare(ReviewStep review) {
        return new FileComparison().run(review.config());
    }

    private ReviewStep review(List<String> left, List<String> right) throws IOException {
        return review(Files.write(tempDir.resolve("left.csv"), left), Files.write(tempDir.resolve("right.csv"), right));
    }

    private ReviewStep review(Path left, Path right) {
        return new ReviewStep(ComparisonProposal.create(
                SourceFile.read(left), List.of(), SourceFile.read(right), List.of()));
    }
}
