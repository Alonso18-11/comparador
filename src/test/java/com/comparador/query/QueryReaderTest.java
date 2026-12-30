package com.comparador.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.ComparatorException;
import com.comparador.FileComparison;
import com.comparador.compare.ColumnRule;
import com.comparador.compare.ComparisonResult;
import com.comparador.compare.KeyPair;
import com.comparador.compare.RecordKey;
import com.comparador.config.ComparisonConfig;
import com.comparador.csv.CsvSource;
import com.comparador.data.DataRow;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class QueryReaderTest {

    private static final String USER = "qa";
    private static final String PASSWORD = "clave-inventada";

    private final String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=DB2";
    /** The in-memory database exists while this connection is open. */
    private Connection database;

    @TempDir
    Path tempDir;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = DriverManager.getConnection(url, USER, PASSWORD);
        execute("CREATE TABLE CUOTAS (DNI VARCHAR(8), DNI_NUMERO INTEGER, MONTO DECIMAL(12, 2), NOTA CHAR(10))");
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        database.close();
    }

    @Test
    void readsColumnsAndRowsInOrder() throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 493.25, 'pago'), ('31860427', 31860427, 1200, '')");

        DataTable table = query("SELECT DNI, MONTO AS CUOTA, NOTA FROM CUOTAS ORDER BY DNI").read();

        assertEquals(List.of("DNI", "CUOTA", "NOTA"), table.columns());
        assertEquals(List.of(
                new DataRow(1, List.of("04172893", "493.25", "pago")),
                new DataRow(2, List.of("31860427", "1200.00", ""))), table.rows());
    }

    @Test
    @DisplayName("SPEC 30: NULL in the database equals an empty value in the CSV")
    void treatsNullAsEmpty() throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', NULL, NULL, NULL)");

        ComparisonResult result = compare("DNI,MONTO,NOTA\n04172893,,\n", "SELECT DNI, MONTO, NOTA FROM CUOTAS",
                amount("MONTO"), ColumnRule.text("NOTA", "NOTA"));

        assertTrue(result.matches());
    }

    @Test
    @DisplayName("SPEC 31: an identifier stored as text keeps its leading zero")
    void matchesIdentifierStoredAsText() throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 493.25, '')");

        assertTrue(compare("DNI,MONTO\n04172893,493.25\n", "SELECT DNI, MONTO FROM CUOTAS", amount("MONTO"))
                .matches());
    }

    @Test
    @DisplayName("SPEC 31: an identifier stored as a number lost its zero and does not match")
    void doesNotCompleteIdentifierStoredAsNumber() throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 493.25, '')");

        ComparisonResult result = compare("DNI,MONTO\n04172893,493.25\n",
                "SELECT DNI_NUMERO AS DNI, MONTO FROM CUOTAS", amount("MONTO"));

        assertFalse(result.matches());
        assertEquals(List.of(new KeyPair(new RecordKey(List.of("04172893")), new RecordKey(List.of("4172893")))),
                result.lostZeros());
    }

    @Test
    @DisplayName("SPEC 32: a DECIMAL amount equals the same amount with other decimals")
    void matchesDecimalAmount() throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 736.20, '')");

        assertTrue(compare("DNI,MONTO\n04172893,736.2\n", "SELECT DNI, MONTO FROM CUOTAS", amount("MONTO"))
                .matches());
    }

    @Test
    @DisplayName("SPEC 49: DATE and TIMESTAMP columns equal a date written as text in the CSV")
    void matchesDateColumns() throws Exception {
        String sql = "SELECT '1' AS DNI, DATE '2026-03-05' AS DIA, TIMESTAMP '2026-03-05 14:30:00' AS MOMENTO";

        assertTrue(compare("DNI,DIA,MOMENTO\n1,05/03/2026,05/03/2026\n", sql,
                ColumnRule.date("DIA", "DIA"), ColumnRule.date("MOMENTO", "MOMENTO")).matches());
    }

    @Test
    void readsLargeAmountsExactly() throws Exception {
        assertEquals(List.of("12345678901234567.89", "0.01"),
                query("SELECT CAST(12345678901234567.89 AS DECIMAL(19, 2)) AS A, 0.01 AS B").read()
                        .rows().get(0).values());
    }

    @Test
    @DisplayName("SPEC 36: a query with an error names its file")
    void explainsQueryError() throws Exception {
        QuerySource source = query("SELECT DNI FROM NO_EXISTE");

        String message = errorFor(source);

        assertTrue(message.startsWith("Error al ejecutar la query de " + source.queryFile()), message);
        assertTrue(message.contains("NO_EXISTE"), message);
        assertSafe(message);
    }

    @Test
    @DisplayName("SPEC 37: a connection error does not show the password nor the url")
    void hidesConnectionData() throws Exception {
        Path file = query("SELECT 1").queryFile();

        for (QuerySource source : List.of(
                new QuerySource(url, USER, "otra-clave", file),
                new QuerySource("jdbc:noexiste://servidor-inventado/base", USER, PASSWORD, file))) {
            String message = errorFor(source);

            assertTrue(message.startsWith("No se pudo conectar a la base de datos"), message);
            assertFalse(message.contains("otra-clave") || message.contains("servidor-inventado"), message);
            assertSafe(message);
        }
    }

    @Test
    @DisplayName("SPEC 39: a missing query file gives a clear error")
    void failsWhenQueryFileDoesNotExist() {
        Path missing = tempDir.resolve("no-existe.sql");

        assertEquals("No se encontró el archivo de la query: " + missing,
                errorFor(new QuerySource(url, USER, PASSWORD, missing)));
    }

    @ParameterizedTest
    @DisplayName("SPEC 35: anything but a single query is rejected and the data stays the same")
    @ValueSource(strings = {
        "DELETE FROM CUOTAS",
        "-- SELECT\nDELETE FROM CUOTAS",
        "/* SELECT */ DROP TABLE CUOTAS",
        "SELECT DNI FROM CUOTAS; DELETE FROM CUOTAS",
        "SELECT 'a;b' FROM CUOTAS; DELETE FROM CUOTAS;",
        "SELECTOR",
        "-- only a comment",
        ""})
    void rejectsAnythingButOneQuery(String sql) throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 493.25, '')");

        String message = errorFor(query(sql));

        assertTrue(message.contains("no se ejecutó"), message);
        assertEquals(1, countRows());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT DNI FROM CUOTAS;",
        "select DNI from CUOTAS ; \n -- the end; really\n",
        "-- monthly report; reviewed\nSELECT DNI FROM CUOTAS",
        "/* first; */ SELECT DNI FROM CUOTAS WHERE NOTA <> 'a;b''c;' AND \"DNI\" <> '--'",
        "WITH X AS (SELECT DNI FROM CUOTAS) SELECT DNI FROM X"})
    void acceptsCommentsQuotesAndFinalSemicolon(String sql) throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 493.25, '')");

        assertEquals(List.of(new DataRow(1, List.of("04172893"))), query(sql).read().rows());
    }

    @Test
    @DisplayName("SPEC 35: changes hidden inside a SELECT are never committed")
    void neverCommitsChanges() throws Exception {
        execute("INSERT INTO CUOTAS VALUES ('04172893', 4172893, 493.25, '')");

        assertEquals(1, query("SELECT DNI FROM OLD TABLE (DELETE FROM CUOTAS)").read().rows().size());

        assertEquals(1, countRows());
    }

    private int countRows() throws SQLException {
        try (Statement statement = database.createStatement();
                ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM CUOTAS")) {
            result.next();
            return result.getInt(1);
        }
    }

    @Test
    void doesNotRevealConnectionDataWhenPrinted() throws Exception {
        QuerySource source = query("SELECT 1");

        assertSafe(source.toString());
        assertSafe(source.label());
    }

    private ComparisonResult compare(String csv, String sql, ColumnRule... rules) throws IOException {
        Path file = Files.writeString(tempDir.resolve("left.csv"), csv);
        return new FileComparison().run(new ComparisonConfig("Prueba", CsvSource.withDefaults(file), query(sql),
                List.of("DNI"), List.of("DNI"), List.of(rules), List.of(), tempDir));
    }

    private QuerySource query(String sql) throws IOException {
        return new QuerySource(url, USER, PASSWORD, Files.writeString(tempDir.resolve("query.sql"), sql));
    }

    private static ColumnRule amount(String column) {
        return ColumnRule.amount(column, column, ColumnRule.DEFAULT_TOLERANCE);
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = database.createStatement()) {
            statement.execute(sql);
        }
    }

    private String errorFor(QuerySource source) {
        return assertThrows(ComparatorException.class, source::read).getMessage();
    }

    private void assertSafe(String text) {
        assertFalse(text.contains(PASSWORD) || text.contains(url), text);
    }
}
