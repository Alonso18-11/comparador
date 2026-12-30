package com.comparador.report;

import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.TotalColumns;
import com.comparador.compare.Totals;
import com.comparador.config.ComparisonConfig;
import com.comparador.data.DataTable;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/** Short result for the console and for evidence. Only quantities and totals: it never shows keys. */
public class SummaryReport {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final int LABEL_WIDTH = 20;
    private static final String LOST_ZEROS = "Ceros iniciales perdidos";

    public String create(ComparisonConfig config, ComparisonResult result, LocalDateTime date) {
        Totals totals = result.totals();
        // Column names can be long: every line uses the widest label so the numbers stay aligned.
        int width = totals.sums().stream()
                .mapToInt(sums -> sumLabel(sums, totals).length())
                .reduce(LABEL_WIDTH, Math::max);
        Map<String, String[]> sheets = recordsBySheet(result);
        width = sheets.keySet().stream().mapToInt(String::length).reduce(width, Math::max);
        if (!result.lostZeros().isEmpty()) {
            width = Math.max(width, LOST_ZEROS.length());
        }
        String sidesFormat = "%-" + width + "s %18s %18s%n";
        String countFormat = "%-" + width + "s %18s%n";
        StringBuilder text = new StringBuilder();
        text.append(String.format("Comparación: %s%n", config.name()));
        text.append(String.format("Fecha:       %s%n", DATE.format(date)));
        text.append(String.format("Izquierda:   %s%n", config.left().label()));
        text.append(String.format("Derecha:     %s%n%n", config.right().label()));

        text.append(String.format(sidesFormat, "", "Izquierda", "Derecha"));
        text.append(String.format(sidesFormat, "Registros", totals.leftCount(), totals.rightCount()));
        sheets.forEach((label, counts) -> text.append(String.format(sidesFormat, label, counts[0], counts[1])));
        OptionalInt leftSkipped = result.left().table().skippedRows();
        OptionalInt rightSkipped = result.right().table().skippedRows();
        if (leftSkipped.isPresent() || rightSkipped.isPresent()) {
            text.append(String.format(sidesFormat, "Filas ignoradas",
                    leftSkipped.orElse(0), rightSkipped.orElse(0)));
        }
        for (Totals.Sums sums : totals.sums()) {
            text.append(String.format(sidesFormat, sumLabel(sums, totals),
                    sums.left().toPlainString(), sums.right().toPlainString()));
        }
        text.append(String.format(sidesFormat, "Solo en este lado",
                result.onlyInLeft().size(), result.onlyInRight().size()));
        text.append(String.format(sidesFormat, "Claves duplicadas",
                duplicates(result.left()), duplicates(result.right())));
        text.append(String.format(sidesFormat, "Claves vacías",
                result.left().emptyKeyRowNumbers().size(), result.right().emptyKeyRowNumbers().size()));
        text.append(String.format(sidesFormat, "Montos inválidos",
                result.invalidAmountsLeft().size(), result.invalidAmountsRight().size()));
        if (config.keyTypes().contains(ColumnRule.Type.DATE)
                || config.rules().stream().anyMatch(rule -> rule.type() == ColumnRule.Type.DATE)) {
            text.append(String.format(sidesFormat, "Fechas inválidas",
                    result.invalidDatesLeft().size(), result.invalidDatesRight().size()));
        }
        text.append(System.lineSeparator());

        text.append(String.format(countFormat, "Claves comparadas", result.inBoth().size()));
        if (!result.lostZeros().isEmpty()) {
            text.append(String.format(countFormat, LOST_ZEROS, result.lostZeros().size()));
        }
        if (config.rules().stream().anyMatch(rule -> !rule.equivalents().isEmpty())) {
            text.append(String.format(countFormat, "Valores equivalentes", result.equivalents()));
        }
        text.append(String.format(countFormat + "%n", "Diferencias", result.differences().size()));

        notes(config, result).forEach(note -> text.append(String.format("%s%n%n", note)));
        text.append(String.format("Resultado: %s%n", result.matches() ? "CUADRA" : "NO CUADRA"));
        return text.toString();
    }

    /** Explains why the files do not match when no record has a problem. Empty in any other case. */
    public List<String> notes(ComparisonConfig config, ComparisonResult result) {
        Totals totals = result.totals();
        return !result.onlyTotalsDiffer() ? List.of() : totals.sums().stream().filter(sums -> !sums.match())
                .map(sums -> explain(sums, totals, config)).toList();
    }

    /** One line for each sheet, if a side was made of several. A sheet of the same name in both shares its line. */
    private Map<String, String[]> recordsBySheet(ComparisonResult result) {
        Map<String, String[]> lines = new LinkedHashMap<>();
        List<DataTable> sides = List.of(result.left().table(), result.right().table());
        for (int side = 0; side < sides.size(); side++) {
            for (DataTable.SheetRecords sheet : sides.get(side).sheets()) {
                lines.computeIfAbsent("  Hoja " + sheet.name(), label -> new String[] {"", ""})[side] =
                        String.valueOf(sheet.records());
            }
        }
        return lines;
    }

    private int duplicates(KeyIndex index) {
        return index.duplicateRowNumbers().size();
    }

    /** With a single pair of columns there is nothing to tell apart, so no name is needed. */
    public static String sumLabel(Totals.Sums sums, Totals totals) {
        return totals.sums().size() == 1 ? "Suma de montos" : "Suma de " + names(sums.columns());
    }

    private static String names(TotalColumns columns) {
        return columns.left().equals(columns.right()) ? columns.left() : columns.left() + " / " + columns.right();
    }

    /** Without this, the result would be NO CUADRA with no visible reason. */
    private String explain(Totals.Sums sums, Totals totals, ComparisonConfig config) {
        TotalColumns columns = sums.columns();
        String tolerance = sums.tolerance().toPlainString();
        String start = totals.sums().size() == 1 ? "Nota: " : "Nota sobre " + names(columns) + ": ";
        boolean compared = config.rules().stream()
                .anyMatch(rule -> rule.type() == ColumnRule.Type.AMOUNT
                        && rule.left().equals(columns.left())
                        && rule.right().equals(columns.right()));
        return start + (compared
                ? "cada monto está dentro de la tolerancia (" + tolerance
                        + "), pero las diferencias pequeñas se acumulan y los totales la superan."
                : "los totales no coinciden (tolerancia " + tolerance
                        + "). La columna que se suma no está en 'compare', por eso no hay detalle por registro.");
    }
}
