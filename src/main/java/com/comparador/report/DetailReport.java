package com.comparador.report;

import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.InvalidValue;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.KeyPair;
import com.comparador.compare.RecordKey;
import com.comparador.compare.ValueDifference;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Lists every problem found, one per line, with only the data needed to locate it. */
class DetailReport {

    static final List<String> HEADER =
            List.of("tipo", "clave", "fila", "columna", "valor_izquierdo", "valor_derecho");

    List<List<String>> lines(ComparisonResult result) {
        List<List<String>> lines = new ArrayList<>();
        addMissing(lines, "Solo en izquierda", result.onlyInLeft(), result.left());
        addMissing(lines, "Solo en derecha", result.onlyInRight(), result.right());
        for (KeyPair pair : result.lostZeros()) {
            lines.add(List.of("Cero inicial perdido", text(pair.left()), "", "", text(pair.left()), text(pair.right())));
        }
        for (ValueDifference difference : result.differences()) {
            lines.add(List.of("Diferencia", text(difference.key()), "", columnName(difference.rule()),
                    difference.leftValue(), difference.rightValue()));
        }
        addKeyErrors(lines, "izquierda", result.left());
        addKeyErrors(lines, "derecha", result.right());
        addInvalidLeft(lines, "Monto inválido", result.invalidAmountsLeft(), result.left());
        addInvalidRight(lines, "Monto inválido", result.invalidAmountsRight(), result.right());
        addInvalidLeft(lines, "Fecha inválida", result.invalidDatesLeft(), result.left());
        addInvalidRight(lines, "Fecha inválida", result.invalidDatesRight(), result.right());
        return lines;
    }

    private void addMissing(List<List<String>> lines, String type, List<RecordKey> keys, KeyIndex index) {
        for (RecordKey key : keys) {
            lines.add(List.of(type, text(key), index.table().rowLabel(index.uniqueRows().get(key).number()), "", "", ""));
        }
    }

    private void addKeyErrors(List<List<String>> lines, String side, KeyIndex index) {
        index.duplicateRowNumbers().forEach((key, rows) -> lines.add(List.of("Clave duplicada en " + side,
                text(key), rows.stream().map(index.table()::rowLabel).collect(Collectors.joining(", ")), "", "", "")));
        for (long row : index.emptyKeyRowNumbers()) {
            lines.add(List.of("Clave vacía en " + side, "", index.table().rowLabel(row), "", "", ""));
        }
    }

    private void addInvalidLeft(
            List<List<String>> lines, String type, List<InvalidValue> values, KeyIndex index) {
        for (InvalidValue invalid : values) {
            lines.add(List.of(type + " en izquierda", text(invalid.key()),
                    index.table().rowLabel(invalid.rowNumber()), invalid.column(), invalid.value(), ""));
        }
    }

    private void addInvalidRight(
            List<List<String>> lines, String type, List<InvalidValue> values, KeyIndex index) {
        for (InvalidValue invalid : values) {
            lines.add(List.of(type + " en derecha", text(invalid.key()),
                    index.table().rowLabel(invalid.rowNumber()), invalid.column(), "", invalid.value()));
        }
    }

    private String text(RecordKey key) {
        return String.join(" | ", key.values());
    }

    private String columnName(ColumnRule rule) {
        return rule.left().equals(rule.right()) ? rule.left() : rule.left() + " / " + rule.right();
    }
}
