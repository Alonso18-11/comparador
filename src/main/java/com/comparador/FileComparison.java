package com.comparador;

import com.comparador.compare.ComparisonResult;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.KeyIndexer;
import com.comparador.compare.RecordComparator;
import com.comparador.config.ComparisonConfig;
import com.comparador.csv.CsvReader;
import com.comparador.csv.CsvTable;

/** Runs a whole comparison: reads both files, indexes them by key and compares them. */
public class FileComparison {

    private final CsvReader reader = new CsvReader();
    private final KeyIndexer indexer = new KeyIndexer();
    private final RecordComparator comparator = new RecordComparator();

    public ComparisonResult run(ComparisonConfig config) {
        CsvTable leftTable = reader.read(config.left());
        CsvTable rightTable = reader.read(config.right());
        requireRecords(leftTable, rightTable);

        KeyIndex left = indexer.index(leftTable, config.leftKey());
        KeyIndex right = indexer.index(rightTable, config.rightKey());
        return comparator.compare(left, right, config.rules(), config.totals());
    }

    /** Two files without records would match, and an export that came out empty would be approved. */
    private void requireRecords(CsvTable left, CsvTable right) {
        if (left.rows().isEmpty() && right.rows().isEmpty()) {
            throw new ComparatorException("No hay registros para comparar. Los dos archivos tienen solo la cabecera: "
                    + left.path() + " y " + right.path());
        }
    }
}
