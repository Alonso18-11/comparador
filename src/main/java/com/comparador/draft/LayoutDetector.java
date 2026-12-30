package com.comparador.draft;

import com.comparador.ComparatorException;
import com.comparador.csv.CsvReader;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.RecordFilter;
import com.comparador.excel.ExcelReader;
import com.comparador.excel.ExcelSource;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.apache.poi.poifs.filesystem.FileMagic;

/** Finds out how a file is organized. It only suggests: a person reviews the result before comparing. */
class LayoutDetector {

    /** If two of them split the rows equally well, the comma is last: it is also used inside amounts. */
    private static final List<Character> DELIMITERS = List.of(';', '\t', '|', ',');
    private static final List<String> TOTAL_LABELS = List.of("SUBTOTAL", "TOTAL");
    /** Numbers, amounts, dates and codes made of digits: things that are not a column name. */
    private static final Pattern DATA = Pattern.compile("(?=.*\\d)[\\d.,/:+\\- ]+");

    private record CsvContent(char delimiter, List<DataRow> rows, int usualSize, long matchingRows) {
    }

    /** @param file path of the file; for an Excel one, it can be followed by "#" and the name of the sheet */
    FileLayout detect(String file) {
        Optional<String> sheet = Optional.empty();
        Path path = toPath(file);
        int mark = file.lastIndexOf('#');
        if (mark > 0 && Files.notExists(path)) {
            path = toPath(file.substring(0, mark));
            sheet = Optional.of(file.substring(mark + 1).strip());
        }
        return detect(path, sheet);
    }

    /** Names of the sheets of an Excel file, or an empty list for a CSV. */
    List<String> sheetNames(Path path) {
        requireFile(path);
        return switch (formatOf(path)) {
            case OOXML, OLE2 -> new ExcelReader().sheetNames(path);
            default -> List.of();
        };
    }

    /** Empty if the sheet has no data. */
    Optional<FileLayout> detectSheet(Path path, String sheet) {
        List<DataRow> rows = readSheet(path, Optional.of(sheet));
        return rows.stream().allMatch(DataRow::isEmpty)
                ? Optional.empty()
                : Optional.of(describe(path, Optional.empty(), Optional.of(sheet), rows, OptionalInt.empty()));
    }

    private List<DataRow> readSheet(Path path, Optional<String> sheet) {
        return new ExcelReader().readRows(new ExcelSource(path, sheet, 1, true, Optional.empty()));
    }

    private void requireFile(Path path) {
        if (!Files.isRegularFile(path)) {
            throw new ComparatorException("No se encontró el archivo: " + path);
        }
    }

    FileLayout detect(Path path, Optional<String> sheet) {
        requireFile(path);
        return switch (formatOf(path)) {
            // The Excel reader explains why the old format is not accepted.
            case OOXML, OLE2 -> detectExcel(path, sheet);
            case UNKNOWN -> detectCsv(path, sheet);
            default -> throw notSupported(path);
        };
    }

    private Path toPath(String text) {
        try {
            return Path.of(text);
        } catch (InvalidPathException e) {
            throw new ComparatorException("La ruta no es válida: " + text, e);
        }
    }

    private FileMagic formatOf(Path path) {
        try {
            return Files.size(path) == 0 ? FileMagic.UNKNOWN : FileMagic.valueOf(path.toFile());
        } catch (IOException e) {
            throw new ComparatorException("No se pudo leer el archivo: " + path, e);
        }
    }

    private ComparatorException notSupported(Path path) {
        return new ComparatorException("El archivo " + path + " no es un CSV ni un Excel .xlsx.");
    }

    private FileLayout detectExcel(Path path, Optional<String> sheet) {
        return describe(path, Optional.empty(), sheet, readSheet(path, sheet), OptionalInt.empty());
    }

    private FileLayout detectCsv(Path path, Optional<String> sheet) {
        if (sheet.isPresent()) {
            throw new ComparatorException("El archivo " + path + " no es un Excel: no se le puede indicar una hoja.");
        }
        Charset encoding = encodingOf(path);
        CsvContent content = readWithBestDelimiter(path, encoding);
        return describe(path, Optional.of(new FileLayout.CsvFormat(content.delimiter(), encoding)), sheet,
                content.rows(), OptionalInt.of(content.usualSize()));
    }

    private Charset encodingOf(Path path) {
        try {
            byte[] bytes = Files.readAllBytes(path);
            for (byte value : bytes) {
                if (value == 0) {
                    throw notSupported(path);
                }
            }
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
            return StandardCharsets.UTF_8;
        } catch (CharacterCodingException e) {
            return Charset.forName("windows-1252");
        } catch (IOException e) {
            throw new ComparatorException("No se pudo leer el archivo: " + path, e);
        }
    }

    /** The right delimiter gives the same number of values in more rows than the others. */
    private CsvContent readWithBestDelimiter(Path path, Charset encoding) {
        CsvContent best = null;
        ComparatorException error = null;
        for (char delimiter : DELIMITERS) {
            try {
                List<DataRow> rows = new CsvReader().readRows(new CsvSource(path, delimiter, encoding, true));
                int usualSize = mostCommon(rows, row -> row.values().size());
                long matching = usualSize == 1 ? 0 : rows.stream()
                        .filter(row -> row.values().size() == usualSize).count();
                // With a single column no delimiter matches, and the default one is kept.
                if (best == null || matching > best.matchingRows() || best.matchingRows() == 0 && matching == 0) {
                    best = new CsvContent(delimiter, rows, usualSize, matching);
                }
            } catch (ComparatorException e) {
                error = e;
            }
        }
        if (best == null) {
            throw error;
        }
        return best;
    }

    private FileLayout describe(Path path, Optional<FileLayout.CsvFormat> csv, Optional<String> sheet,
            List<DataRow> allRows, OptionalInt usualSize) {
        List<DataRow> rows = allRows.stream().filter(row -> !row.isEmpty()).toList();
        if (rows.isEmpty()) {
            throw new ComparatorException("El archivo está vacío: " + path);
        }

        int usualValues = mostCommon(rows, this::countValues);
        int firstRecord = findFirstRecord(rows, usualValues);
        int header = findHeader(rows, firstRecord, usualValues);
        int start = header >= 0 ? header : firstRecord;

        Map<String, List<Long>> totals = new LinkedHashMap<>();
        List<DataRow> doubtful = new ArrayList<>();
        List<DataRow> records = new ArrayList<>();
        for (DataRow row : rows.subList(header >= 0 ? start + 1 : start, rows.size())) {
            Optional<String> label = totalLabel(row);
            if (label.isPresent()) {
                totals.computeIfAbsent(label.get(), key -> new ArrayList<>()).add(row.number());
            } else if (isDoubtful(row, usualValues, usualSize)) {
                doubtful.add(row);
            } else {
                records.add(row);
            }
        }
        return new FileLayout(path, csv, sheet, rows.get(start).number(), header >= 0, totals, doubtful,
                header >= 0 ? rows.get(start).values() : positions(records), records, List.of());
    }

    private List<String> positions(List<DataRow> records) {
        int widest = records.stream().mapToInt(row -> row.values().size()).max().orElse(0);
        return IntStream.rangeClosed(1, widest).mapToObj(String::valueOf).toList();
    }

    /** Titles have fewer values than the records. Without any row that looks like one, the table has no data. */
    private int findFirstRecord(List<DataRow> rows, int usualValues) {
        for (int i = 0; i < rows.size(); i++) {
            if (isRecord(rows.get(i), usualValues)) {
                return skipTitlesInTwoCells(rows, i, usualValues);
            }
        }
        return rows.size();
    }

    /**
     * A title such as "Fecha:" and "05/03/2026" looks like a record in a table of two columns. It is only left out
     * if below there is a row of names, and the records after it start with a number or a code instead of a label.
     */
    private int skipTitlesInTwoCells(List<DataRow> rows, int first, int usualValues) {
        for (int i = first; i < rows.size() - 1 && isLabelAndValue(rows.get(i)); i++) {
            if (isNames(rows.get(i), usualValues) && isRecord(rows.get(i + 1), usualValues)) {
                List<DataRow> records = rows.subList(i + 1, rows.size()).stream()
                        .filter(row -> isRecord(row, usualValues)).toList();
                if (FormatDetector.mostly(records, row -> !startsWithLabel(row))) {
                    return i + 1;
                }
            }
        }
        return first;
    }

    private boolean isRecord(DataRow row, int usualValues) {
        return countValues(row) >= usualValues && hasData(row) && totalLabel(row).isEmpty();
    }

    private boolean isNames(DataRow row, int usualValues) {
        return countValues(row) >= usualValues && !hasData(row) && totalLabel(row).isEmpty();
    }

    private boolean isLabelAndValue(DataRow row) {
        return countValues(row) <= 2 && startsWithLabel(row);
    }

    /** A text with letters and without digits: "A012" is a code. */
    private boolean startsWithLabel(DataRow row) {
        String first = row.values().stream().filter(value -> !value.isEmpty()).findFirst().orElse("");
        return first.chars().anyMatch(Character::isLetter) && first.chars().noneMatch(Character::isDigit);
    }

    /** The closest row above the records that only has names, or -1 if there is none. */
    private int findHeader(List<DataRow> rows, int firstRecord, int usualValues) {
        if (firstRecord == rows.size()) {
            return 0;
        }
        for (int i = firstRecord - 1; i >= 0; i--) {
            if (isNames(rows.get(i), usualValues)) {
                return i;
            }
        }
        return -1;
    }

    private boolean isDoubtful(DataRow row, int usualValues, OptionalInt usualSize) {
        int values = countValues(row);
        boolean almostEmpty = usualValues > 1 && (values == 1 || values * 2 < usualValues);
        // Excel leaves out the empty cells at the end, so only in a CSV the size means something.
        return almostEmpty || usualSize.isPresent() && row.values().size() != usualSize.getAsInt();
    }

    private Optional<String> totalLabel(DataRow row) {
        return TOTAL_LABELS.stream().filter(label -> RecordFilter.startsWith(row, label)).findFirst();
    }

    private boolean hasData(DataRow row) {
        return row.values().stream().anyMatch(value -> DATA.matcher(value).matches());
    }

    private int countValues(DataRow row) {
        return (int) row.values().stream().filter(value -> !value.isEmpty()).count();
    }

    /** If two are equally common, the largest. */
    private static int mostCommon(List<DataRow> rows, ToIntFunction<DataRow> measure) {
        Map<Integer, Integer> times = new LinkedHashMap<>();
        for (DataRow row : rows) {
            if (!row.isEmpty()) {
                times.merge(measure.applyAsInt(row), 1, Integer::sum);
            }
        }
        int best = 1;
        for (Map.Entry<Integer, Integer> entry : times.entrySet()) {
            int difference = entry.getValue() - times.getOrDefault(best, 0);
            if (difference > 0 || difference == 0 && entry.getKey() > best) {
                best = entry.getKey();
            }
        }
        return best;
    }
}
