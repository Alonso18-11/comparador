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

    @Test
    @DisplayName("SPEC 137 and 138: asks about the amounts, and reads them as such if the user wants")
    void asksAboutAmounts() throws IOException {
        ReviewStep review = oddAmounts();
        assertEquals(List.of("MONTO parece una columna de montos, pero tiene 1 valor que no lo es: 'abc' en la fila 4"
                + " de la izquierda. Se compara como Texto, sin tolerancia ni suma."), texts(review));
        // As text, 850.0 and 850.00 are different.
        assertEquals(3, compare(review).differences().size());
        assertEquals(List.of(), compare(review).totals().sums());

        assertFalse(review.config().left().read().format().thousandsSeparator());

        answer(review, "MONTO", Answer.USE_AMOUNT);

        assertEquals(List.of("MONTO se compara como Monto. Lo que no es un monto saldrá como valor inválido."),
                texts(review));
        assertEquals(0, review.pendingCount());
        ComparisonResult result = compare(review);
        assertEquals(List.of(), result.differences());
        assertTrue(review.config().left().read().format().thousandsSeparator());
        assertFalse(review.config().right().read().format().thousandsSeparator());
        // 1,234.50 is an amount, although its separator was not detected.
        assertEquals(List.of("abc"), result.invalidAmountsLeft().stream().map(invalid -> invalid.value()).toList());
        assertEquals("2105.60", result.totals().sums().get(0).left().toPlainString());
        assertEquals(List.of(), review.unconfirmed());
        assertFalse(result.matches());
    }

    @Test
    @DisplayName("SPEC 139: the text can be kept, and the answer taken back")
    void keepsTheText() throws IOException {
        ReviewStep review = oddAmounts();
        answer(review, "MONTO", Answer.KEEP_TEXT);
        assertEquals(List.of("MONTO se compara como Texto, sin tolerancia ni suma."), texts(review));
        assertEquals(Type.TEXT, review.compared.get(0).type);
        assertEquals(List.of(), review.unconfirmed());

        review.takeBack(review.notices().get(0).id());
        assertEquals(1, review.pendingCount());

        answer(review, "MONTO", Answer.USE_AMOUNT);
        review.takeBack(review.notices().get(0).id());
        assertEquals(1, review.pendingCount());
        assertEquals(Type.TEXT, review.compared.get(0).type);
    }

    @Test
    @DisplayName("SPEC 140: without an answer, the result tells it")
    void tellsThatItWasNotConfirmed() throws IOException {
        assertEquals(List.of("MONTO se comparó como Texto, sin tolerancia ni suma, sin confirmar."),
                oddAmounts().unconfirmed());
        ReviewStep removed = oddAmounts();
        removed.remove(removed.compared.get(0));
        assertEquals(List.of(), removed.unconfirmed());
    }

    @Test
    @DisplayName("SPEC 141: with very few it only informs")
    void informsAboutAmounts() throws IOException {
        List<String> right = new ArrayList<>(List.of("DNI,IMPORTE"));
        for (int i = 0; i < 30; i++) {
            right.add((107 + i * 7 + i * i) + "," + i + ".50");
        }
        List<String> left = new ArrayList<>(right);
        left.set(0, "DNI,MONTO");
        left.set(3, "125," + "x".repeat(40));
        ReviewStep review = review(left, right);

        assertEquals(List.of("MONTO con IMPORTE tiene 1 valor que no es un monto: '" + "x".repeat(30)
                + "…' en la fila 4 de la izquierda. No va a cuadrar."), texts(review));
        assertEquals(List.of(), review.unconfirmed());
        answer(review, "MONTO", Answer.UNDERSTOOD);
        assertEquals(0, review.pendingCount());
        assertEquals(1, compare(review).invalidAmountsLeft().size());

        review.compared.get(0).type = Type.TEXT;
        assertEquals(List.of(), texts(review));
    }

    @Test
    @DisplayName("SPEC 142: the same text in both sides only matches if the column is text")
    void theSameTextIsNotAnAmount() throws IOException {
        List<String> rows = List.of("DNI,MONTO", "107,10.50", "112,N/A", "125,30.50", "131,40.50");
        ReviewStep review = review(rows, rows);
        assertTrue(texts(review).get(0).contains(
                "2 valores que no lo son: 'N/A' en la fila 3 de la izquierda, 'N/A' en la fila 3 de la derecha."));
        assertTrue(compare(review).matches());
        assertEquals(1, review.unconfirmed().size());

        answer(review, "MONTO", Answer.USE_AMOUNT);

        ComparisonResult result = compare(review);
        assertFalse(result.matches());
        assertEquals(List.of(1, 1), List.of(result.invalidAmountsLeft().size(), result.invalidAmountsRight().size()));
    }

    @Test
    @DisplayName("SPEC 145: choosing the type in the table also answers")
    void theTableAnswersAboutAmounts() throws IOException {
        ReviewStep review = oddAmounts();
        review.compared.get(0).type = Type.AMOUNT;

        assertEquals(0, review.pendingCount());
        assertEquals(List.of(), review.unconfirmed());
        assertEquals(1, compare(review).invalidAmountsLeft().size());

        review.compared.get(0).type = Type.TEXT;
        assertEquals(1, review.pendingCount());
        review.compared.get(0).type = Type.DATE;
        assertEquals(List.of(), texts(review));
    }

    @Test
    void showsOnlyTheFirstValuesThatAreNotAmounts() throws IOException {
        List<String> left = new ArrayList<>(List.of("DNI,MONTO"));
        List<String> right = new ArrayList<>(List.of("DNI,MONTO"));
        for (int i = 0; i < 14; i++) {
            left.add((107 + i * 7 + i * i) + (i < 7 ? ",x" + i : ",1.50"));
            right.add((107 + i * 7 + i * i) + ",1.50");
        }
        String text = texts(review(left, right)).get(0);
        assertTrue(text.contains("7 valores que no lo son: 'x0' en la fila 2"), text);
        assertTrue(text.contains("'x4' en la fila 6 de la izquierda y 2 más. Se compara"), text);
    }

    private ReviewStep oddAmounts() throws IOException {
        return review(
                List.of("DNI,MONTO", "107,\"1,234.50\"", "112,850.0", "125,abc", "131,21.10"),
                List.of("DNI,MONTO", "107,1234.50", "112,850.00", "125,30.50", "131,21.10"));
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
