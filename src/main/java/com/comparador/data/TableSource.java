package com.comparador.data;

/** Anything that can be read as a table and compared: a CSV file, an Excel sheet or the result of a query. */
public interface TableSource {

    DataTable read();

    /** Short name for the summary. It must not reveal connection data. */
    String label();
}
