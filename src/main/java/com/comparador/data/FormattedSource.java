package com.comparador.data;

/** Any source whose values are not written in the default format. */
public record FormattedSource(TableSource source, ValueFormat format) implements TableSource {

    @Override
    public DataTable read() {
        DataTable table = source.read();
        return new DataTable(table.origin(), table.columns(), table.rows(), format);
    }

    @Override
    public String label() {
        return source.label();
    }
}
