package com.comparador.config;

import com.comparador.ComparatorException;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.csv.CsvSource;
import com.comparador.data.FormattedSource;
import com.comparador.data.TableSource;
import com.comparador.data.ValueFormat;
import com.comparador.excel.ExcelSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Writes a configuration of two files so that {@link ConfigReader} reads the same one. */
public class ConfigWriter {

    /**
     * Never overwrites a file. All the paths are written complete, so the configuration works from any folder; a
     * relative folder for the reports is taken from the one of this file.
     *
     * @param comments lines for the person who opens the file
     */
    public void write(Path file, ComparisonConfig config, List<String> comments) {
        String text = create(config, file.toAbsolutePath().resolveSibling(config.reportDirectory()), comments);
        try {
            Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException e) {
            throw new ComparatorException("No se guardó la configuración porque ya existe: " + file, e);
        } catch (IOException e) {
            throw new ComparatorException("No se pudo guardar la configuración en " + file
                    + ". Revisa que la carpeta exista y que tengas permiso de escritura.", e);
        }
    }

    private String create(ComparisonConfig config, Path reports, List<String> comments) {
        List<String> lines = new ArrayList<>();
        comments.forEach(comment -> lines.add("# " + comment.replaceAll("\\R", " ")));
        lines.add("name: " + quote(config.name()));
        addSource(lines, "left", config.left());
        addSource(lines, "right", config.right());
        lines.add("key:");
        lines.add("  left: " + list(config.leftKey()));
        lines.add("  right: " + list(config.rightKey()));
        if (config.keyTypes().contains(ColumnRule.Type.DATE)) {
            lines.add("  types: " + list(config.keyTypes().stream().map(this::nameOf).toList()));
        }
        if (!config.rules().isEmpty()) {
            lines.add("compare:");
            config.rules().forEach(rule -> addRule(lines, rule));
        }
        if (!config.totals().isEmpty()) {
            lines.add("totals:");
            for (TotalColumns columns : config.totals()) {
                addColumns(lines, columns.left(), columns.right());
            }
        }
        lines.add("report:");
        lines.add("  path: " + path(reports));
        lines.add("  excel: " + config.excelReport());
        return String.join("\n", lines) + "\n";
    }

    private void addSource(List<String> lines, String side, TableSource source) {
        lines.add(side + ":");
        if (source instanceof FormattedSource formatted) {
            addFile(lines, formatted.source());
            addFormat(lines, formatted.format());
        } else {
            addFile(lines, source);
            addFormat(lines, ValueFormat.DEFAULT);
        }
    }

    private void addFile(List<String> lines, TableSource source) {
        if (source instanceof CsvSource csv) {
            lines.add("  type: csv");
            lines.add("  path: " + path(csv.path()));
            lines.add("  delimiter: " + quote(String.valueOf(csv.delimiter())));
            lines.add("  encoding: " + quote(csv.encoding().name()));
            lines.add("  firstRow: " + csv.firstRow());
            lines.add("  header: " + csv.header());
            csv.totalLabel().ifPresent(label -> lines.add("  totalLabel: " + quote(label)));
            addList(lines, "skipRows", csv.skipRows());
        } else if (source instanceof ExcelSource excel) {
            lines.add("  type: excel");
            lines.add("  path: " + path(excel.path()));
            excel.sheet().ifPresent(sheet -> lines.add("  sheet: " + quote(sheet)));
            addList(lines, "sheets", excel.sheets());
            lines.add("  firstRow: " + excel.firstRow());
            lines.add("  header: " + excel.header());
            excel.totalLabel().ifPresent(label -> lines.add("  totalLabel: " + quote(label)));
            addList(lines, "skipRows", excel.skipRows());
        } else {
            throw new IllegalArgumentException("Only files can be written, not " + source.getClass().getSimpleName());
        }
    }

    private void addFormat(List<String> lines, ValueFormat format) {
        if (format.thousandsSeparator()) {
            lines.add("  thousandsSeparator: \",\"");
        }
        lines.add("  dateFormat: " + quote(format.dateFormat()));
    }

    private void addRule(List<String> lines, ColumnRule rule) {
        addColumns(lines, rule.left(), rule.right());
        lines.add("    type: " + nameOf(rule.type()));
        if (rule.type() == ColumnRule.Type.AMOUNT) {
            lines.add("    tolerance: " + rule.tolerance().toPlainString());
        }
        if (!rule.equivalents().isEmpty()) {
            lines.add("    equivalents:");
            rule.equivalents().forEach(group -> lines.add("      - " + list(group)));
        }
    }

    private void addColumns(List<String> lines, String left, String right) {
        lines.add("  - left: " + quote(left));
        lines.add("    right: " + quote(right));
    }

    private void addList(List<String> lines, String option, List<String> values) {
        if (!values.isEmpty()) {
            lines.add("  " + option + ": " + list(values));
        }
    }

    private String nameOf(ColumnRule.Type type) {
        return type.name().toLowerCase(Locale.ROOT);
    }

    private String path(Path path) {
        return quote(path.toAbsolutePath().normalize().toString().replace('\\', '/'));
    }

    private String list(List<String> values) {
        return values.stream().map(this::quote).collect(Collectors.joining(", ", "[", "]"));
    }

    /** YAML does not accept some invisible characters as they are, and a column name from Excel can have them. */
    private String quote(String text) {
        StringBuilder quoted = new StringBuilder("\"");
        for (char letter : text.toCharArray()) {
            if (letter == '"' || letter == '\\') {
                quoted.append('\\').append(letter);
            } else if (Character.isISOControl(letter) || letter == '\u2028' || letter == '\u2029'
                    || letter == '\uFEFF') {
                quoted.append(String.format("\\u%04X", (int) letter));
            } else {
                quoted.append(letter);
            }
        }
        return quoted.append('"').toString();
    }
}
