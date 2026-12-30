package com.comparador;

import com.comparador.compare.ComparisonResult;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.KeyIndexer;
import com.comparador.compare.RecordComparator;
import com.comparador.config.ComparisonConfig;
import com.comparador.data.DataTable;

/** Runs a whole comparison: reads both sources, indexes them by key and compares them. */
public class FileComparison {

    private final KeyIndexer indexer = new KeyIndexer();
    private final RecordComparator comparator = new RecordComparator();

    public ComparisonResult run(ComparisonConfig config) {
        DataTable leftTable = config.left().read();
        DataTable rightTable = config.right().read();
        requireRecords(leftTable, rightTable);

        KeyIndex left = indexer.index(leftTable, config.leftKey(), config.keyTypes());
        KeyIndex right = indexer.index(rightTable, config.rightKey(), config.keyTypes());
        return comparator.compare(left, right, config.rules(), config.totals());
    }

    /** Two sources without records would match, and an export that came out empty would be approved. */
    private void requireRecords(DataTable left, DataTable right) {
        if (left.rows().isEmpty() && right.rows().isEmpty()) {
            throw new ComparatorException("No hay registros para comparar en " + left.origin()
                    + " ni en " + right.origin() + ".");
        }
    }
}
