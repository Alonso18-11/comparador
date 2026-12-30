package com.comparador.draft;

import com.comparador.compare.ColumnRule;
import com.comparador.data.DataRow;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Text of the draft. It never includes values of the records, only options and row numbers. */
class DraftText {

    private static final int MAX_ROWS_SHOWN = 10;

    String create(FileLayout left, FileLayout right, Proposal proposal) {
        List<String> lines = new ArrayList<>();
        lines.add("# Borrador generado con init. Revísalo antes de comparar, sobre todo la clave.");
        lines.add("name: " + quote(nameOf(left) + " contra " + nameOf(right)));
        addSide(lines, "left", left, proposal.left());
        addSide(lines, "right", right, proposal.right());
        addKey(lines, proposal);
        addMatches(lines, left, right, proposal);
        lines.add("report:");
        lines.add("  path: \"reports/\"");
        lines.add("  excel: false            # con true se agrega un Excel con todos los registros");
        return String.join("\n", lines) + "\n";
    }

    private void addKey(List<String> lines, Proposal proposal) {
        if (proposal.key().isEmpty()) {
            lines.add("# No se encontró una clave confiable. Completa las columnas que identifican cada registro.");
        }
        int left = proposal.left().repeatedKeys();
        int right = proposal.right().repeatedKeys();
        if (left + right > 0) {
            lines.add("# Claves repetidas: " + left + " en la izquierda y " + right + " en la derecha.");
            lines.add("# Revisa si es un error de los datos o si a la clave le falta una columna.");
        }
        int lostZeros = proposal.lostZeros().size();
        if (lostZeros > 0) {
            lines.add("# Ceros iniciales perdidos: " + lostZeros + (lostZeros == 1
                    ? " registro." : " registros.") + " No van a cuadrar hasta que se corrija el archivo.");
        }
        lines.add("key:");
        lines.add("  left: " + list(proposal.key().stream()
                .map(pair -> proposal.left().columns().get(pair.left())).toList()));
        lines.add("  right: " + list(proposal.key().stream()
                .map(pair -> proposal.right().columns().get(pair.right())).toList()));
        if (proposal.keyTypes().contains(ColumnRule.Type.DATE)) {
            lines.add("  types: " + list(proposal.keyTypes().stream()
                    .map(type -> type.name().toLowerCase(Locale.ROOT)).toList()));
        }
    }

    private void addMatches(List<String> lines, FileLayout left, FileLayout right, Proposal proposal) {
        addNames(lines, "Solo numeran las filas, no se comparan", proposal.left().numbering(),
                proposal.right().numbering());
        addNames(lines, "Sin pareja, no se comparan", proposal.left().unmatched(), proposal.right().unmatched());
        if (!proposal.matches().isEmpty()) {
            lines.add("compare:");
        }
        for (Proposal.Match match : proposal.matches()) {
            if (match.byValues()) {
                lines.add("  # Se llaman distinto: se emparejaron por sus valores.");
            }
            match.notAmounts().ifPresent(found -> addNotAmounts(lines, left, right, match.type(), found));
            addColumns(lines, proposal, match);
            lines.add("    type: " + match.type().name().toLowerCase(Locale.ROOT));
            if (match.type() == ColumnRule.Type.AMOUNT) {
                lines.add("    tolerance: " + ColumnRule.DEFAULT_TOLERANCE.toPlainString());
            }
        }
        List<Proposal.Match> amounts = proposal.matches().stream()
                .filter(match -> match.type() == ColumnRule.Type.AMOUNT).toList();
        if (!amounts.isEmpty()) {
            lines.add("totals:");
            amounts.forEach(match -> addColumns(lines, proposal, match));
        }
    }

    private void addNotAmounts(
            List<String> lines, FileLayout left, FileLayout right, ColumnRule.Type type, Proposal.NotAmounts found) {
        List<Integer> inLeft = found.left().records();
        List<Integer> inRight = found.right().records();
        int count = inLeft.size() + inRight.size();
        String where = (inLeft.isEmpty() ? "" : " Izquierda: " + describe(rows(left, inLeft)) + ".")
                + (inRight.isEmpty() ? "" : " Derecha: " + describe(rows(right, inRight)) + ".");
        if (type == ColumnRule.Type.AMOUNT) {
            lines.add("  # " + (count == 1 ? "1 valor no es un monto: no va a cuadrar."
                    : count + " valores no son montos: no van a cuadrar.") + where);
            return;
        }
        lines.add("  # Parece de montos, pero " + (count == 1 ? "1 valor no lo es." : count + " valores no lo son.")
                + where + " Si es un monto, usa type: amount.");
        boolean thousandsLeft = found.left().needsThousands();
        boolean thousandsRight = found.right().needsThousands();
        if (thousandsLeft || thousandsRight) {
            lines.add("  # En ese caso agrega thousandsSeparator: \",\" en "
                    + (thousandsLeft && thousandsRight ? "left y en right." : thousandsLeft ? "left." : "right."));
        }
    }

    private List<Long> rows(FileLayout layout, List<Integer> records) {
        return records.stream().map(record -> layout.records().get(record).number()).toList();
    }

    private void addColumns(List<String> lines, Proposal proposal, Proposal.Match match) {
        lines.add("  - left: " + quote(proposal.left().columns().get(match.columns().left())));
        lines.add("    right: " + quote(proposal.right().columns().get(match.columns().right())));
    }

    private void addNames(List<String> lines, String title, List<String> left, List<String> right) {
        if (!left.isEmpty() || !right.isEmpty()) {
            lines.add("# " + title + ". Izquierda: " + list(left) + ". Derecha: " + list(right) + ".");
        }
    }

    private String list(List<String> names) {
        return "[" + names.stream().map(this::quote).collect(Collectors.joining(", ")) + "]";
    }

    private void addSide(List<String> lines, String side, FileLayout layout, Proposal.Side proposal) {
        lines.add(side + ":");
        lines.add("  type: " + (layout.csv().isPresent() ? "csv" : "excel"));
        lines.add("  path: " + quote(layout.path().toString().replace('\\', '/')));
        layout.csv().ifPresent(csv -> {
            lines.add("  delimiter: " + quote(String.valueOf(csv.delimiter())));
            lines.add("  encoding: " + quote(csv.encoding().name()));
        });
        layout.sheet().ifPresent(sheet -> lines.add("  sheet: " + quote(sheet)));
        lines.add("  firstRow: " + layout.firstRow()
                + (layout.firstRow() > 1 ? "   # lo que está más arriba no se compara" : ""));
        lines.add("  header: " + layout.header());
        if (!layout.totalRows().isEmpty()) {
            layout.totalRows().forEach((label, rows) ->
                    lines.add("  # Empiezan con " + label + ": " + describe(rows) + "."));
            lines.add("  skipRows: " + list(List.copyOf(layout.totalRows().keySet())));
        }
        if (proposal.formats().thousandsSeparator()) {
            lines.add("  thousandsSeparator: \",\"");
        }
        if (proposal.formats().dateOrder() != FormatDetector.DateOrder.CLEAR) {
            boolean dayFirst = proposal.formats().dateFormat().orElseThrow().startsWith("d");
            lines.add("  # Sus fechas también se podrían leer como " + (dayFirst ? "mes/día" : "día/mes") + ". "
                    + (proposal.formats().ambiguousDates()
                            ? "Revisa cuál es el orden correcto."
                            : "Se eligió el orden que más coincide con el otro lado."));
        }
        proposal.formats().dateFormat().ifPresent(format -> lines.add("  dateFormat: " + quote(format)));
        if (!layout.doubtfulRows().isEmpty()) {
            lines.add("  # No parecen registros: " + describe(layout.doubtfulRows().stream().map(DataRow::number).toList()) + ".");
            lines.add("  # Si no lo son, agrega a skipRows el texto con el que empiezan.");
        }
    }

    private String describe(List<Long> rows) {
        String shown = rows.stream().limit(MAX_ROWS_SHOWN).map(String::valueOf).collect(Collectors.joining(", "));
        int hidden = rows.size() - MAX_ROWS_SHOWN;
        return (rows.size() == 1 ? "fila " : "filas ") + shown + (hidden > 0 ? " y " + hidden + " más" : "");
    }

    static String nameOf(FileLayout layout) {
        return layout.path().getFileName().toString().replaceFirst("\\.[^.]+$", "");
    }

    private String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\t", "\\t")
                .replaceAll("[\r\n]+", " ") + "\"";
    }
}
