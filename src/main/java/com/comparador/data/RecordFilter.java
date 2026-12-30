package com.comparador.data;

import com.comparador.ComparatorException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;

/**
 * Separates the records of a report from its totals and notes. A label matches a row whose first value with
 * data starts with it, without distinguishing upper and lower case.
 *
 * @param path file the rows came from, to name it in the errors
 * @param skipRows labels of rows that are not records, wherever they are
 * @param totalLabel label of the totals row, which must be the last one
 */
public record RecordFilter(Path path, List<String> skipRows, Optional<String> totalLabel) {

    /**
     * Numbers of the rows that are not records, with the empty ones next to them: reports leave blank lines
     * around subtotals. An empty row between two records is not included, because a record could be missing
     * there.
     *
     * @param firstRow where the table starts
     * @param rows without the empty ones
     */
    public Set<Long> findSkipped(long firstRow, List<DataRow> rows) {
        Set<Long> skipped = new HashSet<>();
        long previous = firstRow;
        for (DataRow row : rows) {
            boolean skip = skipRows.stream().anyMatch(text -> startsWith(row, text));
            if (skip || skipped.contains(previous)) {
                LongStream.range(previous + 1, row.number()).forEach(skipped::add);
            }
            if (skip) {
                skipped.add(row.number());
            }
            previous = row.number();
        }
        return skipped;
    }

    /**
     * Fails if there is data after the totals row, because those records would not be compared.
     *
     * @param rows without the empty ones
     */
    public List<DataRow> withoutTotals(List<DataRow> rows) {
        if (totalLabel.isEmpty()) {
            return rows;
        }
        for (int i = 0; i < rows.size(); i++) {
            if (!startsWith(rows.get(i), totalLabel.get())) {
                continue;
            }
            if (i < rows.size() - 1) {
                throw new ComparatorException("La fila " + rows.get(i + 1).number() + " del archivo "
                        + path + " tiene datos después de la fila de totales (fila "
                        + rows.get(i).number() + "). Podrían quedar registros sin comparar."
                        + " Revisa 'totalLabel'.");
            }
            return rows.subList(0, i);
        }
        return rows;
    }

    /** Compares the first value with data of the row. */
    public static boolean startsWith(DataRow row, String label) {
        String first = row.values().stream().filter(value -> !value.isEmpty()).findFirst().orElse("");
        return first.regionMatches(true, 0, label, 0, label.length());
    }
}
