package com.comparador.draft;

import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.FormattedSource;
import com.comparador.data.RecordFilter;
import com.comparador.data.TableSource;
import com.comparador.data.ValueFormat;
import com.comparador.excel.ExcelSource;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;

/** What is known about one of the files, and how to read it. */
public final class ProposedSide {

    /** Rows of totals, which are not compared. */
    public record Totals(String label, List<String> rows) {
    }

    /**
     * Rows that do not look like records and start with the same text.
     *
     * @param rows where they are, such as "100", or "Enero!100" if several sheets were joined
     * @param canBeIgnored false if a record starts with that text too, because it would also be ignored
     */
    public record DoubtfulRows(String text, List<String> rows, boolean canBeIgnored) {
    }

    private final FileLayout layout;
    private final List<String> sheets;
    private final Proposal.Side side;
    private final List<DoubtfulRows> doubtfulRows;
    /** Present if a configuration already says how to read the file. */
    private final Optional<TableSource> decided;

    /** @param sheets the chosen ones, or empty if the file does not have several */
    ProposedSide(FileLayout layout, List<String> sheets, Proposal.Side side) {
        this(layout, sheets, side, Optional.empty());
    }

    private ProposedSide(
            FileLayout layout, List<String> sheets, Proposal.Side side, Optional<TableSource> decided) {
        this.decided = decided;
        this.layout = layout;
        this.sheets = sheets;
        this.side = side;
        this.doubtfulRows = groupDoubtfulRows();
    }

    /** A side about which there is nothing to ask. */
    static ProposedSide of(TableSource source, List<String> columns) {
        FileLayout layout = new FileLayout(Path.of(""), Optional.empty(), Optional.empty(), 1, true, Map.of(),
                List.of(), columns, List.of(), List.of());
        FormatDetector.Formats formats =
                new FormatDetector.Formats(false, Optional.empty(), FormatDetector.DateOrder.CLEAR);
        return new ProposedSide(layout, List.of(), new Proposal.Side(columns, formats, 0, List.of(), List.of()),
                Optional.of(source));
    }

    /** The ones that can be used in a comparison: without the unnamed and the repeated ones. */
    public List<String> columns() {
        return IntStream.range(0, layout.columns().size()).filter(layout::isUsable)
                .mapToObj(layout.columns()::get).toList();
    }

    /** Columns that only number the rows, which are not compared. */
    public List<String> numbering() {
        return side.numbering();
    }

    /** Rows whose key was already in another row. */
    public int repeatedKeys() {
        return side.repeatedKeys();
    }

    public List<Totals> totals() {
        return layout.totalRows().entrySet().stream()
                .map(entry -> new Totals(entry.getKey(), entry.getValue().stream().map(layout::rowLabel).toList())).toList();
    }

    public List<DoubtfulRows> doubtfulRows() {
        return doubtfulRows;
    }

    /** True if nothing tells whether its dates are day/month or month/day. Day/month is used unless told otherwise. */
    public boolean ambiguousDates() {
        return side.formats().ambiguousDates();
    }

    /** True if both orders could read its dates, and month/day was chosen because it matches the other side. */
    public boolean monthFirstByTheOtherSide() {
        return side.formats().dateOrder() == FormatDetector.DateOrder.DECIDED
                && side.formats().dateFormat().orElseThrow().startsWith("M");
    }

    /**
     * How to read the file in the comparison.
     *
     * @param ignoredTexts texts of the {@link DoubtfulRows} to ignore, besides the totals
     * @param monthFirst true to read ambiguous dates as month/day
     */
    public TableSource source(List<String> ignoredTexts, boolean monthFirst) {
        return source(ignoredTexts, monthFirst, false);
    }

    /** @param withThousands true to read amounts such as 1,234.50, even if it was not detected */
    public TableSource source(List<String> ignoredTexts, boolean monthFirst, boolean withThousands) {
        if (decided.isPresent()) {
            return decided.get();
        }
        List<String> skipRows = new ArrayList<>(layout.totalRows().keySet());
        skipRows.addAll(ignoredTexts);
        int firstRow = Math.toIntExact(layout.firstRow());
        TableSource source = layout.csv().<TableSource>map(csv -> new CsvSource(layout.path(), csv.delimiter(),
                        csv.encoding(), layout.header(), firstRow, Optional.empty(), skipRows))
                .orElseGet(() -> new ExcelSource(layout.path(),
                        sheets.size() == 1 ? Optional.of(sheets.get(0)) : Optional.empty(), firstRow,
                        layout.header(), Optional.empty(), skipRows, sheets.size() > 1 ? sheets : List.of()));
        ValueFormat found = (monthFirst && ambiguousDates() ? side.formats().withSwappedDates() : side.formats())
                .toValueFormat();
        ValueFormat format = new ValueFormat(found.thousandsSeparator() || withThousands, found.dateFormat());
        return format.equals(ValueFormat.DEFAULT) ? source : new FormattedSource(source, format);
    }

    /** Rows are ignored by the text they start with, so a text also takes the rows with a longer one. */
    private List<DoubtfulRows> groupDoubtfulRows() {
        TreeMap<String, List<DataRow>> byText = new TreeMap<>();
        for (DataRow row : layout.doubtfulRows()) {
            byText.computeIfAbsent(ignoringCase(row.firstValue()), text -> new ArrayList<>()).add(row);
        }
        TreeSet<String> records = new TreeSet<>();
        if (!byText.isEmpty()) {
            layout.records().forEach(row -> records.add(ignoringCase(row.firstValue())));
        }

        List<List<DataRow>> groups = new ArrayList<>();
        Set<List<DataRow>> startRecords = Collections.newSetFromMap(new IdentityHashMap<>());
        // In this order, the texts that start with another one come right after it.
        String open = null;
        for (Map.Entry<String, List<DataRow>> entry : byText.entrySet()) {
            String text = entry.getKey();
            if (open != null && text.startsWith(open)) {
                groups.get(groups.size() - 1).addAll(entry.getValue());
                continue;
            }
            String next = records.ceiling(text);
            boolean startsRecord = next != null && next.startsWith(text);
            groups.add(entry.getValue());
            if (startsRecord) {
                startRecords.add(entry.getValue());
            }
            open = startsRecord ? null : text;
        }
        return groups.stream()
                .map(rows -> new DoubtfulRows(rows.get(0).firstValue(),
                        rows.stream().map(DataRow::number).sorted().map(layout::rowLabel).toList(),
                        !startRecords.contains(rows)))
                .toList();
    }

    /** The same way of ignoring upper and lower case as {@link RecordFilter#startsWith}. */
    private static String ignoringCase(String text) {
        StringBuilder folded = new StringBuilder(text.length());
        for (char letter : text.toCharArray()) {
            folded.append(Character.toLowerCase(Character.toUpperCase(letter)));
        }
        return folded.toString();
    }
}
