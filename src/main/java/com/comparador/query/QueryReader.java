package com.comparador.query;

import com.comparador.ComparatorException;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/** Runs a query and keeps its result as text, like a CSV file. */
public class QueryReader {

    public DataTable read(QuerySource source) {
        String sql = ReadOnlySql.check(readSql(source.queryFile()), source.queryFile());
        try (Connection connection = connect(source)) {
            return runWithoutChanges(connection, sql, source.queryFile());
        } catch (SQLException e) {
            throw new ComparatorException("Error al ejecutar la query de " + source.queryFile()
                    + codeOf(e) + ": " + firstLine(e), e);
        }
    }

    private String readSql(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new ComparatorException("No se encontró el archivo de la query: " + file);
        }
        try {
            String sql = Files.readString(file, StandardCharsets.UTF_8);
            return sql.startsWith("\uFEFF") ? sql.substring(1) : sql;
        } catch (IOException e) {
            throw new ComparatorException("No se pudo leer el archivo de la query " + file
                    + ". Revisa que esté guardado en UTF-8 y que tengas permiso de lectura.", e);
        }
    }

    private Connection connect(QuerySource source) {
        try {
            return DriverManager.getConnection(source.url(), source.user(), source.password());
        } catch (SQLException e) {
            // The driver message is left out because it can include the url or the user.
            throw new ComparatorException("No se pudo conectar a la base de datos para la query de "
                    + source.queryFile() + codeOf(e) + ". Revisa la url, el usuario, la contraseña"
                    + " y que la base esté disponible.", e);
        }
    }

    /** Nothing is ever committed, so the data stays the same even if the query tried to change it. */
    private DataTable runWithoutChanges(Connection connection, String sql, Path queryFile) throws SQLException {
        connection.setReadOnly(true);
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            return toTable(result, queryFile);
        } finally {
            connection.rollback();
        }
    }

    private DataTable toTable(ResultSet result, Path queryFile) throws SQLException {
        ResultSetMetaData metadata = result.getMetaData();
        List<String> columns = new ArrayList<>();
        for (int column = 1; column <= metadata.getColumnCount(); column++) {
            columns.add(metadata.getColumnLabel(column).strip());
        }

        List<DataRow> rows = new ArrayList<>();
        while (result.next()) {
            List<String> values = new ArrayList<>();
            for (int column = 1; column <= columns.size(); column++) {
                values.add(readText(result, column, metadata.getColumnType(column)));
            }
            rows.add(new DataRow(rows.size() + 1, values));
        }
        return new DataTable("el resultado de " + queryFile, columns, rows);
    }

    /** NULL becomes an empty value: a CSV file has no other way to express it. */
    private String readText(ResultSet result, int column, int type) throws SQLException {
        if (isNumber(type)) {
            BigDecimal number = result.getBigDecimal(column);
            return number == null ? "" : number.toPlainString();
        }
        String text = result.getString(column);
        return text == null ? "" : text.strip();
    }

    private boolean isNumber(int type) {
        return switch (type) {
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT, Types.NUMERIC, Types.DECIMAL,
                    Types.REAL, Types.FLOAT, Types.DOUBLE -> true;
            default -> false;
        };
    }

    private String codeOf(SQLException e) {
        return e.getSQLState() == null ? "" : " (SQLSTATE " + e.getSQLState() + ")";
    }

    /** Drivers can add the whole statement after the first line; it is already in the file. */
    private String firstLine(SQLException e) {
        String message = String.valueOf(e.getMessage()).lines().findFirst().orElse("");
        return message.replace("; SQL statement:", ".");
    }
}
