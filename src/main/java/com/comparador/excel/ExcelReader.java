package com.comparador.excel;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import com.comparador.data.ValueFormat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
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
        requireXlsx(source.path());
        List<SheetRow> rows;
        try (OPCPackage file = OPCPackage.open(source.path().toFile(), PackageAccess.READ)) {
            rows = readRows(file, source);
        } catch (ComparatorException e) {
            throw e;
        } catch (IOException | OpenXML4JException | SAXException | ParserConfigurationException
                | RuntimeException e) {
            throw unreadable(source.path(), e);
        }
        return toTable(rows, source);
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

    private List<SheetRow> readRows(OPCPackage file, ExcelSource source)
            throws IOException, OpenXML4JException, SAXException, ParserConfigurationException {
        XSSFReader reader = new XSSFReader(file);
        CellValues values = new CellValues(
                new ReadOnlySharedStringsTable(file, false), reader.getStylesTable(), startsIn1904(reader));
        SheetHandler handler = new SheetHandler(values, source.firstRow(), source.path());
        try (InputStream sheet = file.getPart(findSheet(reader, source)).getInputStream()) {
            parse(sheet, handler);
        }
        return handler.rows();
    }

    /** Never chooses a sheet silently: comparing the wrong one could look like a valid result. */
    private PackagePartName findSheet(XSSFReader reader, ExcelSource source)
            throws IOException, OpenXML4JException {
        Map<String, PackagePartName> sheets = new LinkedHashMap<>();
        XSSFReader.SheetIterator iterator = (XSSFReader.SheetIterator) reader.getSheetsData();
        while (iterator.hasNext()) {
            iterator.next().close();
            // Sheets that only contain a chart have no cells.
            if (iterator.getSheetPart().getContentType().equals(XSSFRelation.WORKSHEET.getContentType())) {
                sheets.put(iterator.getSheetName(), iterator.getSheetPart().getPartName());
            }
        }

        // Excel does not distinguish upper and lower case in sheet names.
        List<String> matches = sheets.keySet().stream()
                .filter(name -> source.sheet().isEmpty() || name.strip().equalsIgnoreCase(source.sheet().get()))
                .toList();
        if (matches.size() == 1) {
            return sheets.get(matches.get(0));
        }
        throw new ComparatorException(source.sheet()
                .map(name -> "El archivo " + source.path() + " no tiene una hoja llamada '" + name + "'.")
                .orElse("El archivo " + source.path() + " tiene varias hojas. Indica cuál en 'sheet'.")
                + " Hojas: " + String.join(", ", sheets.keySet()));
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

    private DataTable toTable(List<SheetRow> rows, ExcelSource source) {
        if (rows.isEmpty() || rows.get(0).number() != source.firstRow()) {
            throw new ComparatorException("La fila " + source.firstRow() + " del archivo " + source.path()
                    + ", donde debe empezar la tabla, está vacía.");
        }
        SheetRow first = rows.get(0);
        List<Integer> positions = source.header()
                ? IntStream.range(0, first.cells().size()).filter(i -> !first.cell(i).isEmpty()).boxed().toList()
                : IntStream.range(0, widest(rows)).boxed().toList();
        List<String> columns = positions.stream()
                .map(position -> source.header() ? first.cell(position) : String.valueOf(position + 1))
                .toList();

        List<SheetRow> content = source.header() ? rows.subList(1, rows.size()) : rows;
        Set<Integer> skipped = findSkipped(content, source);
        List<SheetRow> records = withoutTotals(
                content.stream().filter(row -> !skipped.contains(row.number())).toList(), source);

        List<DataRow> data = new ArrayList<>();
        int expected = source.header() ? source.firstRow() + 1 : source.firstRow();
        for (SheetRow row : records) {
            // Same as in a CSV file: an empty row between records is reported as an empty key.
            for (; expected < row.number(); expected++) {
                if (!skipped.contains(expected)) {
                    data.add(new DataRow(expected, Collections.nCopies(columns.size(), "")));
                }
            }
            requireNamedColumns(row, positions, source.path());
            data.add(new DataRow(row.number(), positions.stream().map(row::cell).toList()));
            expected++;
        }
        return new DataTable("el archivo " + source.path(), columns, data, ValueFormat.DEFAULT,
                source.skipRows().isEmpty() ? OptionalInt.empty() : OptionalInt.of(skipped.size()));
    }

    /**
     * Rows that are not records, with the empty ones next to them: reports leave blank lines around
     * subtotals. An empty row between two records is not included, because a record could be missing there.
     */
    private Set<Integer> findSkipped(List<SheetRow> rows, ExcelSource source) {
        Set<Integer> skipped = new HashSet<>();
        int previous = source.firstRow();
        for (SheetRow row : rows) {
            boolean skip = source.skipRows().stream().anyMatch(text -> startsWith(row, text));
            if (skip || skipped.contains(previous)) {
                IntStream.range(previous + 1, row.number()).forEach(skipped::add);
            }
            if (skip) {
                skipped.add(row.number());
            }
            previous = row.number();
        }
        return skipped;
    }

    private List<SheetRow> withoutTotals(List<SheetRow> rows, ExcelSource source) {
        if (source.totalLabel().isEmpty()) {
            return rows;
        }
        String label = source.totalLabel().get();
        for (int i = 0; i < rows.size(); i++) {
            if (!startsWith(rows.get(i), label)) {
                continue;
            }
            if (i < rows.size() - 1) {
                throw new ComparatorException("La fila " + rows.get(i + 1).number() + " del archivo "
                        + source.path() + " tiene datos después de la fila de totales (fila "
                        + rows.get(i).number() + "). Podrían quedar registros sin comparar."
                        + " Revisa 'totalLabel'.");
            }
            return rows.subList(0, i);
        }
        return rows;
    }

    private boolean startsWith(SheetRow row, String label) {
        String first = row.cells().stream().filter(cell -> !cell.isEmpty()).findFirst().orElse("");
        return first.regionMatches(true, 0, label, 0, label.length());
    }

    private int widest(List<SheetRow> rows) {
        int widest = 0;
        for (SheetRow row : rows) {
            for (int position = widest; position < row.cells().size(); position++) {
                if (!row.cell(position).isEmpty()) {
                    widest = position + 1;
                }
            }
        }
        return widest;
    }

    private void requireNamedColumns(SheetRow row, List<Integer> positions, Path path) {
        for (int position = 0; position < row.cells().size(); position++) {
            if (!row.cell(position).isEmpty() && !positions.contains(position)) {
                throw new ComparatorException("La fila " + row.number() + " del archivo " + path
                        + " tiene un dato en la columna " + CellReference
                                .convertNumToColString(position)
                        + ", que no tiene nombre en la cabecera.");
            }
        }
    }
}
