package com.comparador.draft;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.excel.ExcelReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/** A file already read, with what could be found out about it. An Excel file can have several sheets to choose from. */
public final class SourceFile {

    /**
     * A sheet that can be chosen.
     *
     * @param empty true if it has no data at all
     * @param error why it cannot be used, if it could not be read
     */
    public record Sheet(String name, int records, boolean empty, Optional<String> error) {

        public boolean canBeUsed() {
            return !empty && error.isEmpty();
        }
    }

    /** The part of the file that will be compared. */
    public record Selection(int records, long firstRow) {
    }

    private final Path path;
    private final List<Sheet> sheets;
    /** By name of the sheet. A file without sheets to choose has a single layout. */
    private final Map<String, FileLayout> layouts;

    private SourceFile(Path path, List<Sheet> sheets, Map<String, FileLayout> layouts) {
        this.path = path;
        this.sheets = List.copyOf(sheets);
        this.layouts = layouts;
    }

    /** Reads the whole file. Fails with a message for the user if it cannot be opened. */
    public static SourceFile read(Path path) {
        LayoutDetector detector = new LayoutDetector();
        // Anything that is not an Excel file is read as a CSV, so a damaged .xlsx would look like one with odd data.
        boolean namedAsExcel = path.toString().toLowerCase(Locale.ROOT).endsWith(".xlsx");
        List<String> names = namedAsExcel ? new ExcelReader().sheetNames(path) : detector.sheetNames(path);
        if (names.size() < 2) {
            return new SourceFile(path, List.of(), Map.of("", detector.detect(path, Optional.empty())));
        }
        List<Sheet> sheets = new ArrayList<>();
        Map<String, FileLayout> layouts = new LinkedHashMap<>();
        for (String name : names) {
            try {
                Optional<FileLayout> layout = detector.detectSheet(path, name);
                layout.ifPresent(found -> layouts.put(name, found));
                sheets.add(new Sheet(name, layout.map(found -> found.records().size()).orElse(0), layout.isEmpty(),
                        Optional.empty()));
            } catch (ComparatorException e) {
                // A cover sheet with a problem must not prevent using the other ones.
                sheets.add(new Sheet(name, 0, false, Optional.of(e.getMessage())));
            }
        }
        return new SourceFile(path, sheets, layouts);
    }

    public Path path() {
        return path;
    }

    /** Empty if there is nothing to choose: a CSV, or an Excel file with a single sheet. */
    public List<Sheet> sheets() {
        return sheets;
    }

    /**
     * Joins the chosen sheets as a single table. Fails with a message for the user if they are not alike.
     *
     * @param names at least one of the sheets that can be used, or empty if there is nothing to choose
     */
    public Selection select(List<String> names) {
        List<String> chosen = sheets.isEmpty() ? List.of("") : names;
        FileLayout first = layouts.get(chosen.get(0));
        int records = 0;
        for (String name : chosen) {
            FileLayout layout = layouts.get(name);
            requireSameTable(chosen.get(0), first, name, layout);
            records += layout.records().size();
        }
        return new Selection(records, first.firstRow());
    }

    /** The chosen sheets as a single layout, with the columns in the order of the first one. */
    FileLayout join(List<String> names) {
        select(names);
        if (names.size() < 2) {
            return layouts.get(sheets.isEmpty() ? "" : names.get(0));
        }
        FileLayout first = layouts.get(names.get(0));
        Map<String, List<Long>> totals = new LinkedHashMap<>();
        List<DataRow> doubtful = new ArrayList<>();
        List<DataRow> records = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            int sheet = i;
            FileLayout layout = layouts.get(names.get(i));
            layout.totalRows().forEach((label, rows) -> rows.forEach(row -> totals
                    .computeIfAbsent(label, key -> new ArrayList<>()).add(DataTable.rowNumber(sheet, row))));
            layout.doubtfulRows().forEach(row -> doubtful.add(
                    new DataRow(DataTable.rowNumber(sheet, row.number()), row.values())));
            List<Integer> positions = first.columns().stream().map(layout.columns()::indexOf).toList();
            boolean sameOrder = layout.columns().equals(first.columns());
            layout.records().forEach(row -> records.add(new DataRow(DataTable.rowNumber(sheet, row.number()),
                    sameOrder ? row.values() : positions.stream()
                            .map(column -> column < row.values().size() ? row.values().get(column) : "").toList())));
        }
        return new FileLayout(path, Optional.empty(), Optional.empty(), first.firstRow(), first.header(), totals,
                doubtful, first.columns(), records, List.copyOf(names));
    }

    /** Names needed to read the chosen sheets, or empty if the file does not have several. */
    List<String> sourceSheets(List<String> names) {
        return sheets.isEmpty() ? List.of() : List.copyOf(names);
    }

    /** The comparison reads all the sheets with the same options, so the table must be in the same place. */
    private void requireSameTable(String firstName, FileLayout first, String name, FileLayout layout) {
        String sheets = "Las hojas '" + firstName + "' y '" + name + "' no se pueden usar juntas: ";
        if (layout.header() != first.header()) {
            throw new ComparatorException(sheets + "una tiene los nombres de las columnas y la otra no.");
        }
        if (layout.firstRow() != first.firstRow()) {
            throw new ComparatorException(sheets + "la tabla empieza en la fila " + first.firstRow()
                    + " de una y en la fila " + layout.firstRow() + " de la otra.");
        }
        if (!new TreeSet<>(layout.columns()).equals(new TreeSet<>(first.columns()))) {
            throw new ComparatorException(sheets + "no tienen las mismas columnas.");
        }
    }
}
