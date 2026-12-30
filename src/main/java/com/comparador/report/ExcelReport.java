package com.comparador.report;

import com.comparador.ComparatorException;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.RecordLine;
import com.comparador.compare.RecordLister;
import com.comparador.compare.RecordStatus;
import com.comparador.config.ComparisonConfig;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/**
 * Result in Excel, with every record and its status. It has data of all the records, so it is only written
 * when the configuration asks for it.
 */
class ExcelReport {

    private static final int COLUMN_WIDTH = 20 * 256;
    /** Excel keeps 15 digits: a longer amount is written as text so it does not change. */
    private static final int EXCEL_DIGITS = 15;

    void write(Path file, ComparisonConfig config, ComparisonResult result, String summary) throws IOException {
        List<RecordLine> lines = new RecordLister(result, config.rules()).list();
        requireSpaceFor(lines.size());
        // This kind of workbook writes the rows to disk as it goes, so a large result fits in memory.
        try (SXSSFWorkbook workbook = new SXSSFWorkbook();
                OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
            writeSummary(workbook.createSheet("Resumen"), summary);
            writeRecords(workbook.createSheet("Registros"), config, result, lines, problemStyle(workbook));
            workbook.write(out);
        }
    }

    static void requireSpaceFor(int records) {
        int limit = SpreadsheetVersion.EXCEL2007.getMaxRows() - 1;
        if (records > limit) {
            throw new ComparatorException("El resultado tiene " + records + " registros y una hoja de Excel admite "
                    + limit + ". Quita 'excel: true' y usa el detalle en CSV.");
        }
    }

    /** Excel limits the number of styles, so all the cells share this one. */
    private CellStyle problemStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setFillForegroundColor(IndexedColors.ROSE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private void writeSummary(Sheet sheet, String summary) {
        List<String> lines = summary.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            // Labels and numbers are separated by two or more spaces in the text.
            String[] parts = lines.get(i).split(" {2,}");
            Row row = sheet.createRow(i);
            for (int column = 0; column < parts.length; column++) {
                row.createCell(column).setCellValue(parts[column]);
            }
        }
        for (int column = 0; column < 3; column++) {
            sheet.setColumnWidth(column, COLUMN_WIDTH);
        }
    }

    private void writeRecords(
            Sheet sheet, ComparisonConfig config, ComparisonResult result, List<RecordLine> lines,
            CellStyle problemStyle) {
        List<String> header = header(config);
        Row headerRow = sheet.createRow(0);
        for (int column = 0; column < header.size(); column++) {
            headerRow.createCell(column).setCellValue(header.get(column));
            sheet.setColumnWidth(column, COLUMN_WIDTH);
        }
        sheet.createFreezePane(0, 1);
        sheet.setAutoFilter(new CellRangeAddress(0, lines.size(), 0, header.size() - 1));

        for (int i = 0; i < lines.size(); i++) {
            writeRecord(sheet.createRow(i + 1), lines.get(i), result, problemStyle);
        }
    }

    private List<String> header(ComparisonConfig config) {
        List<String> header = new ArrayList<>();
        header.add("Estado");
        for (int i = 0; i < config.leftKey().size(); i++) {
            String left = config.leftKey().get(i);
            String right = config.rightKey().get(i);
            header.add(left.equals(right) ? left : left + " / " + right);
        }
        header.add("Fila izquierda");
        header.add("Fila derecha");
        for (ColumnRule rule : config.rules()) {
            header.add(rule.left() + " (izquierda)");
            header.add(rule.right() + " (derecha)");
        }
        return header;
    }

    private void writeRecord(Row row, RecordLine line, ComparisonResult result, CellStyle problemStyle) {
        addText(row, text(line.status()));
        List<String> key = line.key().values();
        List<String> rightKey = line.rightKey().orElse(line.key()).values();
        for (int i = 0; i < key.size(); i++) {
            addText(row, key.get(i).equals(rightKey.get(i)) ? key.get(i) : key.get(i) + " / " + rightKey.get(i));
        }
        addRowNumber(row, line.leftRow(), result.left().table());
        addRowNumber(row, line.rightRow(), result.right().table());
        for (RecordLine.Pair pair : line.values()) {
            addValue(row, pair.left(), problemStyle);
            addValue(row, pair.right(), problemStyle);
        }
    }

    private void addRowNumber(Row row, OptionalLong number, DataTable table) {
        Cell cell = addCell(row);
        if (number.isPresent() && table.sheets().isEmpty()) {
            cell.setCellValue(number.getAsLong());
        } else if (number.isPresent()) {
            cell.setCellValue(table.rowLabel(number.getAsLong()));
        }
    }

    private void addValue(Row row, RecordLine.Value value, CellStyle problemStyle) {
        value.amount().filter(amount -> amount.stripTrailingZeros().precision() <= EXCEL_DIGITS)
                .map(BigDecimal::doubleValue)
                .ifPresentOrElse(number -> addCell(row).setCellValue(number), () -> addText(row, value.text()));
        if (value.problem()) {
            row.getCell(row.getLastCellNum() - 1).setCellStyle(problemStyle);
        }
    }

    /** Written as text, never as a formula, even if it starts with "=". */
    private void addText(Row row, String text) {
        Cell cell = addCell(row);
        if (!text.isEmpty()) {
            cell.setCellValue(text);
        }
    }

    private Cell addCell(Row row) {
        return row.createCell(Math.max(row.getLastCellNum(), 0));
    }

    private String text(RecordStatus status) {
        return switch (status) {
            case EQUAL -> "Igual";
            case DIFFERENT -> "Diferencia";
            case ONLY_IN_LEFT -> "Solo en izquierda";
            case ONLY_IN_RIGHT -> "Solo en derecha";
            case DUPLICATE_KEY -> "Clave duplicada";
            case EMPTY_KEY -> "Clave vacía";
            case INVALID_VALUE -> "Valor inválido";
            case LOST_ZERO -> "Cero inicial perdido";
        };
    }
}
