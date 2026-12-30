package com.comparador.config;

import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.data.TableSource;
import java.nio.file.Path;
import java.util.List;

/**
 * Everything needed to run one comparison, already validated.
 *
 * @param excelReport true to also write the result in Excel, with data of every record
 */
public record ComparisonConfig(
        String name,
        TableSource left,
        TableSource right,
        List<String> leftKey,
        List<String> rightKey,
        List<ColumnRule> rules,
        List<TotalColumns> totals,
        Path reportDirectory,
        boolean excelReport) {

    public ComparisonConfig(
            String name, TableSource left, TableSource right, List<String> leftKey, List<String> rightKey,
            List<ColumnRule> rules, List<TotalColumns> totals, Path reportDirectory) {
        this(name, left, right, leftKey, rightKey, rules, totals, reportDirectory, false);
    }
}
