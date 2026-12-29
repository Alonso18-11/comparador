package com.comparador.config;

import com.comparador.ComparatorException;
import com.comparador.compare.Amounts;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.csv.CsvSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;

/** Reads and validates the YAML configuration file. */
public class ConfigReader {

    private static final Set<String> SIDES = Set.of("left", "right");

    public ComparisonConfig read(Path file) {
        ConfigSection root = new ConfigSection(file, "", parse(file),
                Set.of("name", "left", "right", "key", "compare", "totals", "report"));

        ConfigSection key = root.requiredSection("key", SIDES);
        List<String> leftKey = key.requiredTextList("left");
        List<String> rightKey = key.requiredTextList("right");
        if (leftKey.size() != rightKey.size()) {
            throw root.error("key", "debe tener la misma cantidad de columnas en 'left' y en 'right'.");
        }

        return new ComparisonConfig(
                root.requiredText("name"),
                readSource(root, "left"),
                readSource(root, "right"),
                leftKey,
                rightKey,
                root.sections("compare", Set.of("left", "right", "type", "tolerance")).stream()
                        .map(this::readRule)
                        .toList(),
                root.section("totals", SIDES)
                        .map(totals -> new TotalColumns(totals.requiredText("left"), totals.requiredText("right"))),
                readPath(root.requiredSection("report", Set.of("path"))));
    }

    private Object parse(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new ComparatorException("No se encontró el archivo de configuración: " + file);
        }
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            // Some Windows editors add this invisible mark at the start of the file.
            return TextOnlyYaml.parse(content.startsWith("\uFEFF") ? content.substring(1) : content);
        } catch (IOException e) {
            throw new ComparatorException("No se pudo leer el archivo de configuración " + file
                    + ". Revisa que esté guardado en UTF-8 y que tengas permiso de lectura.", e);
        } catch (YAMLException e) {
            throw new ComparatorException("El archivo de configuración " + file + " no es un YAML válido"
                    + lineOf(e) + ". Revisa la sangría, las comillas y que no haya opciones repetidas."
                    + " En las rutas usa '/' en vez de '\\'.", e);
        }
    }

    private String lineOf(YAMLException e) {
        return e instanceof MarkedYAMLException marked && marked.getProblemMark() != null
                ? " (línea " + (marked.getProblemMark().getLine() + 1) + ")"
                : "";
    }

    private CsvSource readSource(ConfigSection root, String side) {
        ConfigSection source = root.requiredSection(side, Set.of("path", "delimiter", "encoding", "header"));
        CsvSource defaults = CsvSource.withDefaults(readPath(source));
        return new CsvSource(
                defaults.path(),
                source.rawText("delimiter").map(text -> readDelimiter(source, text)).orElse(defaults.delimiter()),
                source.text("encoding").map(text -> readEncoding(source, text)).orElse(defaults.encoding()),
                source.text("header").map(text -> readHeader(source, text)).orElse(defaults.header()));
    }

    private Path readPath(ConfigSection section) {
        String text = section.requiredText("path");
        try {
            return Path.of(text);
        } catch (InvalidPathException e) {
            throw section.error("path", "no es una ruta válida. Usa '/' en vez de '\\'.");
        }
    }

    private char readDelimiter(ConfigSection source, String text) {
        if (text.length() != 1 || "\"\r\n".contains(text)) {
            throw source.error("delimiter", "debe ser un solo carácter, por ejemplo \",\", \";\" o \"\\t\".");
        }
        return text.charAt(0);
    }

    private Charset readEncoding(ConfigSection source, String text) {
        try {
            return Charset.forName(text);
        } catch (IllegalArgumentException e) {
            throw source.error("encoding", "no es una codificación conocida: " + text
                    + ". Ejemplos: UTF-8, windows-1252.");
        }
    }

    private boolean readHeader(ConfigSection source, String text) {
        return switch (text) {
            case "true" -> true;
            case "false" -> false;
            default -> throw source.error("header", "debe ser true o false.");
        };
    }

    private ColumnRule readRule(ConfigSection rule) {
        String left = rule.requiredText("left");
        String right = rule.requiredText("right");
        Optional<String> tolerance = rule.text("tolerance");
        switch (rule.requiredText("type")) {
            case "amount":
                return ColumnRule.amount(left, right,
                        tolerance.map(text -> readTolerance(rule, text)).orElse(ColumnRule.DEFAULT_TOLERANCE));
            case "text":
                if (tolerance.isPresent()) {
                    throw rule.error("tolerance", "solo se puede usar con type: amount.");
                }
                return ColumnRule.text(left, right);
            default:
                throw rule.error("type", "debe ser amount o text.");
        }
    }

    private BigDecimal readTolerance(ConfigSection rule, String text) {
        return Amounts.parse(text)
                .filter(tolerance -> tolerance.signum() >= 0)
                .orElseThrow(() -> rule.error("tolerance",
                        "debe ser un número mayor o igual a cero, con punto decimal. Ejemplo: 0.01"));
    }
}
