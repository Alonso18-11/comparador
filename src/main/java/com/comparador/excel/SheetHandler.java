package com.comparador.excel;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.util.CellReference;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Receives the XML of a sheet piece by piece, so a large file does not have to fit in memory. Hidden rows
 * and columns are in that XML like any other.
 */
class SheetHandler extends DefaultHandler {

    private final CellValues values;
    private final int firstRow;
    private final Path file;
    private final List<DataRow> rows = new ArrayList<>();

    private int rowNumber;
    private int column;
    private List<String> cells = new ArrayList<>();

    private String type;
    private int style;
    private boolean hasFormula;
    private boolean hasValue;
    private boolean insideValue;
    private boolean insidePhonetic;
    private final StringBuilder stored = new StringBuilder();

    SheetHandler(CellValues values, int firstRow, Path file) {
        this.values = values;
        this.firstRow = firstRow;
        this.file = file;
    }

    /** Rows with some data, from firstRow on. */
    List<DataRow> rows() {
        return rows;
    }

    @Override
    public void startElement(String uri, String localName, String qName, Attributes attributes) {
        switch (localName) {
            case "row" -> {
                String number = attributes.getValue("r");
                rowNumber = number == null ? rowNumber + 1 : Integer.parseInt(number);
                column = -1;
                cells = new ArrayList<>();
            }
            case "c" -> {
                String reference = attributes.getValue("r");
                column = reference == null ? column + 1 : new CellReference(reference).getCol();
                type = attributes.getValue("t");
                String styleText = attributes.getValue("s");
                style = styleText == null ? 0 : Integer.parseInt(styleText);
                hasFormula = false;
                hasValue = false;
                stored.setLength(0);
            }
            case "f" -> hasFormula = true;
            case "rPh" -> insidePhonetic = true;
            case "v", "t" -> {
                insideValue = !insidePhonetic;
                hasValue = true;
            }
            default -> { }
        }
    }

    @Override
    public void characters(char[] text, int start, int length) {
        if (insideValue) {
            stored.append(text, start, length);
        }
    }

    @Override
    public void endElement(String uri, String localName, String qName) {
        switch (localName) {
            case "v", "t" -> insideValue = false;
            case "rPh" -> insidePhonetic = false;
            case "c" -> addCell();
            case "row" -> {
                DataRow row = new DataRow(rowNumber, cells);
                if (rowNumber >= firstRow && !row.isEmpty()) {
                    rows.add(row);
                }
            }
            default -> { }
        }
    }

    private void addCell() {
        if (rowNumber < firstRow) {
            return;
        }
        if (hasFormula && !hasValue) {
            throw new ComparatorException("La celda " + new CellReference(rowNumber - 1, column).formatAsString(false)
                    + " del archivo " + file + " tiene una fórmula sin resultado guardado."
                    + " Abre el archivo en Excel, guárdalo y vuelve a comparar.");
        }
        while (cells.size() < column) {
            cells.add("");
        }
        cells.add(hasValue ? values.toText(type, style, stored.toString()) : "");
    }
}
