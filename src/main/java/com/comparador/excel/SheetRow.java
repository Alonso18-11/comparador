package com.comparador.excel;

import java.util.List;

/** A row as it is in the sheet: the first value is always column A. Empty cells at the end may be missing. */
record SheetRow(int number, List<String> cells) {

    String cell(int position) {
        return position < cells.size() ? cells.get(position) : "";
    }

    boolean isEmpty() {
        return cells.stream().allMatch(String::isEmpty);
    }
}
