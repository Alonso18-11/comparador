package com.comparador.excel;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.xssf.model.SharedStrings;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;

/** Turns what the file stores for each cell into text. */
class CellValues {

    /** Excel keeps 15 digits. Files can store more: 0.1 + 0.2 is saved as 0.30000000000000004. */
    private static final MathContext EXCEL_PRECISION = new MathContext(15);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");

    private final SharedStrings sharedStrings;
    private final StylesTable styles;
    private final boolean startsIn1904;
    private final Map<Integer, String> textCache = new HashMap<>();
    private final Map<Integer, Boolean> dateStyleCache = new HashMap<>();

    /** @param startsIn1904 true if the file counts days from 1904, as old Excel for Mac did */
    CellValues(SharedStrings sharedStrings, StylesTable styles, boolean startsIn1904) {
        this.sharedStrings = sharedStrings;
        this.styles = styles;
        this.startsIn1904 = startsIn1904;
    }

    /**
     * @param type code of the cell type in the file; null means number
     * @param style position of the cell style in the file
     */
    String toText(String type, int style, String stored) {
        if (type == null || type.equals("n")) {
            return stored.isBlank() ? "" : numberToText(stored.strip(), style);
        }
        return switch (type) {
            case "s" -> textCache.computeIfAbsent(Integer.valueOf(stored.strip()),
                    position -> trim(sharedStrings.getItemAt(position).getString()));
            case "b" -> stored.strip().equals("1") ? "TRUE" : "FALSE";
            default -> trim(stored);
        };
    }

    private String numberToText(String stored, int style) {
        // Read from the text of the file: amounts never go through double.
        BigDecimal number = new BigDecimal(stored);
        if (dateStyleCache.computeIfAbsent(style, this::isDateStyle) && DateUtil.isValidExcelDate(number.doubleValue())) {
            LocalDateTime date = DateUtil.getLocalDateTime(number.doubleValue(), startsIn1904, true);
            return date.toLocalTime().equals(LocalTime.MIDNIGHT) ? DATE.format(date) : DATE_TIME.format(date);
        }
        return number.round(EXCEL_PRECISION).stripTrailingZeros().toPlainString();
    }

    private boolean isDateStyle(int position) {
        XSSFCellStyle style = position < styles.getNumCellStyles() ? styles.getStyleAt(position) : null;
        return style != null && DateUtil.isADateFormat(style.getDataFormat(), style.getDataFormatString());
    }

    /** Also removes the non-breaking space, which looks like a normal one in Excel. */
    private static String trim(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean isSpace(char character) {
        return character == '\u00A0' || Character.isWhitespace(character);
    }
}
