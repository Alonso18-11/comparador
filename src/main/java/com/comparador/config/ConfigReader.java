package com.comparador.config;

import com.comparador.ComparatorException;
import com.comparador.compare.Amounts;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.Dates;
import com.comparador.compare.TotalColumns;
import com.comparador.csv.CsvSource;
import com.comparador.data.FormattedSource;
import com.comparador.data.TableSource;
import com.comparador.data.ValueFormat;
import com.comparador.excel.ExcelSource;
import com.comparador.query.QuerySource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;

/** Reads and validates the YAML configuration file. */
public class ConfigReader {

    private static final Set<String> SIDES = Set.of("left", "right");
    private static final Set<String> CSV_OPTIONS =
            Set.of("type", "path", "delimiter", "encoding", "header", "firstRow", "totalLabel", "skipRows",
                    "thousandsSeparator", "dateFormat");
    private static final Set<String> EXCEL_OPTIONS = Set.of("type", "path", "sheet", "sheets", "firstRow", "header",
            "totalLabel", "skipRows", "thousandsSeparator", "dateFormat");
    private static final Set<String> QUERY_OPTIONS =
            Set.of("type", "url", "user", "passwordEnv", "queryFile", "thousandsSeparator", "dateFormat");

    /** Forms such as ";PASSWORD=secret" and "//user:secret@server". */
    private static final Pattern PASSWORD_IN_URL =
            Pattern.compile("(password|passwd|pwd)\\s*=|//[^/@]*:[^/@]*@", Pattern.CASE_INSENSITIVE);
    private static final Pattern VARIABLE_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final UnaryOperator<String> environment;

    public ConfigReader() {
        this(System::getenv);
    }

    /** @param environment gives the value of an environment variable, or null if it does not exist */
    ConfigReader(UnaryOperator<String> environment) {
        this.environment = environment;
    }

    /** For someone who only looks at the configuration: no password is read, so its queries cannot run. */
    public static ConfigReader withoutPasswords() {
        return new ConfigReader(variable -> "");
    }

    public ComparisonConfig read(Path file) {
        ConfigSection root = new ConfigSection(file, "", parse(file))
                .allowOnly(Set.of("name", "left", "right", "key", "compare", "totals", "report"));

        ConfigSection key = root.requiredSection("key", Set.of("left", "right", "types"));
        List<String> leftKey = key.requiredTextList("left");
        List<String> rightKey = key.requiredTextList("right");
        if (leftKey.size() != rightKey.size()) {
            throw root.error("key", "debe tener la misma cantidad de columnas en 'left' y en 'right'.");
        }

        ConfigSection report = root.requiredSection("report", Set.of("path", "excel"));
        return new ComparisonConfig(
                root.requiredText("name"),
                readSource(root, "left"),
                readSource(root, "right"),
                leftKey,
                rightKey,
                readKeyTypes(key, leftKey.size()),
                root.sections("compare", Set.of("left", "right", "type", "tolerance", "equivalents")).stream()
                        .map(this::readRule)
                        .toList(),
                readTotals(root),
                readPath(report, "path"),
                readBoolean(report, "excel").orElse(false));
    }

    /** Always text if the option is missing: an identifier must keep its leading zeros. */
    private List<ColumnRule.Type> readKeyTypes(ConfigSection key, int columns) {
        if (!key.has("types")) {
            return Collections.nCopies(columns, ColumnRule.Type.TEXT);
        }
        List<ColumnRule.Type> types = key.textList("types").stream().map(type -> switch (type) {
            case "text" -> ColumnRule.Type.TEXT;
            case "date" -> ColumnRule.Type.DATE;
            default -> throw key.error("types", "solo admite text y date.");
        }).toList();
        if (types.size() != columns) {
            throw key.error("types", "debe tener un tipo por cada columna de la clave: " + columns + ".");
        }
        return types;
    }

    private List<TotalColumns> readTotals(ConfigSection root) {
        List<TotalColumns> totals = root.oneOrMoreSections("totals", SIDES).stream()
                .map(columns -> new TotalColumns(columns.requiredText("left"), columns.requiredText("right")))
                .toList();
        if (Set.copyOf(totals).size() < totals.size()) {
            throw root.error("totals", "tiene columnas repetidas.");
        }
        return totals;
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

    private TableSource readSource(ConfigSection root, String side) {
        ConfigSection source = root.requiredSection(side);
        TableSource table = switch (source.text("type").orElse("csv")) {
            case "csv" -> readCsvSource(source.allowOnly(CSV_OPTIONS));
            case "query" -> readQuerySource(source);
            case "excel" -> readExcelSource(source.allowOnly(EXCEL_OPTIONS));
            default -> throw source.error("type", "debe ser csv, query o excel.");
        };
        ValueFormat format = readFormat(source);
        return format.equals(ValueFormat.DEFAULT) ? table : new FormattedSource(table, format);
    }

    private ValueFormat readFormat(ConfigSection source) {
        Optional<String> separator = source.text("thousandsSeparator");
        if (separator.isPresent() && !separator.get().equals(",")) {
            throw source.error("thousandsSeparator", "solo admite la coma: \",\".");
        }
        String dateFormat = source.text("dateFormat").orElse(ValueFormat.DEFAULT_DATE_FORMAT);
        if (!Dates.isValidFormat(dateFormat)) {
            throw source.error("dateFormat", "no es un formato de fecha válido: " + dateFormat
                    + ". Ejemplos: dd/MM/yyyy, d/M/yyyy, yyyyMMdd. El mes va en mayúsculas.");
        }
        return new ValueFormat(separator.isPresent(), dateFormat);
    }

    private ExcelSource readExcelSource(ConfigSection source) {
        ExcelSource defaults = ExcelSource.withDefaults(readPath(source, "path"));
        return new ExcelSource(
                defaults.path(),
                source.text("sheet"),
                source.text("firstRow").map(text -> readFirstRow(source, text)).orElse(defaults.firstRow()),
                readBoolean(source, "header").orElse(defaults.header()),
                source.text("totalLabel"),
                source.textList("skipRows"),
                readSheets(source));
    }

    private List<String> readSheets(ConfigSection source) {
        List<String> sheets = source.oneOrMoreTexts("sheets");
        if (!sheets.isEmpty() && source.text("sheet").isPresent()) {
            throw source.error("sheets", "no se puede usar junto con 'sheet'.");
        }
        if (sheets.size() > 1 && sheets.contains(ExcelSource.ALL_SHEETS)) {
            throw source.error("sheets", "debe ser \"*\" para leer todas las hojas, o una lista de nombres.");
        }
        if (sheets.stream().map(String::toLowerCase).distinct().count() < sheets.size()) {
            throw source.error("sheets", "tiene una hoja repetida.");
        }
        return sheets;
    }

    private int readFirstRow(ConfigSection source, String text) {
        // Seven digits at most: enough for Excel, which has 1 048 576 rows, and for any reasonable CSV.
        if (!text.matches("[1-9]\\d{0,6}")) {
            throw source.error("firstRow", "debe ser un número de fila, desde 1.");
        }
        return Integer.parseInt(text);
    }

    private QuerySource readQuerySource(ConfigSection source) {
        if (source.has("password")) {
            throw source.error("password", "no está permitido: la contraseña no se escribe en este archivo."
                    + " Guárdala en una variable de entorno y pon el nombre de la variable en 'passwordEnv'.");
        }
        source.allowOnly(QUERY_OPTIONS);
        String url = source.requiredText("url");
        if (PASSWORD_IN_URL.matcher(url).find()) {
            throw source.error("url", "no debe contener la contraseña. Usa 'passwordEnv'.");
        }
        return new QuerySource(
                url,
                source.text("user").orElse(null),
                source.text("passwordEnv").map(name -> readPassword(source, name)).orElse(null),
                readPath(source, "queryFile"));
    }

    private String readPassword(ConfigSection source, String variable) {
        if (!VARIABLE_NAME.matcher(variable).matches()) {
            // The text is not shown: it could be the password itself, written here by mistake.
            throw source.error("passwordEnv", "debe ser el nombre de una variable de entorno, no la contraseña."
                    + " Ejemplo: COMPARADOR_DB_PASSWORD");
        }
        String password = environment.apply(variable);
        if (password == null) {
            throw source.error("passwordEnv", "indica la variable de entorno " + variable + ", que no existe.");
        }
        return password;
    }

    private CsvSource readCsvSource(ConfigSection source) {
        CsvSource defaults = CsvSource.withDefaults(readPath(source, "path"));
        return new CsvSource(
                defaults.path(),
                source.rawText("delimiter").map(text -> readDelimiter(source, text)).orElse(defaults.delimiter()),
                source.text("encoding").map(text -> readEncoding(source, text)).orElse(defaults.encoding()),
                readBoolean(source, "header").orElse(defaults.header()),
                source.text("firstRow").map(text -> readFirstRow(source, text)).orElse(defaults.firstRow()),
                source.text("totalLabel"),
                source.textList("skipRows"));
    }

    private Path readPath(ConfigSection section, String option) {
        String text = section.requiredText(option);
        try {
            return Path.of(text);
        } catch (InvalidPathException e) {
            throw section.error(option, "no es una ruta válida. Usa '/' en vez de '\\'.");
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

    private Optional<Boolean> readBoolean(ConfigSection section, String option) {
        return section.text(option).map(text -> switch (text) {
            case "true" -> true;
            case "false" -> false;
            default -> throw section.error(option, "debe ser true o false.");
        });
    }

    private ColumnRule readRule(ConfigSection rule) {
        String left = rule.requiredText("left");
        String right = rule.requiredText("right");
        Optional<String> tolerance = rule.text("tolerance");
        switch (rule.requiredText("type")) {
            case "amount":
                rejectEquivalents(rule);
                return ColumnRule.amount(left, right,
                        tolerance.map(text -> readTolerance(rule, text)).orElse(ColumnRule.DEFAULT_TOLERANCE));
            case "text":
                rejectTolerance(rule, tolerance);
                return ColumnRule.text(left, right, readEquivalents(rule));
            case "date":
                rejectTolerance(rule, tolerance);
                rejectEquivalents(rule);
                return ColumnRule.date(left, right);
            default:
                throw rule.error("type", "debe ser amount o text, o date para comparar fechas.");
        }
    }

    private void rejectTolerance(ConfigSection rule, Optional<String> tolerance) {
        if (tolerance.isPresent()) {
            throw rule.error("tolerance", "solo se puede usar con type: amount.");
        }
    }

    private void rejectEquivalents(ConfigSection rule) {
        if (rule.has("equivalents")) {
            throw rule.error("equivalents", "solo se puede usar con type: text.");
        }
    }

    private List<List<String>> readEquivalents(ConfigSection rule) {
        List<List<String>> groups = rule.textGroups("equivalents");
        Set<String> seen = new HashSet<>();
        for (List<String> group : groups) {
            if (group.size() < 2) {
                throw rule.error("equivalents", "tiene un grupo con menos de dos valores.");
            }
            for (String value : group) {
                // In two groups, it would not be clear whether all their values are the same.
                if (!seen.add(value)) {
                    throw rule.error("equivalents", "tiene un valor repetido: " + value + ".");
                }
            }
        }
        return groups;
    }

    private BigDecimal readTolerance(ConfigSection rule, String text) {
        return Amounts.parse(text)
                .filter(tolerance -> tolerance.signum() >= 0)
                .orElseThrow(() -> rule.error("tolerance",
                        "debe ser un número mayor o igual a cero, con punto decimal. Ejemplo: 0.01"));
    }
}
