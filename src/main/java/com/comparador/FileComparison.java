package com.comparador;

import com.comparador.compare.ComparisonResult;
import com.comparador.compare.KeyIndex;
import com.comparador.compare.KeyIndexer;
import com.comparador.compare.RecordComparator;
import com.comparador.config.ComparisonConfig;
import com.comparador.data.DataTable;
import java.util.function.Consumer;

/** Runs a whole comparison: reads both sources, indexes them by key and compares them. */
public class FileComparison {

    /** Parts of a comparison, in order. */
    public enum Stage { READ_LEFT, READ_RIGHT, COMPARE }

    private final KeyIndexer indexer = new KeyIndexer();
    private final RecordComparator comparator = new RecordComparator();

    public ComparisonResult run(ComparisonConfig config) {
        return run(config, stage -> { });
    }

    /** @param onStage called when each stage starts; if it throws an exception, the comparison stops there */
    public ComparisonResult run(ComparisonConfig config, Consumer<Stage> onStage) {
        onStage.accept(Stage.READ_LEFT);
        DataTable leftTable = config.left().read();
        onStage.accept(Stage.READ_RIGHT);
        DataTable rightTable = config.right().read();
        onStage.accept(Stage.COMPARE);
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
