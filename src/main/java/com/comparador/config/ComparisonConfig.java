package com.comparador.config;

import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.data.TableSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Everything needed to run one comparison, already validated. */
public record ComparisonConfig(
        String name,
        TableSource left,
        TableSource right,
        List<String> leftKey,
        List<String> rightKey,
        List<ColumnRule> rules,
        Optional<TotalColumns> totals,
        Path reportDirectory) {
}
