package com.comparador.report;

import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.Totals;
import com.comparador.config.ComparisonConfig;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.OptionalInt;

/** Short result for the console and for evidence. Only quantities and totals: it never shows keys. */
public class SummaryReport {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final String SIDES_FORMAT = "%-20s %18s %18s%n";
    private static final String COUNT_FORMAT = "%-20s %18s%n";

    public String create(ComparisonConfig config, ComparisonResult result, LocalDateTime date) {
        Totals totals = result.totals();
        StringBuilder text = new StringBuilder();
        text.append(String.format("Comparación: %s%n", config.name()));
        text.append(String.format("Fecha:       %s%n", DATE.format(date)));
        text.append(String.format("Izquierda:   %s%n", config.left().label()));
        text.append(String.format("Derecha:     %s%n%n", config.right().label()));

        text.append(String.format(SIDES_FORMAT, "", "Izquierda", "Derecha"));
        text.append(String.format(SIDES_FORMAT, "Registros", totals.leftCount(), totals.rightCount()));
        OptionalInt leftSkipped = result.left().table().skippedRows();
        OptionalInt rightSkipped = result.right().table().skippedRows();
        if (leftSkipped.isPresent() || rightSkipped.isPresent()) {
            text.append(String.format(SIDES_FORMAT, "Filas ignoradas",
                    leftSkipped.orElse(0), rightSkipped.orElse(0)));
        }
        totals.sums().ifPresent(sums -> text.append(String.format(SIDES_FORMAT, "Suma de montos",
                sums.left().toPlainString(), sums.right().toPlainString())));
        text.append(String.format(SIDES_FORMAT, "Solo en este lado",
                result.onlyInLeft().size(), result.onlyInRight().size()));
        text.append(String.format(SIDES_FORMAT, "Claves duplicadas",
                duplicates(result.left()), duplicates(result.right())));
        text.append(String.format(SIDES_FORMAT, "Claves vacías",
                result.left().emptyKeyRowNumbers().size(), result.right().emptyKeyRowNumbers().size()));
        text.append(String.format(SIDES_FORMAT, "Montos inválidos",
                result.invalidAmountsLeft().size(), result.invalidAmountsRight().size()));
        if (config.rules().stream().anyMatch(rule -> rule.type() == ColumnRule.Type.DATE)) {
            text.append(String.format(SIDES_FORMAT, "Fechas inválidas",
                    result.invalidDatesLeft().size(), result.invalidDatesRight().size()));
        }
        text.append(System.lineSeparator());

        text.append(String.format(COUNT_FORMAT, "Claves comparadas", result.inBoth().size()));
        text.append(String.format(COUNT_FORMAT + "%n", "Diferencias", result.differences().size()));

        if (result.onlyTotalsDiffer()) {
            text.append(String.format("%s%n%n", explainTotals(config, totals)));
        }
        text.append(String.format("Resultado: %s%n", result.matches() ? "CUADRA" : "NO CUADRA"));
        return text.toString();
    }

    private int duplicates(KeyIndex index) {
        return index.duplicateRowNumbers().size();
    }

    /** Without this, the result would be NO CUADRA with no visible reason. */
    private String explainTotals(ComparisonConfig config, Totals totals) {
        String tolerance = totals.sums().map(sums -> sums.tolerance().toPlainString()).orElse("0");
        boolean compared = config.totals().stream().anyMatch(columns -> config.rules().stream()
                .anyMatch(rule -> rule.type() == ColumnRule.Type.AMOUNT
                        && rule.left().equals(columns.left())
                        && rule.right().equals(columns.right())));
        return compared
                ? "Nota: cada monto está dentro de la tolerancia (" + tolerance
                        + "), pero las diferencias pequeñas se acumulan y los totales la superan."
                : "Nota: los totales no coinciden (tolerancia " + tolerance
                        + "). La columna que se suma no está en 'compare', por eso no hay detalle por registro.";
    }
}
