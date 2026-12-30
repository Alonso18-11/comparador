package com.comparador.excel;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import javax.xml.parsers.ParserConfigurationException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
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
        try (InputStream sheet = reader.getSheetsData().next()) {
            parse(sheet, handler);
        }
        return handler.rows();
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

        List<DataRow> data = new ArrayList<>();
        int expected = source.header() ? source.firstRow() + 1 : source.firstRow();
        for (SheetRow row : source.header() ? rows.subList(1, rows.size()) : rows) {
            // Same as in a CSV file: an empty row between records is reported as an empty key.
            for (; expected < row.number(); expected++) {
                data.add(new DataRow(expected, Collections.nCopies(columns.size(), "")));
            }
            requireNamedColumns(row, positions, source.path());
            data.add(new DataRow(row.number(), positions.stream().map(row::cell).toList()));
            expected++;
        }
        return new DataTable("el archivo " + source.path(), columns, data);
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
