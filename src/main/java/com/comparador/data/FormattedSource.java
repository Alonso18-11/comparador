package com.comparador.data;

/** Any source whose values are not written in the default format. */
public record FormattedSource(TableSource source, ValueFormat format) implements TableSource {

    @Override
    public DataTable read() {
        return source.read().withFormat(format);
    }

    @Override
    public String label() {
        return source.label();
    }
}
