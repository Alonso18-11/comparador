package com.comparador.ui;

import com.comparador.compare.Amounts;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.TotalColumns;
import com.comparador.config.ComparisonConfig;
import com.comparador.data.TableSource;
import com.comparador.draft.ComparisonProposal;
import com.comparador.draft.ComparisonProposal.Columns;
import com.comparador.draft.ProposedSide;
import com.comparador.draft.ProposedSide.DoubtfulRows;
import com.comparador.ui.Notice.Answer;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** State of the second step: the proposal, what the user changed and what is left to review. */
class ReviewStep {

    /** A row of the tables that can be edited. A column is null until it is chosen. */
    static class ColumnsRow {
        String left;
        String right;
        ColumnRule.Type type;
        /** As the user wrote it. Only used for amounts. */
        String tolerance = ColumnRule.DEFAULT_TOLERANCE.toPlainString();

        ColumnsRow(String left, String right, ColumnRule.Type type) {
            this.left = left;
            this.right = right;
            this.type = type;
        }

        private ColumnsRow(Columns columns) {
            this(columns.left(), columns.right(), columns.type());
        }

        private boolean isFor(Columns columns) {
            return columns.left().equals(left) && columns.right().equals(right);
        }
    }

    /** Two values that mean the same, only in one column of the left file. */
    static class EquivalentRow {
        String column;
        String left;
        String right;

        EquivalentRow(String column, String left, String right) {
            this.column = column;
            this.left = left;
            this.right = right;
        }
    }

    /** With more, nobody would review them. */
    private static final int MAX_DOUBTFUL_NOTICES = 10;
    private static final int MAX_ROWS_SHOWN = 5;
    private static final int MAX_VALUE_SHOWN = 30;
    /** Only used by the console, if the configuration is saved. It is taken from the folder of the configuration. */
    private static final Path REPORTS = Path.of("reports");

    private final ComparisonProposal proposal;
    private final Optional<ComparisonConfig> opened;
    final List<ColumnsRow> key = new ArrayList<>();
    final List<ColumnsRow> compared = new ArrayList<>();
    final List<EquivalentRow> equivalents = new ArrayList<>();
    private final Map<String, Answer> answers = new HashMap<>();

    ReviewStep(ComparisonProposal proposal) {
        this.proposal = proposal;
        opened = Optional.empty();
        proposal.key().forEach(columns -> key.add(new ColumnsRow(columns)));
        proposal.matches().forEach(match -> compared.add(new ColumnsRow(match.columns())));
    }

    private ReviewStep(ComparisonConfig config, List<String> leftColumns, List<String> rightColumns) {
        proposal = ComparisonProposal.of(config, leftColumns, rightColumns);
        opened = Optional.of(config);
        proposal.key().forEach(columns -> key.add(new ColumnsRow(columns)));
        for (ColumnRule rule : config.rules()) {
            ColumnsRow row = new ColumnsRow(rule.left(), rule.right(), rule.type());
            if (rule.type() == ColumnRule.Type.AMOUNT) {
                row.tolerance = rule.tolerance().toPlainString();
            }
            compared.add(row);
            // Pairs with a value in common are the same group again when comparing.
            rule.equivalents().forEach(group -> group.stream().skip(1).forEach(value ->
                    equivalents.add(new EquivalentRow(rule.left(), group.get(0), value))));
        }
    }

    /**
     * To review a configuration that was opened.
     *
     * @param leftColumns columns of the left file, read as the configuration says
     */
    static ReviewStep open(ComparisonConfig config, List<String> leftColumns, List<String> rightColumns) {
        return new ReviewStep(config, leftColumns, rightColumns);
    }

    ComparisonProposal proposal() {
        return proposal;
    }

    /** The ones that are waiting for an answer go first. */
    List<Notice> notices() {
        List<Notice> notices = new ArrayList<>();
        addKeyNotices(notices);
        Set<String> suggestedLeft = new HashSet<>();
        Set<String> suggestedRight = new HashSet<>();
        for (ComparisonProposal.Suggestion suggestion : proposal.suggestions()) {
            Columns columns = suggestion.columns();
            // Once the user has used one of them in another row, the question makes no sense.
            if (!isUsedElsewhere(columns)) {
                suggestedLeft.add(columns.left());
                suggestedRight.add(columns.right());
                notices.add(suggestionNotice(columns));
            }
        }
        proposal.matches().forEach(match -> addNotAmounts(notices, match));
        addDateNotice(notices, "left", proposal.left(), "izquierda");
        addDateNotice(notices, "right", proposal.right(), "derecha");
        addDoubtfulRows(notices, "left", proposal.left(), "izquierda");
        addDoubtfulRows(notices, "right", proposal.right(), "derecha");
        addUnused(notices, "left", unused(true, suggestedLeft), "izquierda");
        addUnused(notices, "right", unused(false, suggestedRight), "derecha");

        List<Notice> ordered = new ArrayList<>(notices.stream().filter(notice -> !notice.answered()).toList());
        ordered.addAll(notices.stream().filter(Notice::answered).toList());
        return ordered;
    }

    int pendingCount() {
        return (int) notices().stream().filter(notice -> !notice.answered()).count();
    }

    String status() {
        int pending = pendingCount();
        return pending == 0 ? "" : (pending == 1 ? "Queda 1 punto" : "Quedan " + pending + " puntos")
                + " por revisar. Puedes comparar igual.";
    }

    void answer(String id, Answer answer) {
        Optional<ComparisonProposal.Suggestion> suggestion = suggestion(id);
        if (suggestion.isPresent() && answer == Answer.COMPARE) {
            accept(suggestion.get());
        }
        if (answer == Answer.USE_AMOUNT) {
            rowsAskedBy(id).forEach(row -> row.type = ColumnRule.Type.AMOUNT);
        }
        answers.put(id, answer);
    }

    /** Asks again. A pair that was accepted is no longer compared, and an amount is text again. */
    void takeBack(String id) {
        suggestion(id).map(ComparisonProposal.Suggestion::columns).ifPresent(columns ->
                List.copyOf(compared).stream().filter(row -> row.isFor(columns)).forEach(this::remove));
        rowsAskedBy(id).forEach(row -> row.type = ColumnRule.Type.TEXT);
        answers.remove(id);
    }

    /** Also removes its equivalents: without the column they mean nothing. */
    void remove(ColumnsRow row) {
        key.remove(row);
        if (compared.remove(row) && compared.stream().noneMatch(other -> isSame(other.left, row.left))) {
            equivalents.removeIf(pair -> isSame(pair.column, row.left));
        }
    }

    /** Things that were decided without asking, so they are not a surprise. */
    List<String> notes() {
        List<String> notes = new ArrayList<>();
        addNotes(notes, proposal.left(), "izquierda");
        addNotes(notes, proposal.right(), "derecha");
        String byValues = proposal.matches().stream().filter(ComparisonProposal.Match::byValues)
                .map(match -> match.columns().left() + " con " + match.columns().right())
                .collect(Collectors.joining(", "));
        if (!byValues.isEmpty()) {
            notes.add("Se llaman distinto y se emparejaron por sus valores: " + byValues + ".");
        }
        return notes;
    }

    /** Decisions taken for the user, to be shown with the result. */
    List<String> unconfirmed() {
        List<String> unconfirmed = new ArrayList<>();
        if (proposal.left().ambiguousDates() && !answers.containsKey(datesId("left"))) {
            unconfirmed.add("Las fechas de la izquierda se leyeron como día/mes, sin confirmar.");
        }
        if (proposal.right().ambiguousDates() && !answers.containsKey(datesId("right"))) {
            unconfirmed.add("Las fechas de la derecha se leyeron como día/mes, sin confirmar.");
        }
        proposal.matches().stream().filter(this::isAskedAsText).forEach(match -> unconfirmed.add(
                names(match.columns()) + " se comparó como Texto, sin tolerancia ni suma, sin confirmar."));
        return unconfirmed;
    }

    /** Pairs that the user was asked about and are not compared, to show them with the record. */
    List<Columns> notComparedPairs() {
        return proposal.suggestions().stream().map(ComparisonProposal.Suggestion::columns)
                .filter(columns -> !isUsedElsewhere(columns) && compared.stream().noneMatch(row -> row.isFor(columns)))
                .toList();
    }

    /** What has to be corrected before comparing, if anything. */
    Optional<String> problem() {
        if (key.isEmpty()) {
            return Optional.of("Falta indicar qué identifica cada registro. Agrega al menos una fila.");
        }
        return problemIn(key, "Qué identifica cada registro")
                .or(() -> problemIn(compared, "Qué se compara"))
                .or(this::problemInTolerances)
                .or(this::problemInEquivalents);
    }

    /** Only if there is no {@link #problem}. */
    ComparisonConfig config() {
        List<ColumnRule> rules = compared.stream().map(row -> switch (row.type) {
            case AMOUNT -> ColumnRule.amount(row.left, row.right, tolerance(row).orElseThrow());
            case DATE -> ColumnRule.date(row.left, row.right);
            case TEXT -> ColumnRule.text(row.left, row.right, groups(row.left));
        }).toList();
        return new ComparisonConfig(
                proposal.name(),
                source("left", proposal.left(), needsThousands(match -> match.columns().left(), row -> row.left,
                        found -> found.left().needsThousands())),
                source("right", proposal.right(), needsThousands(match -> match.columns().right(), row -> row.right,
                        found -> found.right().needsThousands())),
                key.stream().map(row -> row.left).toList(),
                key.stream().map(row -> row.right).toList(),
                key.stream().map(row -> row.type).toList(),
                rules,
                totals(rules),
                opened.map(ComparisonConfig::reportDirectory).orElse(REPORTS),
                opened.map(ComparisonConfig::excelReport).orElse(false));
    }

    /** Every amount, unless a configuration chose others and its amounts are still the same. */
    private List<TotalColumns> totals(List<ColumnRule> rules) {
        List<TotalColumns> amounts = amounts(rules);
        return opened.filter(config -> Set.copyOf(amounts(config.rules())).equals(Set.copyOf(amounts)))
                .map(ComparisonConfig::totals).orElse(amounts);
    }

    private static List<TotalColumns> amounts(List<ColumnRule> rules) {
        return rules.stream().filter(rule -> rule.type() == ColumnRule.Type.AMOUNT)
                .map(rule -> new TotalColumns(rule.left(), rule.right())).toList();
    }

    /** Columns of the left file that can have equivalent values. */
    List<String> textColumns() {
        return compared.stream().filter(row -> row.type == ColumnRule.Type.TEXT && row.left != null)
                .map(row -> row.left).distinct().toList();
    }

    /** True if a column that was proposed as text is now an amount, and its amounts have that separator. */
    private boolean needsThousands(Function<ComparisonProposal.Match, String> proposed,
            Function<ColumnsRow, String> current, Predicate<ComparisonProposal.NotAmounts> needed) {
        return proposal.matches().stream().filter(match -> match.notAmounts().filter(needed).isPresent())
                .anyMatch(match -> compared.stream().anyMatch(row -> row.type == ColumnRule.Type.AMOUNT
                        && proposed.apply(match).equals(current.apply(row))));
    }

    private TableSource source(String id, ProposedSide side, boolean withThousands) {
        List<String> ignored = askedRows(side).stream()
                .filter(rows -> isIgnored(rowsId(id, rows)))
                .map(DoubtfulRows::text).toList();
        return side.source(ignored, answers.get(datesId(id)) == Answer.MONTH_FIRST, withThousands);
    }

    private boolean isIgnored(String id) {
        return answers.get(id) == Answer.IGNORE || answers.get(id) == Answer.IGNORE_ONE;
    }

    // Notices

    private void addKeyNotices(List<Notice> notices) {
        if (proposal.key().isEmpty()) {
            if (key.isEmpty()) {
                notices.add(Notice.pending("key", "No se encontró una clave confiable."
                        + " Agrega las columnas que identifican cada registro."));
            }
            return;
        }
        // A row that is still being filled in does not change the key yet.
        List<ColumnsRow> complete = key.stream().filter(row -> row.left != null && row.right != null).toList();
        boolean sameKey = complete.size() == proposal.key().size() && proposal.key().stream()
                .allMatch(columns -> complete.stream().anyMatch(row -> row.isFor(columns) && row.type == columns.type()));
        if (!sameKey) {
            // The counts were made with the proposed key.
            return;
        }
        int left = proposal.left().repeatedKeys();
        int right = proposal.right().repeatedKeys();
        if (left + right > 0) {
            addInformation(notices, "repeated", "Hay claves repetidas: " + left + " en la izquierda y " + right
                    + " en la derecha. Puede ser un error de los datos, o faltar una columna en la clave.");
        }
        int lostZeros = proposal.lostZeros().size();
        if (lostZeros > 0) {
            String text = lostZeros == 1 ? "1 registro perdió los ceros iniciales. No va a cuadrar."
                    : lostZeros + " registros perdieron los ceros iniciales. No van a cuadrar.";
            addInformation(notices, "zeros", text, Answer.SHOW);
        }
    }

    private void addInformation(List<Notice> notices, String id, String text, Answer... others) {
        List<Answer> buttons = new ArrayList<>(List.of(others));
        buttons.add(Answer.UNDERSTOOD);
        notices.add(answers.get(id) == Answer.UNDERSTOOD ? Notice.understood(id, text, others)
                : Notice.pending(id, text, buttons.toArray(Answer[]::new)));
    }

    private Notice suggestionNotice(Columns columns) {
        String id = suggestionId(columns);
        String names = columns.left() + " y " + columns.right();
        if (compared.stream().anyMatch(row -> row.isFor(columns))) {
            return Notice.decided(id, names + " se comparan.");
        }
        // Accepted, and then removed from the table.
        if (answers.containsKey(id)) {
            return Notice.decided(id, names + " no se comparan.");
        }
        return Notice.pending(id, names + " no se están comparando. ¿Son la misma columna?",
                Answer.COMPARE, Answer.DO_NOT_COMPARE);
    }

    private void addNotAmounts(List<Notice> notices, ComparisonProposal.Match match) {
        Optional<ColumnRule.Type> type = compared.stream().filter(row -> row.isFor(match.columns()))
                .map(row -> row.type).findFirst();
        if (match.notAmounts().isEmpty() || type.isEmpty() || type.get() == ColumnRule.Type.DATE) {
            return;
        }
        String id = amountsId(match.columns());
        String names = names(match.columns());
        List<String> values = new ArrayList<>();
        match.notAmounts().get().left().values().forEach(odd -> values.add(describe(odd, "izquierda")));
        match.notAmounts().get().right().values().forEach(odd -> values.add(describe(odd, "derecha")));
        boolean one = values.size() == 1;
        int hidden = values.size() - MAX_ROWS_SHOWN;
        String shown = values.stream().limit(MAX_ROWS_SHOWN).collect(Collectors.joining(", "))
                + (hidden > 0 ? " y " + hidden + " más" : "") + ".";

        if (match.columns().type() == ColumnRule.Type.AMOUNT) {
            // Once it is text, they are compared like any other one.
            if (type.get() == ColumnRule.Type.AMOUNT) {
                addInformation(notices, id, names + (one ? " tiene 1 valor que no es un monto: "
                        : " tiene " + values.size() + " valores que no son montos: ") + shown
                        + (one ? " No va a cuadrar." : " No van a cuadrar."));
            }
        } else if (type.get() == ColumnRule.Type.AMOUNT) {
            notices.add(Notice.decided(id, names + " se compara como Monto. Lo que no es un monto saldrá como valor"
                    + " inválido."));
        } else if (answers.get(id) == Answer.KEEP_TEXT) {
            notices.add(Notice.decided(id, names + " se compara como Texto, sin tolerancia ni suma."));
        } else {
            notices.add(Notice.pending(id, names + " parece una columna de montos, pero tiene "
                    + (one ? "1 valor que no lo es: " : values.size() + " valores que no lo son: ") + shown
                    + " Se compara como Texto, sin tolerancia ni suma.", Answer.USE_AMOUNT, Answer.KEEP_TEXT));
        }
    }

    private static String describe(ComparisonProposal.OddValue odd, String side) {
        String value = odd.value().length() <= MAX_VALUE_SHOWN
                ? odd.value() : odd.value().substring(0, MAX_VALUE_SHOWN) + "…";
        return "'" + value + "' en la fila " + odd.row() + " de la " + side;
    }

    /** True if the question of its amounts has no answer, so it is still text. */
    private boolean isAskedAsText(ComparisonProposal.Match match) {
        return match.notAmounts().isPresent() && match.columns().type() == ColumnRule.Type.TEXT
                && answers.get(amountsId(match.columns())) != Answer.KEEP_TEXT
                && compared.stream().anyMatch(row -> row.isFor(match.columns()) && row.type == ColumnRule.Type.TEXT);
    }

    private List<ColumnsRow> rowsAskedBy(String id) {
        return compared.stream().filter(row -> proposal.matches().stream().map(ComparisonProposal.Match::columns)
                .anyMatch(columns -> row.isFor(columns) && amountsId(columns).equals(id))).toList();
    }

    private static String names(Columns columns) {
        return columns.left().equals(columns.right()) ? columns.left() : columns.left() + " con " + columns.right();
    }

    private static String amountsId(Columns columns) {
        return "amounts-" + columns.left() + "\n" + columns.right();
    }

    private void addDateNotice(List<Notice> notices, String sideId, ProposedSide side, String name) {
        if (!side.ambiguousDates()) {
            return;
        }
        String id = datesId(sideId);
        notices.add(answers.containsKey(id)
                ? Notice.decided(id, "Las fechas de la " + name + " se leen como "
                        + (answers.get(id) == Answer.MONTH_FIRST ? "mes/día." : "día/mes."))
                : Notice.pending(id, "Las fechas de la " + name + " se pueden leer de dos formas."
                        + " Si no respondes, se leen como día/mes.", Answer.DAY_FIRST, Answer.MONTH_FIRST));
    }

    private List<DoubtfulRows> askedRows(ProposedSide side) {
        return side.doubtfulRows().stream().limit(MAX_DOUBTFUL_NOTICES).toList();
    }

    private void addDoubtfulRows(List<Notice> notices, String sideId, ProposedSide side, String name) {
        for (DoubtfulRows rows : askedRows(side)) {
            String id = rowsId(sideId, rows);
            boolean one = rows.rows().size() == 1;
            String count = one ? "1 fila" : rows.rows().size() + " filas";
            String startWith = (one ? " que empieza con '" : " que empiezan con '") + rows.text() + "'";
            String question = describe(rows.rows(), "La ", "Las ") + " de la " + name
                    + (one ? " no parece un registro." : " no parecen registros.");
            if (!rows.canBeIgnored()) {
                addInformation(notices, id, question + " No se puede ignorar porque hay registros que también"
                        + " empiezan con '" + rows.text() + "'.");
            } else if (answers.containsKey(id)) {
                notices.add(Notice.decided(id, (isIgnored(id)
                        ? one ? "Se ignorará " : "Se ignorarán " : one ? "Se incluirá " : "Se incluirán ")
                        + count + " de la " + name + startWith + "."));
            } else {
                notices.add(Notice.pending(id, question + (one ? " Se ignorará " : " Se ignorarán ") + count
                        + startWith + (one ? ". ¿La ignoramos?" : ". ¿Las ignoramos?"),
                        one ? Answer.IGNORE_ONE : Answer.IGNORE, one ? Answer.INCLUDE_ONE : Answer.INCLUDE));
            }
        }
        int others = side.doubtfulRows().stream().skip(MAX_DOUBTFUL_NOTICES).mapToInt(rows -> rows.rows().size()).sum();
        if (others > 0) {
            addInformation(notices, sideId + "-other-rows", "Hay " + others + " filas más de la " + name
                    + " que no parecen registros. Se leerán como registros: revisa el archivo.");
        }
    }

    private void addUnused(List<Notice> notices, String sideId, List<String> columns, String name) {
        if (!columns.isEmpty()) {
            // With other columns it is another notice, even if this one was already read.
            addInformation(notices, sideId + "-unused-" + columns, String.join(", ", columns) + " (" + name + ") "
                    + (columns.size() == 1 ? "no se va a comparar." : "no se van a comparar."));
        }
    }

    private List<String> unused(boolean left, Set<String> suggested) {
        ProposedSide side = left ? proposal.left() : proposal.right();
        Set<String> unused = new LinkedHashSet<>(side.columns());
        side.numbering().forEach(unused::remove);
        unused.removeAll(suggested);
        key.forEach(row -> unused.remove(left ? row.left : row.right));
        compared.forEach(row -> unused.remove(left ? row.left : row.right));
        return List.copyOf(unused);
    }

    private boolean isUsedElsewhere(Columns columns) {
        return Stream.concat(key.stream(), compared.stream())
                .anyMatch(row -> !row.isFor(columns)
                        && (columns.left().equals(row.left) || columns.right().equals(row.right)))
                || key.stream().anyMatch(row -> row.isFor(columns));
    }

    private void accept(ComparisonProposal.Suggestion suggestion) {
        Columns columns = suggestion.columns();
        compared.add(new ColumnsRow(columns));
        suggestion.equivalents().forEach((left, right) ->
                equivalents.add(new EquivalentRow(columns.left(), left, right)));
    }

    private Optional<ComparisonProposal.Suggestion> suggestion(String id) {
        return proposal.suggestions().stream()
                .filter(suggestion -> suggestionId(suggestion.columns()).equals(id)).findFirst();
    }

    private static String suggestionId(Columns columns) {
        return "pair-" + columns.left() + "\n" + columns.right();
    }

    private static String datesId(String side) {
        return side + "-dates";
    }

    private static String rowsId(String side, DoubtfulRows rows) {
        return side + "-rows-" + rows.text();
    }

    private void addNotes(List<String> notes, ProposedSide side, String name) {
        for (ProposedSide.Totals totals : side.totals()) {
            boolean one = totals.rows().size() == 1;
            notes.add((one ? "Se ignora 1 fila" : "Se ignoran " + totals.rows().size() + " filas") + " de la " + name
                    + (one ? " que empieza con " : " que empiezan con ") + totals.label() + ": "
                    + describe(totals.rows(), "", "") + ".");
        }
        if (!side.numbering().isEmpty()) {
            notes.add(String.join(", ", side.numbering()) + " (" + name + ") solo numera las filas: no se compara.");
        }
        if (side.monthFirstByTheOtherSide()) {
            notes.add("Las fechas de la " + name + " se leen como mes/día, porque así coinciden con el otro archivo.");
        }
    }

    /** "La fila 7" or "Las filas 3, 5, 8, 9, 12 y 4 más". */
    private static String describe(List<String> rows, String one, String several) {
        int hidden = rows.size() - MAX_ROWS_SHOWN;
        return (rows.size() == 1 ? one + "fila " : several + "filas ")
                + rows.stream().limit(MAX_ROWS_SHOWN).collect(Collectors.joining(", "))
                + (hidden > 0 ? " y " + hidden + " más" : "");
    }

    // Validation

    private Optional<String> problemIn(List<ColumnsRow> rows, String table) {
        Set<String> left = new HashSet<>();
        Set<String> right = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            ColumnsRow row = rows.get(i);
            String where = "Revisa la fila " + (i + 1) + " de '" + table + "': ";
            if (row.left == null || row.right == null) {
                return Optional.of(where + "falta elegir la columna "
                        + (row.left == null ? "izquierda" : "derecha") + ".");
            }
            if (!left.add(row.left)) {
                return Optional.of(where + "la columna izquierda " + row.left + " está repetida.");
            }
            if (!right.add(row.right)) {
                return Optional.of(where + "la columna derecha " + row.right + " está repetida.");
            }
        }
        return Optional.empty();
    }

    private Optional<String> problemInTolerances() {
        for (int i = 0; i < compared.size(); i++) {
            if (compared.get(i).type == ColumnRule.Type.AMOUNT && tolerance(compared.get(i)).isEmpty()) {
                return Optional.of("Revisa la fila " + (i + 1) + " de 'Qué se compara': la tolerancia debe ser un"
                        + " número mayor o igual a cero, con punto decimal. Ejemplo: 0.01");
            }
        }
        return Optional.empty();
    }

    private Optional<BigDecimal> tolerance(ColumnsRow row) {
        return Amounts.parse(row.tolerance.strip()).filter(value -> value.signum() >= 0);
    }

    private Optional<String> problemInEquivalents() {
        List<String> columns = textColumns();
        for (int i = 0; i < equivalents.size(); i++) {
            EquivalentRow pair = equivalents.get(i);
            String where = "Revisa la fila " + (i + 1) + " de 'Valores equivalentes': ";
            if (pair.column == null) {
                return Optional.of(where + "falta elegir la columna.");
            }
            if (!columns.contains(pair.column)) {
                return Optional.of(where + pair.column + " no se compara como Texto.");
            }
            if (pair.left.isBlank() || pair.right.isBlank()) {
                return Optional.of(where + "falta el valor " + (pair.left.isBlank() ? "izquierdo" : "derecho") + ".");
            }
            if (pair.left.strip().equals(pair.right.strip())) {
                return Optional.of(where + "los dos valores son iguales.");
            }
        }
        return Optional.empty();
    }

    /** Pairs with a value in common are one group, because the engine does not accept it in two. */
    private List<List<String>> groups(String column) {
        List<Set<String>> groups = new ArrayList<>();
        for (EquivalentRow pair : equivalents) {
            if (!column.equals(pair.column)) {
                continue;
            }
            Set<String> joined = new LinkedHashSet<>(List.of(pair.left.strip(), pair.right.strip()));
            for (Set<String> group : List.copyOf(groups)) {
                if (group.contains(pair.left.strip()) || group.contains(pair.right.strip())) {
                    groups.remove(group);
                    group.addAll(joined);
                    joined = group;
                }
            }
            groups.add(joined);
        }
        return groups.stream().map(List::copyOf).toList();
    }

    private static boolean isSame(String one, String other) {
        return one != null && one.equals(other);
    }
}
