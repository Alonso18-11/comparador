package com.comparador.data;

/** Anything that can be read as a table and compared: today a CSV file. */
public interface TableSource {

    DataTable read();

    /** Short name for the summary. It must not reveal connection data. */
    String label();
}
