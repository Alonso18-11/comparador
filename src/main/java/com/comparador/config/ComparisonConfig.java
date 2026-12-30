package com.comparador.config;

import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.data.TableSource;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/**
 * Everything needed to run one comparison, already validated.
 *
 * @param keyTypes how each column of the key is compared: as text or as a date
 * @param excelReport true to also write the result in Excel, with data of every record
 */
public record ComparisonConfig(
        String name,
        TableSource left,
        TableSource right,
        List<String> leftKey,
        List<String> rightKey,
        List<ColumnRule.Type> keyTypes,
        List<ColumnRule> rules,
        List<TotalColumns> totals,
        Path reportDirectory,
        boolean excelReport) {

    public ComparisonConfig(
            String name, TableSource left, TableSource right, List<String> leftKey, List<String> rightKey,
            List<ColumnRule> rules, List<TotalColumns> totals, Path reportDirectory) {
        this(name, left, right, leftKey, rightKey, Collections.nCopies(leftKey.size(), ColumnRule.Type.TEXT), rules,
                totals, reportDirectory, false);
    }

    /** The same comparison with other files. */
    public ComparisonConfig withSources(TableSource newLeft, TableSource newRight) {
        return new ComparisonConfig(name, newLeft, newRight, leftKey, rightKey, keyTypes, rules, totals,
                reportDirectory, excelReport);
    }
}
