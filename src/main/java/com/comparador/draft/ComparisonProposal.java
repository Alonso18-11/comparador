package com.comparador.draft;

import com.comparador.compare.ColumnRule;
import com.comparador.config.ComparisonConfig;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What the tool suggests to compare two files, for a person to review. It is the same proposal that init writes
 * as a configuration.
 *
 * @param name name for the comparison
 * @param key columns that identify each record; empty if none is reliable
 * @param matches columns to compare
 * @param suggestions columns that could be the same one, but are not compared unless a person accepts
 * @param lostZeros records whose key only matches without its leading zeros
 */
public record ComparisonProposal(
        String name, ProposedSide left, ProposedSide right, List<Columns> key, List<Match> matches,
        List<Suggestion> suggestions, List<LostZero> lostZeros) {

    public record Columns(String left, String right, ColumnRule.Type type) {
    }

    /**
     * @param byValues true if the names are different and only the values suggest that it is the same column
     * @param notAmounts present if it looks like a column of amounts, but has other values. It is proposed as an
     *     amount if they are very few, and as text if not
     */
    public record Match(Columns columns, boolean byValues, Optional<NotAmounts> notAmounts) {
    }

    /** At least one side has some. */
    public record NotAmounts(OddValues left, OddValues right) {
    }

    /**
     * Values of one side that are not amounts.
     *
     * @param needsThousands true if its amounts can only be read with a thousands separator that was not detected
     */
    public record OddValues(List<OddValue> values, boolean needsThousands) {
    }

    /** @param row where it is, such as "4", or "Enero!4" if several sheets were joined */
    public record OddValue(String row, String value) {
    }

    /** @param equivalents value of the right side that corresponds to each one of the left */
    public record Suggestion(Columns columns, Map<String, String> equivalents) {
    }

    /** Key of the same record in each side. */
    public record LostZero(String left, String right) {
    }

    /**
     * It can take several seconds with large files.
     *
     * @param leftSheets sheets chosen in the left file, accepted by {@link SourceFile#select}
     * @param rightSheets sheets chosen in the right file
     */
    public static ComparisonProposal create(
            SourceFile left, List<String> leftSheets, SourceFile right, List<String> rightSheets) {
        FileLayout leftLayout = left.join(leftSheets);
        FileLayout rightLayout = right.join(rightSheets);
        Proposal proposal = new ColumnMatcher(leftLayout, rightLayout).propose();

        List<String> l = leftLayout.columns();
        List<String> r = rightLayout.columns();
        List<Columns> key = IntStream.range(0, proposal.key().size())
                .mapToObj(i -> columns(l, r, proposal.key().get(i), proposal.keyTypes().get(i))).toList();
        return new ComparisonProposal(
                DraftText.nameOf(leftLayout) + " contra " + DraftText.nameOf(rightLayout),
                new ProposedSide(leftLayout, left.sourceSheets(leftSheets), proposal.left()),
                new ProposedSide(rightLayout, right.sourceSheets(rightSheets), proposal.right()),
                key,
                proposal.matches().stream()
                        .map(match -> new Match(columns(l, r, match.columns(), match.type()), match.byValues(),
                                match.notAmounts().map(found -> new NotAmounts(
                                        oddValues(leftLayout, match.columns().left(), found.left()),
                                        oddValues(rightLayout, match.columns().right(), found.right())))))
                        .toList(),
                proposal.suggestions().stream().map(suggestion -> new Suggestion(
                        columns(l, r, suggestion.columns(), suggestion.type()), suggestion.equivalents())).toList(),
                proposal.lostZeros().stream().map(record -> new LostZero(
                        text(record.left()), text(record.right()))).toList());
    }

    /**
     * What a configuration that was already reviewed says, to change it. Nothing is guessed from the files.
     *
     * @param leftColumns columns of the left file, read as the configuration says
     * @param rightColumns the same for the right one
     */
    public static ComparisonProposal of(
            ComparisonConfig config, List<String> leftColumns, List<String> rightColumns) {
        return new ComparisonProposal(
                config.name(),
                ProposedSide.of(config.left(), leftColumns),
                ProposedSide.of(config.right(), rightColumns),
                IntStream.range(0, config.leftKey().size()).mapToObj(i -> new Columns(
                        config.leftKey().get(i), config.rightKey().get(i), config.keyTypes().get(i))).toList(),
                config.rules().stream()
                        .map(rule -> new Match(
                                new Columns(rule.left(), rule.right(), rule.type()), false, Optional.empty()))
                        .toList(),
                List.of(),
                List.of());
    }

    private static OddValues oddValues(FileLayout layout, int column, Proposal.OddValues found) {
        return new OddValues(found.records().stream().map(layout.records()::get)
                .map(row -> new OddValue(layout.rowLabel(row.number()), row.values().get(column))).toList(),
                found.needsThousands());
    }

    private static Columns columns(List<String> left, List<String> right, Proposal.Pair pair, ColumnRule.Type type) {
        return new Columns(left.get(pair.left()), right.get(pair.right()), type);
    }

    private static String text(List<String> key) {
        return key.stream().collect(Collectors.joining(", "));
    }
}
