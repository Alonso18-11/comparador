package com.comparador.excel;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.data.RecordFilter;
import com.comparador.data.ValueFormat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import javax.xml.parsers.ParserConfigurationException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.openxml4j.opc.PackagePartName;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.usermodel.XSSFRelation;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/** Reads a sheet of an .xlsx file, keeping every value as trimmed text. The file is never modified. */
public class ExcelReader {

    public DataTable read(ExcelSource source) {
        Map<String, List<DataRow>> sheets = readSheets(source);
        return source.sheets().isEmpty() ? toTable(sheets.values().iterator().next(), source) : join(sheets, source);
    }

    /** Rows of the sheet that have data, from the first one of the source, with notes and totals. */
    public List<DataRow> readRows(ExcelSource source) {
        return readSheets(source).values().iterator().next();
    }

    /** Names of the sheets in the order of the file, also the hidden ones, without the ones that only have a chart. */
    public List<String> sheetNames(Path path) {
        return open(path, file -> List.copyOf(listSheets(new XSSFReader(file)).keySet()));
    }

    private Map<String, List<DataRow>> readSheets(ExcelSource source) {
        return open(source.path(), file -> readSheets(file, source));
    }

    private interface Reading<T> {
        T from(OPCPackage file) throws IOException, OpenXML4JException, SAXException, ParserConfigurationException;
    }

    private <T> T open(Path path, Reading<T> reading) {
        requireXlsx(path);
        try (OPCPackage file = OPCPackage.open(path.toFile(), PackageAccess.READ)) {
            return reading.from(file);
        } catch (ComparatorException e) {
            throw e;
        } catch (IOException | OpenXML4JException | SAXException | ParserConfigurationException
                | RuntimeException e) {
            throw unreadable(path, e);
        }
    }

    private void requireXlsx(Path path) {
        if (Files.notExists(path)) {
            throw new ComparatorException("No se encontró el archivo: " + path);
        }
        if (!Files.isRegularFile(path)) {
            throw new ComparatorException("La ruta no es un archivo: " + path);
        }
        try {
            FileMagic format = FileMagic.valueOf(path.toFile());
            if (format == FileMagic.OLE2) {
                throw new ComparatorException(hasPassword(path)
                        ? "El archivo " + path + " tiene contraseña. Guarda una copia sin contraseña."
                        : "El archivo " + path + " usa el formato antiguo de Excel (.xls)."
                                + " Ábrelo en Excel y guárdalo como .xlsx.");
            }
            if (format != FileMagic.OOXML) {
                throw new ComparatorException("El archivo " + path + " no es un Excel .xlsx.");
            }
        } catch (IOException e) {
            throw unreadable(path, e);
        }
    }

    /** Excel puts a file with password inside a container that has the same signature as an .xls. */
    private boolean hasPassword(Path path) throws IOException {
        try (POIFSFileSystem container = new POIFSFileSystem(path.toFile(), true)) {
            return container.getRoot().hasEntryCaseInsensitive("EncryptedPackage");
        }
    }

    private ComparatorException unreadable(Path path, Exception e) {
        return new ComparatorException("No se pudo leer el archivo " + path + ". Puede estar dañado, no ser un"
                + " Excel .xlsx o estar bloqueado por otro programa. Prueba abrirlo en Excel y guardarlo de nuevo.", e);
    }

    private Map<String, List<DataRow>> readSheets(OPCPackage file, ExcelSource source)
            throws IOException, OpenXML4JException, SAXException, ParserConfigurationException {
        XSSFReader reader = new XSSFReader(file);
        CellValues values = new CellValues(
                new ReadOnlySharedStringsTable(file, false), reader.getStylesTable(), startsIn1904(reader));
        Map<String, List<DataRow>> rows = new LinkedHashMap<>();
        for (Map.Entry<String, PackagePartName> entry : findSheets(reader, source).entrySet()) {
            SheetHandler handler = new SheetHandler(values, source.firstRow(), source.path());
            try (InputStream sheet = file.getPart(entry.getValue()).getInputStream()) {
                parse(sheet, handler);
            } catch (ComparatorException e) {
                throw source.sheets().isEmpty() ? e : inSheet(entry.getKey(), e);
            }
            rows.put(entry.getKey(), handler.rows());
        }
        return rows;
    }

    private ComparatorException inSheet(String sheet, ComparatorException e) {
        return new ComparatorException("Hoja '" + sheet + "': " + e.getMessage(), e);
    }

    /** All the sheets must have the same columns: otherwise some values would not be compared. */
    private DataTable join(Map<String, List<DataRow>> sheets, ExcelSource source) {
        List<String> columns = null;
        String firstSheet = null;
        List<DataRow> rows = new ArrayList<>();
        List<DataTable.SheetRecords> records = new ArrayList<>();
        int skipped = 0;
        for (Map.Entry<String, List<DataRow>> entry : sheets.entrySet()) {
            DataTable table;
            try {
                table = toTable(entry.getValue(), source);
            } catch (ComparatorException e) {
                throw inSheet(entry.getKey(), e);
            }
            if (columns == null) {
                columns = table.columns();
                firstSheet = entry.getKey();
            }
            requireSameColumns(firstSheet, columns, entry.getKey(), table.columns(), source.path());

            List<Integer> positions = columns.stream().map(table.columns()::indexOf).toList();
            for (DataRow row : table.rows()) {
                rows.add(new DataRow(DataTable.rowNumber(records.size(), row.number()),
                        positions.stream().map(row.values()::get).toList()));
            }
            records.add(new DataTable.SheetRecords(entry.getKey(), table.rows().size()));
            skipped += table.skippedRows().orElse(0);
        }
        return new DataTable("el archivo " + source.path(), columns, rows, ValueFormat.DEFAULT,
                source.skipRows().isEmpty() ? OptionalInt.empty() : OptionalInt.of(skipped), records);
    }

    private void requireSameColumns(
            String firstSheet, List<String> expected, String sheet, List<String> columns, Path path) {
        List<String> missing = new ArrayList<>(expected);
        columns.forEach(missing::remove);
        List<String> extra = new ArrayList<>(columns);
        expected.forEach(extra::remove);
        if (!missing.isEmpty() || !extra.isEmpty()) {
            throw new ComparatorException("La hoja '" + sheet + "' del archivo " + path
                    + " no tiene las mismas columnas que la hoja '" + firstSheet + "'."
                    + (missing.isEmpty() ? "" : " Le falta: " + String.join(", ", missing) + ".")
                    + (extra.isEmpty() ? "" : " Le sobra: " + String.join(", ", extra) + "."));
        }
    }

    /** Never chooses a sheet silently: comparing the wrong one could look like a valid result. */
    private Map<String, PackagePartName> listSheets(XSSFReader reader) throws IOException, OpenXML4JException {
        Map<String, PackagePartName> sheets = new LinkedHashMap<>();
        XSSFReader.SheetIterator iterator = (XSSFReader.SheetIterator) reader.getSheetsData();
        while (iterator.hasNext()) {
            iterator.next().close();
            // Sheets that only contain a chart have no cells.
            if (iterator.getSheetPart().getContentType().equals(XSSFRelation.WORKSHEET.getContentType())) {
                sheets.put(iterator.getSheetName(), iterator.getSheetPart().getPartName());
            }
        }
        return sheets;
    }

    private Map<String, PackagePartName> findSheets(XSSFReader reader, ExcelSource source)
            throws IOException, OpenXML4JException {
        Map<String, PackagePartName> sheets = listSheets(reader);
        if (source.sheets().contains(ExcelSource.ALL_SHEETS)) {
            return sheets;
        }
        if (!source.sheets().isEmpty()) {
            Map<String, PackagePartName> chosen = new LinkedHashMap<>();
            for (String wanted : source.sheets()) {
                String name = sheets.keySet().stream().filter(sheet -> isNamed(sheet, wanted)).findFirst()
                        .orElseThrow(() -> missingSheet(source.path(), wanted, sheets.keySet()));
                chosen.put(name, sheets.get(name));
            }
            return chosen;
        }
        List<String> matches = sheets.keySet().stream()
                .filter(name -> source.sheet().isEmpty() || isNamed(name, source.sheet().get()))
                .toList();
        if (matches.size() == 1) {
            return Map.of(matches.get(0), sheets.get(matches.get(0)));
        }
        throw source.sheet()
                .map(name -> missingSheet(source.path(), name, sheets.keySet()))
                .orElseGet(() -> new ComparatorException("El archivo " + source.path() + " tiene varias hojas."
                        + " Indica cuál en 'sheet' o, con init, después del nombre: reporte.xlsx#Hoja."
                        + " Hojas: " + String.join(", ", sheets.keySet())));
    }

    /** Excel does not distinguish upper and lower case in sheet names. */
    private boolean isNamed(String sheet, String wanted) {
        return sheet.strip().equalsIgnoreCase(wanted);
    }

    private ComparatorException missingSheet(Path path, String name, Set<String> sheets) {
        return new ComparatorException("El archivo " + path + " no tiene una hoja llamada '" + name + "'."
                + " Hojas: " + String.join(", ", sheets));
    }

    private boolean startsIn1904(XSSFReader reader)
            throws IOException, OpenXML4JException, SAXException, ParserConfigurationException {
        boolean[] found = {false};
        try (InputStream workbook = reader.getWorkbookData()) {
            parse(workbook, new DefaultHandler() {
                @Override
                public void startElement(String uri, String localName, String qName, Attributes attributes) {
                    if (localName.equals("workbookPr")) {
                        String value = attributes.getValue("date1904");
                        found[0] = "1".equals(value) || "true".equals(value);
                    }
                }
            });
        }
        return found[0];
    }

    private void parse(InputStream xml, ContentHandler handler)
            throws IOException, SAXException, ParserConfigurationException {
        XMLReader parser = XMLHelper.newXMLReader();
        parser.setContentHandler(handler);
        parser.parse(new InputSource(xml));
    }

    private DataTable toTable(List<DataRow> rows, ExcelSource source) {
        if (rows.isEmpty() || rows.get(0).number() != source.firstRow()) {
            throw new ComparatorException("La fila " + source.firstRow() + " del archivo " + source.path()
                    + ", donde debe empezar la tabla, está vacía.");
        }
        DataRow first = rows.get(0);
        List<Integer> positions = source.header()
                ? IntStream.range(0, first.values().size()).filter(i -> !cell(first, i).isEmpty()).boxed().toList()
                : IntStream.range(0, widest(rows)).boxed().toList();
        List<String> columns = positions.stream()
                .map(position -> source.header() ? cell(first, position) : String.valueOf(position + 1))
                .toList();

        List<DataRow> content = source.header() ? rows.subList(1, rows.size()) : rows;
        RecordFilter filter = new RecordFilter(source.path(), source.skipRows(), source.totalLabel());
        Set<Long> skipped = filter.findSkipped(source.firstRow(), content);
        List<DataRow> records = filter.withoutTotals(
                content.stream().filter(row -> !skipped.contains(row.number())).toList());

        List<DataRow> data = new ArrayList<>();
        long expected = source.header() ? source.firstRow() + 1 : source.firstRow();
        for (DataRow row : records) {
            // Same as in a CSV file: an empty row between records is reported as an empty key.
            for (; expected < row.number(); expected++) {
                if (!skipped.contains(expected)) {
                    data.add(new DataRow(expected, Collections.nCopies(columns.size(), "")));
                }
            }
            requireNamedColumns(row, positions, source.path());
            data.add(new DataRow(row.number(), positions.stream().map(position -> cell(row, position)).toList()));
            expected++;
        }
        return new DataTable("el archivo " + source.path(), columns, data, ValueFormat.DEFAULT,
                source.skipRows().isEmpty() ? OptionalInt.empty() : OptionalInt.of(skipped.size()));
    }

    /** Empty cells at the end of a row may be missing. */
    private static String cell(DataRow row, int position) {
        return position < row.values().size() ? row.values().get(position) : "";
    }

    private int widest(List<DataRow> rows) {
        int widest = 0;
        for (DataRow row : rows) {
            for (int position = widest; position < row.values().size(); position++) {
                if (!cell(row, position).isEmpty()) {
                    widest = position + 1;
                }
            }
        }
        return widest;
    }

    private void requireNamedColumns(DataRow row, List<Integer> positions, Path path) {
        for (int position = 0; position < row.values().size(); position++) {
            if (!cell(row, position).isEmpty() && !positions.contains(position)) {
                throw new ComparatorException("La fila " + row.number() + " del archivo " + path
                        + " tiene un dato en la columna " + CellReference
                                .convertNumToColString(position)
                        + ", que no tiene nombre en la cabecera.");
            }
        }
    }
}
